// Nyx server: one Cloudflare Worker + D1 (SQLite). No dependencies.
import { extendedRoute } from './extended.js';
import { pushUsers } from './fcm.js';
//
// Flow: accounts (username + password) -> chat requests (must be accepted) -> messages.
// Every change also writes an "event" for each person in the chat. Apps pull events with
// GET /v1/sync?cursor=N and apply them to their local database.

const USERNAME_RE = /^[A-Za-z0-9_]{3,20}$/;
const EDIT_WINDOW_MS = 15 * 60 * 1000;
const DELETE_WINDOW_MS = (2 * 24 + 12) * 60 * 60 * 1000;
const MAX_BODY_CHARS = 100000;
const MAX_REQUEST_BYTES = 400000;
const MAX_PENDING_OUT = 20;
const PBKDF2_ITERATIONS = 100000; // Keep aligned with the current Workers CPU budget.
const SESSION_TTL_MS = 30 * 24 * 60 * 60 * 1000; // 30 days, fixed lifetime.
const LOGIN_WINDOW_MS = 15 * 60 * 1000;
const LOGIN_MAX_FAILURES = 5; // Per account + source IP in one 15-minute window.
const LOGIN_IP_MAX_FAILURES = 20; // Secondary spray protection across accounts from one IP.
const SYNC_PAGE = 200;

const encoder = new TextEncoder();

class HttpError extends Error {
  constructor(status, message, headers) {
    super(message);
    this.status = status;
    this.headers = headers || {};
  }
}

function json(data, status, extraHeaders) {
  return new Response(JSON.stringify(data), {
    status: status || 200,
    headers: Object.assign(
      { 'content-type': 'application/json; charset=utf-8', 'cache-control': 'no-store' },
      extraHeaders || {},
    ),
  });
}

function toHex(buffer) {
  return Array.from(new Uint8Array(buffer))
    .map((b) => b.toString(16).padStart(2, '0'))
    .join('');
}

function randomHex(bytes) {
  const a = new Uint8Array(bytes);
  crypto.getRandomValues(a);
  return toHex(a);
}

async function sha256Hex(text) {
  return toHex(await crypto.subtle.digest('SHA-256', encoder.encode(text)));
}

async function hashPassword(password, saltHex) {
  const key = await crypto.subtle.importKey('raw', encoder.encode(password), 'PBKDF2', false, ['deriveBits']);
  const salt = new Uint8Array(saltHex.match(/../g).map((h) => parseInt(h, 16)));
  const bits = await crypto.subtle.deriveBits(
    { name: 'PBKDF2', hash: 'SHA-256', salt: salt, iterations: PBKDF2_ITERATIONS },
    key,
    256,
  );
  return toHex(bits);
}

function safeEqual(a, b) {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return diff === 0;
}

async function readJson(request) {
  const declared = Number(request.headers.get('content-length') || 0);
  if (declared > MAX_REQUEST_BYTES) throw new HttpError(413, 'request too large');
  if (!request.body) throw new HttpError(400, 'invalid json');
  const reader = request.body.getReader();
  const chunks = []; let size = 0;
  try {
    while (true) {
      const { value, done } = await reader.read();
      if (done) break;
      if (!value) continue;
      size += value.byteLength;
      if (size > MAX_REQUEST_BYTES) {
        await reader.cancel();
        throw new HttpError(413, 'request too large');
      }
      chunks.push(value);
    }
  } catch (error) {
    try { await reader.cancel(); } catch (_) {}
    if (error instanceof HttpError) throw error;
    throw new HttpError(400, 'invalid json');
  }
  if (!size || (declared && declared !== size)) throw new HttpError(400, 'invalid json');
  const bytes = new Uint8Array(size); let offset = 0;
  for (const chunk of chunks) { bytes.set(chunk, offset); offset += chunk.byteLength; }
  try {
    const data = JSON.parse(new TextDecoder('utf-8', { fatal: true }).decode(bytes));
    if (data === null || typeof data !== 'object' || Array.isArray(data)) throw new Error('not an object');
    return data;
  } catch (_) { throw new HttpError(400, 'invalid json'); }
}

async function authenticate(request, env) {
  const header = request.headers.get('authorization') || '';
  const match = /^Bearer ([0-9a-f]{64})$/.exec(header);
  if (!match) throw new HttpError(401, 'unauthorized');
  const hash = await sha256Hex(match[1]);
  const now = Date.now();
  const user = await env.DB.prepare(
    'SELECT u.id AS id, u.username AS username, u.display_name AS display_name, u.role AS role, t.token_hash AS token_hash ' +
      'FROM tokens t JOIN users u ON u.id = t.user_id ' +
      "WHERE t.token_hash = ? AND t.revoked_at IS NULL AND t.expires_at > ? AND u.account_status = 'active'",
  )
    .bind(hash, now)
    .first();
  if (!user) throw new HttpError(401, 'session expired or revoked');
  return user;
}

async function issueToken(env, userId, now) {
  const token = randomHex(32);
  const expiresAt = now + SESSION_TTL_MS;
  // Opportunistic cleanup; there is no need to retain expired/revoked bearer tokens.
  await env.DB.prepare('DELETE FROM tokens WHERE expires_at <= ? OR (revoked_at IS NOT NULL AND revoked_at <= ?)')
    .bind(now, now - 7 * 24 * 60 * 60 * 1000)
    .run();
  await env.DB.prepare(
    'INSERT INTO tokens (token_hash, user_id, created_at, expires_at, revoked_at) VALUES (?, ?, ?, ?, NULL)',
  )
    .bind(await sha256Hex(token), userId, now, expiresAt)
    .run();
  return token;
}

function requestIp(request) {
  // Cloudflare overwrites CF-Connecting-IP at its edge; do not trust arbitrary X-Forwarded-For values.
  return request.headers.get('cf-connecting-ip') || 'unknown-ip';
}

async function loginRateKeys(username, ip) {
  const normalized = String(username || '').trim().toLowerCase().slice(0, 64);
  return {
    accountIp: await sha256Hex('nyx:login:account-ip:' + normalized + ':' + ip),
    ip: await sha256Hex('nyx:login:ip:' + ip),
  };
}

async function getRateLimitRetry(env, keyHash, now) {
  const row = await env.DB.prepare(
    'SELECT attempt_count, window_started_at, blocked_until FROM login_attempts WHERE key_hash = ?',
  )
    .bind(keyHash)
    .first();
  if (!row) return 0;
  if (row.blocked_until > now) return row.blocked_until - now;
  if (now - row.window_started_at >= LOGIN_WINDOW_MS) return 0;
  return 0;
}

async function assertLoginAllowed(env, keys, now) {
  const retries = await Promise.all([
    getRateLimitRetry(env, keys.accountIp, now),
    getRateLimitRetry(env, keys.ip, now),
  ]);
  const waitMs = Math.max(...retries);
  if (waitMs > 0) {
    throw new HttpError(429, 'too many login attempts; try again later', {
      'retry-after': String(Math.max(1, Math.ceil(waitMs / 1000))),
    });
  }
}

async function incrementLoginCounter(env, keyHash, now, maxAttempts) {
  await env.DB.prepare(
    'INSERT INTO login_attempts (key_hash, attempt_count, window_started_at, blocked_until, updated_at) ' +
      'VALUES (?, 1, ?, 0, ?) ' +
      'ON CONFLICT(key_hash) DO UPDATE SET ' +
      'attempt_count = CASE WHEN login_attempts.window_started_at <= ? THEN 1 ELSE login_attempts.attempt_count + 1 END, ' +
      'window_started_at = CASE WHEN login_attempts.window_started_at <= ? THEN ? ELSE login_attempts.window_started_at END, ' +
      'blocked_until = CASE WHEN (CASE WHEN login_attempts.window_started_at <= ? THEN 1 ELSE login_attempts.attempt_count + 1 END) >= ? THEN ? ELSE 0 END, ' +
      'updated_at = ?'
  )
    .bind(
      keyHash,
      now,
      now,
      now - LOGIN_WINDOW_MS,
      now - LOGIN_WINDOW_MS,
      now,
      now - LOGIN_WINDOW_MS,
      maxAttempts,
      now + LOGIN_WINDOW_MS,
      now,
    )
    .run();
}

async function recordLoginFailure(env, keys, now) {
  await Promise.all([
    incrementLoginCounter(env, keys.accountIp, now, LOGIN_MAX_FAILURES),
    incrementLoginCounter(env, keys.ip, now, LOGIN_IP_MAX_FAILURES),
  ]);
}

async function clearLoginFailures(env, keys) {
  // A successful login clears only this account+IP bucket. Keep the shared IP bucket
  // so an attacker cannot reset the cross-account spray counter by signing into one account.
  await env.DB.prepare('DELETE FROM login_attempts WHERE key_hash = ?')
    .bind(keys.accountIp)
    .run();
}

// ---------- events ----------

function eventStatement(env, userId, type, data, now) {
  return env.DB.prepare('INSERT INTO events (user_id, type, payload, created_at) VALUES (?, ?, ?, ?)').bind(
    userId,
    type,
    JSON.stringify(data),
    now,
  );
}

// One "conv" event per member, written from that member's point of view.
function convEvents(env, conv, userA, userB, now) {
  function make(me, peer) {
    // The person who was blocked is only told the request was rejected.
    const status = conv.status === 'blocked' && conv.blocked_by !== me.id ? 'rejected' : conv.status;
    return eventStatement(
      env,
      me.id,
      'conv',
      {
        id: conv.id,
        status: status,
        requested_by_me: conv.requested_by === me.id,
        peer_username: peer.username,
        peer_name: peer.display_name,
      },
      now,
    );
  }
  return [make(userA, userB), make(userB, userA)];
}

// One "msg" event per member.
function msgEvents(env, msg, memberIds, now) {
  return memberIds.map((memberId) =>
    eventStatement(
      env,
      memberId,
      'msg',
      {
        id: msg.id,
        conv_id: msg.conv_id,
        from_me: msg.sender_id === memberId,
        client_id: msg.client_id,
        body: msg.body,
        reply_preview: msg.reply_preview,
        created_at: msg.created_at,
        edited_at: msg.edited_at,
        deleted: msg.deleted === 1,
        media_id: msg.media_id || null,
      },
      now,
    ),
  );
}

async function getUserById(env, id) {
  return env.DB.prepare('SELECT id, username, display_name FROM users WHERE id = ?').bind(id).first();
}

// ---------- handlers ----------

async function register(request, env) {
  const b = await readJson(request);
  const username = String(b.username || '').trim();
  const displayName = String(b.display_name || '').trim();
  const password = String(b.password || '');
  if (!USERNAME_RE.test(username)) throw new HttpError(400, 'invalid username');
  if (displayName.length < 1 || displayName.length > 50) throw new HttpError(400, 'invalid display name');
  if (password.length < 8 || password.length > 128) throw new HttpError(400, 'invalid password');

  const taken = await env.DB.prepare('SELECT 1 AS x FROM users WHERE username = ?').bind(username).first();
  if (taken) throw new HttpError(409, 'username already taken');

  const id = crypto.randomUUID();
  const salt = randomHex(16);
  const hash = await hashPassword(password, salt);
  const now = Date.now();
  await env.DB.prepare(
    'INSERT INTO users (id, username, display_name, pass_salt, pass_hash, created_at) VALUES (?, ?, ?, ?, ?, ?)',
  )
    .bind(id, username, displayName, salt, hash, now)
    .run();
  const token = await issueToken(env, id, now);
  return json(
    { token: token, expires_at: now + SESSION_TTL_MS, user: { id: id, username: username, display_name: displayName } },
    201,
  );
}

async function login(request, env) {
  const b = await readJson(request);
  const username = String(b.username || '').trim();
  const suppliedPassword = String(b.password || '');
  const password = suppliedPassword.length <= 128 ? suppliedPassword : '';
  const now = Date.now();
  // Remove stale pseudonymous counters so the rate-limit table remains bounded.
  await env.DB.prepare('DELETE FROM login_attempts WHERE updated_at < ?')
    .bind(now - 24 * 60 * 60 * 1000)
    .run();
  const keys = await loginRateKeys(username, requestIp(request));
  await assertLoginAllowed(env, keys, now);

  const validInput = USERNAME_RE.test(username) && password.length >= 1;
  const user = validInput
    ? await env.DB.prepare(
        "SELECT id, username, display_name, pass_salt, pass_hash FROM users WHERE username = ? AND account_status = 'active'",
      )
        .bind(username)
        .first()
    : null;
  // Always hash, so the response time does not reveal whether the username exists.
  const hash = await hashPassword(password, user ? user.pass_salt : '00000000000000000000000000000000');
  if (!user || !safeEqual(hash, user.pass_hash)) {
    await recordLoginFailure(env, keys, now);
    throw new HttpError(401, 'wrong username or password');
  }

  await clearLoginFailures(env, keys);
  const token = await issueToken(env, user.id, now);
  return json({
    token: token,
    expires_at: now + SESSION_TTL_MS,
    user: { id: user.id, username: user.username, display_name: user.display_name },
  });
}

async function lookupUser(url, env) {
  const username = String(url.searchParams.get('username') || '').trim();
  if (!USERNAME_RE.test(username)) throw new HttpError(400, 'invalid username');
  const row = await env.DB.prepare('SELECT username, display_name FROM users WHERE username = ?').bind(username).first();
  if (!row) throw new HttpError(404, 'user not found');
  return json({ username: row.username, display_name: row.display_name });
}

async function createRequest(request, env, me) {
  const b = await readJson(request);
  const username = String(b.username || '').trim();
  if (!USERNAME_RE.test(username)) throw new HttpError(400, 'invalid username');
  const target = await env.DB.prepare('SELECT id, username, display_name FROM users WHERE username = ?')
    .bind(username)
    .first();
  if (!target) throw new HttpError(404, 'user not found');
  if (target.id === me.id) throw new HttpError(400, 'you cannot chat with yourself');

  const pair = me.id < target.id ? [me.id, target.id] : [target.id, me.id];
  const now = Date.now();
  const conv = await env.DB.prepare(
    'SELECT id, user_a, user_b, status, requested_by, blocked_by, created_at FROM conversations WHERE user_a = ? AND user_b = ?',
  )
    .bind(pair[0], pair[1])
    .first();

  if (!conv) {
    const pending = await env.DB.prepare(
      "SELECT COUNT(*) AS n FROM conversations WHERE requested_by = ? AND status = 'pending'",
    )
      .bind(me.id)
      .first();
    if (pending && pending.n >= MAX_PENDING_OUT) throw new HttpError(429, 'too many pending requests');
    const created = {
      id: crypto.randomUUID(),
      user_a: pair[0],
      user_b: pair[1],
      status: 'pending',
      requested_by: me.id,
      blocked_by: null,
      created_at: now,
    };
    const statements = [
      env.DB.prepare(
        'INSERT INTO conversations (id, user_a, user_b, status, requested_by, blocked_by, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)',
      ).bind(created.id, created.user_a, created.user_b, created.status, created.requested_by, null, created.created_at),
    ].concat(convEvents(env, created, me, target, now));
    await env.DB.batch(statements);
    try { await pushUsers(env, [target.id], { type: 'chat_request', conversation_id: created.id }); } catch (e) { console.error('push error', String(e)); }
    return json({ id: created.id, status: created.status }, 201);
  }

  if (conv.status === 'rejected' || conv.status === 'blocked') throw new HttpError(403, 'not available');

  if (conv.status === 'pending' && conv.requested_by !== me.id) {
    // The other person already asked to chat with me: asking back means yes.
    conv.status = 'active';
    await env.DB.batch(
      [env.DB.prepare("UPDATE conversations SET status = 'active' WHERE id = ?").bind(conv.id)].concat(
        convEvents(env, conv, me, target, now),
      ),
    );
  }
  return json({ id: conv.id, status: conv.status });
}

async function loadMemberConversation(env, convId, me) {
  const conv = await env.DB.prepare(
    'SELECT id, user_a, user_b, status, requested_by, blocked_by, created_at FROM conversations WHERE id = ?',
  )
    .bind(convId)
    .first();
  if (!conv || (conv.user_a !== me.id && conv.user_b !== me.id)) throw new HttpError(404, 'chat not found');
  return conv;
}

async function respondToRequest(request, env, me, convId) {
  const b = await readJson(request);
  const action = String(b.action || '');
  const conv = await loadMemberConversation(env, convId, me);
  const incoming = conv.status === 'pending' && conv.requested_by !== me.id;
  const now = Date.now();

  if (action === 'accept' && incoming) {
    conv.status = 'active';
  } else if (action === 'reject' && incoming) {
    conv.status = 'rejected';
  } else if (action === 'block') {
    conv.status = 'blocked';
    conv.blocked_by = me.id;
  } else {
    throw new HttpError(400, 'action not allowed');
  }

  const peerId = conv.user_a === me.id ? conv.user_b : conv.user_a;
  const peer = await getUserById(env, peerId);
  await env.DB.batch(
    [
      env.DB.prepare('UPDATE conversations SET status = ?, blocked_by = ? WHERE id = ?').bind(
        conv.status,
        conv.blocked_by,
        conv.id,
      ),
    ].concat(convEvents(env, conv, me, peer, now)),
  );
  return json({ id: conv.id, status: conv.status });
}

async function sendMessage(request, env, me) {
  const b = await readJson(request);
  const convId = String(b.conv_id || '');
  const clientId = String(b.client_id || '');
  const body = String(b.body || '');
  const mediaId = b.media_id ? String(b.media_id) : null;
  const replyPreview = b.reply_preview === undefined || b.reply_preview === null ? null : String(b.reply_preview).slice(0, 200);
  if (clientId.length < 8 || clientId.length > 64) throw new HttpError(400, 'invalid client id');
  if ((body.trim().length === 0 && !mediaId) || body.length > MAX_BODY_CHARS) throw new HttpError(400, 'invalid message');

  const conv = await loadMemberConversation(env, convId, me);
  if (conv.status !== 'active') throw new HttpError(403, 'chat is not active');
  if (mediaId) {
    const media = await env.DB.prepare("SELECT id FROM media_assets WHERE id = ? AND owner_id = ? AND scope_type = 'direct' AND scope_id = ?")
      .bind(mediaId, me.id, convId).first();
    if (!media) throw new HttpError(403, 'media is not available for this chat');
  }

  // Sending the same client_id again returns the same message (safe retries).
  const existing = await env.DB.prepare('SELECT id, created_at FROM messages WHERE sender_id = ? AND client_id = ?')
    .bind(me.id, clientId)
    .first();
  if (existing) return json({ id: existing.id, created_at: existing.created_at });

  const msg = {
    id: crypto.randomUUID(),
    conv_id: conv.id,
    sender_id: me.id,
    client_id: clientId,
    body: body,
    media_id: mediaId,
    reply_preview: replyPreview,
    created_at: Date.now(),
    edited_at: 0,
    deleted: 0,
  };
  const peerId = conv.user_a === me.id ? conv.user_b : conv.user_a;
  await env.DB.batch(
    [
      env.DB.prepare(
        'INSERT INTO messages (id, conv_id, sender_id, client_id, body, media_id, reply_preview, created_at, edited_at, deleted) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 0, 0)',
      ).bind(msg.id, msg.conv_id, msg.sender_id, msg.client_id, msg.body, msg.media_id, msg.reply_preview, msg.created_at),
    ].concat(msgEvents(env, msg, [conv.user_a, conv.user_b], msg.created_at)),
  );
  try { await pushUsers(env, [peerId], { type: 'message', conversation_id: conv.id }); } catch (e) { console.error('push error', String(e)); }
  return json({ id: msg.id, created_at: msg.created_at }, 201);
}

async function loadOwnMessage(env, messageId, me) {
  const row = await env.DB.prepare(
    'SELECT m.id AS id, m.conv_id AS conv_id, m.sender_id AS sender_id, m.client_id AS client_id, m.body AS body, ' +
      'm.reply_preview AS reply_preview, m.created_at AS created_at, m.edited_at AS edited_at, m.deleted AS deleted, m.media_id AS media_id, ' +
      'c.user_a AS user_a, c.user_b AS user_b, c.status AS status ' +
      'FROM messages m JOIN conversations c ON c.id = m.conv_id WHERE m.id = ?',
  )
    .bind(messageId)
    .first();
  if (!row || row.sender_id !== me.id) throw new HttpError(404, 'message not found');
  if (row.status !== 'active') throw new HttpError(403, 'chat is not active');
  if (row.deleted === 1) throw new HttpError(409, 'message was deleted');
  return row;
}

async function editMessage(request, env, me, messageId) {
  const b = await readJson(request);
  const body = String(b.body || '');
  if (body.trim().length === 0 || body.length > MAX_BODY_CHARS) throw new HttpError(400, 'invalid message');
  const row = await loadOwnMessage(env, messageId, me);
  const now = Date.now();
  if (now - row.created_at > EDIT_WINDOW_MS) throw new HttpError(403, 'edit window has passed');
  row.body = body;
  row.edited_at = now;
  await env.DB.batch(
    [env.DB.prepare('UPDATE messages SET body = ?, edited_at = ? WHERE id = ?').bind(body, now, row.id)].concat(
      msgEvents(env, row, [row.user_a, row.user_b], now),
    ),
  );
  return json({ id: row.id, edited_at: now });
}

async function deleteMessage(env, me, messageId) {
  const row = await loadOwnMessage(env, messageId, me);
  const now = Date.now();
  if (now - row.created_at > DELETE_WINDOW_MS) throw new HttpError(403, 'delete window has passed');
  row.body = '';
  row.reply_preview = null;
  row.deleted = 1;
  await env.DB.batch(
    [
      env.DB.prepare("UPDATE messages SET body = '', reply_preview = NULL, deleted = 1 WHERE id = ?").bind(row.id),
    ].concat(msgEvents(env, row, [row.user_a, row.user_b], now)),
  );
  return json({ id: row.id, deleted: true });
}

async function sync(url, env, me) {
  const cursor = Math.max(0, Number(url.searchParams.get('cursor') || 0) || 0);
  const result = await env.DB.prepare(
    'SELECT id, type, payload FROM events WHERE user_id = ? AND id > ? ORDER BY id ASC LIMIT ?',
  )
    .bind(me.id, cursor, SYNC_PAGE)
    .all();
  const rows = result.results || [];
  return json({
    events: rows.map((r) => ({ id: r.id, type: r.type, data: JSON.parse(r.payload) })),
    more: rows.length === SYNC_PAGE,
  });
}

// ---------- router ----------

async function route(request, env) {
  const url = new URL(request.url);
  const path = url.pathname;
  const method = request.method;

  if (path === '/' || path === '/health') return json({ ok: true, name: 'nyx-server' });

  if (method === 'POST' && path === '/v1/register') return register(request, env);
  if (method === 'POST' && path === '/v1/login') return login(request, env);

  // Everything below needs a valid token.
  const me = await authenticate(request, env);

  if (method === 'POST' && path === '/v1/logout') {
    const body = await readJson(request);
    const deviceToken = String(body.device_token || '').slice(0, 4096);
    const now = Date.now();
    await env.DB.batch([
      env.DB.prepare('UPDATE tokens SET revoked_at = ? WHERE token_hash = ? AND revoked_at IS NULL').bind(now, me.token_hash),
      deviceToken ? env.DB.prepare('DELETE FROM device_tokens WHERE user_id=? AND token=?').bind(me.id, deviceToken) : env.DB.prepare('SELECT 1'),
    ]);
    return json({ ok: true });
  }
  if (method === 'POST' && path === '/v1/logout-all') {
    const now = Date.now();
    await env.DB.batch([
      env.DB.prepare('UPDATE tokens SET revoked_at = ? WHERE user_id = ? AND revoked_at IS NULL').bind(now, me.id),
      env.DB.prepare('DELETE FROM device_tokens WHERE user_id=?').bind(me.id),
    ]);
    return json({ ok: true });
  }

  if (method === 'GET' && path === '/v1/users/lookup') return lookupUser(url, env);
  if (method === 'GET' && path === '/v1/sync') return sync(url, env, me);
  if (method === 'POST' && path === '/v1/requests') return createRequest(request, env, me);
  if (method === 'POST' && path === '/v1/messages') return sendMessage(request, env, me);

  let m = /^\/v1\/requests\/([0-9a-f-]{36})\/respond$/.exec(path);
  if (method === 'POST' && m) return respondToRequest(request, env, me, m[1]);

  m = /^\/v1\/messages\/([0-9a-f-]{36})\/edit$/.exec(path);
  if (method === 'POST' && m) return editMessage(request, env, me, m[1]);

  m = /^\/v1\/messages\/([0-9a-f-]{36})\/delete$/.exec(path);
  if (method === 'POST' && m) return deleteMessage(env, me, m[1]);

  const extended = await extendedRoute(request, env, me);
  if (extended) return extended;
  throw new HttpError(404, 'not found');
}

export default {
  async fetch(request, env) {
    try {
      return await route(request, env);
    } catch (err) {
      if (err instanceof HttpError) return json({ error: err.message }, err.status, err.headers);
      const text = String((err && err.message) || err);
      if (text.indexOf('UNIQUE') !== -1) return json({ error: 'conflict' }, 409);
      console.error(text);
      return json({ error: 'server error' }, 500);
    }
  },
};
