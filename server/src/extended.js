// Nyx extended feature routes. Authorization is always enforced here on the server.
// Sensitive reads are audit logged. Password hashes, PINs, raw auth tokens and crypto keys
// are never exposed by administrative endpoints.

import { pushUsers } from './fcm.js';
import { ADMIN_REAUTH_WINDOW_MS, isAdminReauthFresh, verifyPassword } from './security.js';

const MAX_GROUP_MEMBERS = 100;
const MAX_UPLOAD_BYTES = 25 * 1024 * 1024;
const ALLOWED_MEDIA = new Set([
  'image/jpeg', 'image/png', 'image/webp', 'image/gif',
  'video/mp4', 'video/webm', 'audio/mpeg', 'audio/mp4', 'audio/ogg', 'audio/webm',
  'application/pdf', 'text/plain',
]);

class ExtendedError extends Error {
  constructor(status, message) { super(message); this.status = status; }
}
const out = (data, status = 200, headers = {}) => new Response(JSON.stringify(data), {
  status, headers: { 'content-type': 'application/json; charset=utf-8', 'cache-control': 'no-store', ...headers },
});
const id = () => crypto.randomUUID();
const text = (v, max = 500) => String(v ?? '').trim().slice(0, max);
const safeJson = (value, fallback = []) => { try { return JSON.parse(value || ''); } catch { return fallback; } };

async function readBodyJson(request, maxBytes = 400000) {
  const declared = Number(request.headers.get('content-length') || 0);
  if (declared > maxBytes) throw new ExtendedError(413, 'request too large');
  if (!request.body) throw new ExtendedError(400, 'invalid json');
  const reader = request.body.getReader(); const chunks = []; let size = 0;
  try {
    while (true) {
      const { value, done } = await reader.read();
      if (done) break;
      if (!value) continue;
      size += value.byteLength;
      if (size > maxBytes) { await reader.cancel(); throw new ExtendedError(413, 'request too large'); }
      chunks.push(value);
    }
  } catch (error) {
    try { await reader.cancel(); } catch (_) {}
    if (error instanceof ExtendedError) throw error;
    throw new ExtendedError(400, 'invalid json');
  }
  if (!size || (declared && declared !== size)) throw new ExtendedError(400, 'invalid json');
  const bytes = new Uint8Array(size); let offset = 0;
  for (const chunk of chunks) { bytes.set(chunk, offset); offset += chunk.byteLength; }
  try {
    const value = JSON.parse(new TextDecoder('utf-8', { fatal: true }).decode(bytes));
    if (value === null || typeof value !== 'object' || Array.isArray(value)) throw new Error('not object');
    return value;
  } catch (_) { throw new ExtendedError(400, 'invalid json'); }
}

async function audit(env, actor, action, entityType, entityId, details = {}, request = null) {
  const ip = request?.headers.get('cf-connecting-ip') || '';
  const ipHash = ip ? Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256', new TextEncoder().encode('nyx:audit:' + ip)))).map(x => x.toString(16).padStart(2, '0')).join('') : '';
  await env.DB.prepare('INSERT INTO admin_audit(actor_id,action,entity_type,entity_id,details_json,ip_hash,created_at) VALUES(?,?,?,?,?,?,?)')
    .bind(actor.id, action, entityType, String(entityId), JSON.stringify(details), ipHash, Date.now()).run();
}

const ADMIN_REAUTH_ATTEMPT_WINDOW_MS = 15 * 60 * 1000;
const ADMIN_REAUTH_MAX_FAILURES = 5;

function requireRecentAdminReauth(me) {
  if (!isAdminReauthFresh(me.admin_reauth_at)) {
    throw new ExtendedError(428, 'admin reauthentication required');
  }
}

async function adminReauthenticate(request, env, me) {
  if (!['admin', 'super_admin'].includes(me.role)) {
    throw new ExtendedError(403, 'administrative account required');
  }

  const body = await readBodyJson(request, 8192);
  const password = typeof body.password === 'string' ? body.password : '';
  if (!password || password.length > 128) {
    throw new ExtendedError(400, 'valid password required');
  }

  const now = Date.now();
  const cutoff = now - ADMIN_REAUTH_ATTEMPT_WINDOW_MS;
  // Bound pseudonymous attempt records; retain only the most recent 24 hours.
  await env.DB.prepare('DELETE FROM admin_reauth_attempts WHERE updated_at < ?')
    .bind(now - 24 * 60 * 60 * 1000).run();
  const ip = request.headers.get('cf-connecting-ip') || 'unknown-ip';
  const ipDigest = await crypto.subtle.digest(
    'SHA-256',
    new TextEncoder().encode('nyx:admin-reauth-ip:' + ip),
  );
  const ipHash = Array.from(new Uint8Array(ipDigest))
    .map((value) => value.toString(16).padStart(2, '0'))
    .join('');

  const attempts = await env.DB.prepare(
    'SELECT attempt_count,window_started_at,blocked_until FROM admin_reauth_attempts WHERE user_id=? AND ip_hash=?',
  ).bind(me.id, ipHash).first();
  if (attempts?.blocked_until > now) {
    return out(
      { error: 'too many reauthentication attempts; try again later' },
      429,
      { 'retry-after': String(Math.max(1, Math.ceil((attempts.blocked_until - now) / 1000))) },
    );
  }

  const user = await env.DB.prepare(
    "SELECT pass_salt,pass_hash FROM users WHERE id=? AND role IN ('admin','super_admin') AND account_status='active'",
  ).bind(me.id).first();
  const verified = user ? await verifyPassword(password, user.pass_salt, user.pass_hash) : false;

  if (!verified) {
    await env.DB.prepare(
      'INSERT INTO admin_reauth_attempts(user_id,ip_hash,attempt_count,window_started_at,blocked_until,updated_at) ' +
      'VALUES(?,?,1,?,0,?) ' +
      'ON CONFLICT(user_id,ip_hash) DO UPDATE SET ' +
      'attempt_count=CASE WHEN admin_reauth_attempts.window_started_at<=? THEN 1 ELSE admin_reauth_attempts.attempt_count+1 END, ' +
      'window_started_at=CASE WHEN admin_reauth_attempts.window_started_at<=? THEN ? ELSE admin_reauth_attempts.window_started_at END, ' +
      'blocked_until=CASE WHEN (CASE WHEN admin_reauth_attempts.window_started_at<=? THEN 1 ELSE admin_reauth_attempts.attempt_count+1 END)>=? THEN ? ELSE 0 END, ' +
      'updated_at=?',
    ).bind(
      me.id, ipHash, now, now,
      cutoff, cutoff, now, cutoff, ADMIN_REAUTH_MAX_FAILURES,
      now + ADMIN_REAUTH_ATTEMPT_WINDOW_MS, now,
    ).run();
    throw new ExtendedError(401, 'password verification failed');
  }

  await env.DB.prepare(
    'DELETE FROM admin_reauth_attempts WHERE user_id=? AND ip_hash=?',
  ).bind(me.id, ipHash).run();

  const updated = await env.DB.prepare(
    'UPDATE tokens SET admin_reauth_at=? WHERE token_hash=? AND revoked_at IS NULL AND expires_at>?',
  ).bind(now, me.token_hash, now).run();
  if (!(updated.meta?.changes || 0)) {
    throw new ExtendedError(401, 'session expired or revoked');
  }

  await audit(
    env,
    me,
    'admin_reauthentication',
    'admin_session',
    me.session_id,
    { valid_for_ms: ADMIN_REAUTH_WINDOW_MS },
    request,
  );
  return out({ ok: true, reauth_expires_at: now + ADMIN_REAUTH_WINDOW_MS });
}

function googleBase64UrlBytes(value) {
  const normalized=value.replace(/-/g,'+').replace(/_/g,'/');
  const padded=normalized+'='.repeat((4-normalized.length%4)%4);
  const raw=atob(padded); const out=new Uint8Array(raw.length);
  for(let i=0;i<raw.length;i++) out[i]=raw.charCodeAt(i);
  return out;
}
async function createGoogleSessionToken(env,userId,now,deviceInfo={}) {
  const token=Array.from(crypto.getRandomValues(new Uint8Array(32))).map(v=>v.toString(16).padStart(2,'0')).join('');
  const tokenHash=Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256',new TextEncoder().encode(token)))).map(v=>v.toString(16).padStart(2,'0')).join('');
  const sessionId=id(); const expires=now+30*24*60*60*1000;
  const deviceName=text(deviceInfo.device_name,80)||'Unknown device'; const platform=text(deviceInfo.platform,20)||'unknown';
  await env.DB.prepare('INSERT INTO tokens(token_hash,user_id,created_at,expires_at,revoked_at,session_id,device_name,platform,last_seen_at) VALUES(?,?,?,?,NULL,?,?,?,?)').bind(tokenHash,userId,now,expires,sessionId,deviceName,platform,now).run();
  return token;
}
async function verifyGoogleIdToken(token, env) {
  if (!env.GOOGLE_CLIENT_ID) throw new ExtendedError(503,'Google sign-in is not configured');
  if (typeof token !== 'string' || token.length < 100 || token.length > 8192) throw new ExtendedError(400,'invalid Google credential');
  const parts = token.split('.'); if (parts.length !== 3) throw new ExtendedError(401,'invalid Google credential');
  const header = JSON.parse(new TextDecoder().decode(googleBase64UrlBytes(parts[0])));
  const claims = JSON.parse(new TextDecoder().decode(googleBase64UrlBytes(parts[1])));
  if (header.alg !== 'RS256' || !header.kid) throw new ExtendedError(401,'invalid Google credential');
  const response = await fetch('https://www.googleapis.com/oauth2/v3/certs');
  if (!response.ok) throw new ExtendedError(503,'Google verification is temporarily unavailable');
  const keySet = await response.json(); const jwk = (keySet.keys || []).find(k => k.kid === header.kid && k.kty === 'RSA');
  if (!jwk) throw new ExtendedError(401,'invalid Google credential');
  const key = await crypto.subtle.importKey('jwk',jwk,{name:'RSASSA-PKCS1-v1_5',hash:'SHA-256'},false,['verify']);
  const valid = await crypto.subtle.verify('RSASSA-PKCS1-v1_5',key,googleBase64UrlBytes(parts[2]),new TextEncoder().encode(parts[0]+'.'+parts[1]));
  const now = Math.floor(Date.now()/1000);
  const audience = Array.isArray(claims.aud) ? claims.aud.includes(env.GOOGLE_CLIENT_ID) : claims.aud === env.GOOGLE_CLIENT_ID;
  if (!valid || !audience || !['accounts.google.com','https://accounts.google.com'].includes(claims.iss) || claims.exp <= now || claims.iat > now+60 || claims.email_verified !== true || !claims.sub || !claims.email) {
    throw new ExtendedError(401,'Google credential is invalid or expired');
  }
  return claims;
}
export async function googleAuth(request, env) {
  const b = await readBodyJson(request);
  const claims = await verifyGoogleIdToken(b.id_token,env);
  const email = String(claims.email).toLowerCase();
  let user = await env.DB.prepare("SELECT id,username,display_name,role FROM users WHERE google_sub=? OR email=? COLLATE NOCASE LIMIT 1").bind(claims.sub,email).first();
  const now=Date.now();
  if (user) {
    await env.DB.prepare('UPDATE users SET google_sub=COALESCE(google_sub,?),email_verified_at=COALESCE(email_verified_at,?) WHERE id=?').bind(claims.sub,now,user.id).run();
  } else {
    const username=text(b.username,20); const phone=text(b.phone_e164,16); const birthDate=text(b.birth_date,10);
    const displayName=text(b.display_name || claims.name,50);
    if (!/^[A-Za-z0-9_]{3,20}$/.test(username) || !/^\+[1-9][0-9]{7,14}$/.test(phone) || !/^\d{4}-\d{2}-\d{2}$/.test(birthDate) || Number.isNaN(Date.parse(birthDate)) || Date.parse(birthDate)>Date.now() || !displayName) {
      throw new ExtendedError(409,'complete username, phone number and birth date to create the account');
    }
    const duplicate = await env.DB.prepare('SELECT id FROM users WHERE username=? COLLATE NOCASE OR phone_e164=?').bind(username,phone).first();
    if (duplicate) throw new ExtendedError(409,'username or phone number is already in use');
    const salt = Array.from(crypto.getRandomValues(new Uint8Array(16))).map(v=>v.toString(16).padStart(2,'0')).join('');
    const randomPassword = Array.from(crypto.getRandomValues(new Uint8Array(32))).map(v=>v.toString(16).padStart(2,'0')).join('');
    const passwordKey = await crypto.subtle.importKey('raw',new TextEncoder().encode(randomPassword),'PBKDF2',false,['deriveBits']);
    const saltBytes = new Uint8Array(salt.match(/../g).map(h=>parseInt(h,16)));
    const bits = await crypto.subtle.deriveBits({name:'PBKDF2',hash:'SHA-256',salt:saltBytes,iterations:100000},passwordKey,256);
    const passHash = Array.from(new Uint8Array(bits)).map(v=>v.toString(16).padStart(2,'0')).join('');
    const uid=id();
    await env.DB.prepare("INSERT INTO users(id,username,display_name,pass_salt,pass_hash,created_at,role,email,phone_e164,birth_date,email_verified_at,google_sub) VALUES(?,?,?,?,?,?, 'user',?,?,?,?,?)")
      .bind(uid,username,displayName,salt,passHash,now,email,phone,birthDate,now,claims.sub).run();
    user={id:uid,username,display_name:displayName,role:'user'};
  }
  const token = await createGoogleSessionToken(env,user.id,now,b);
  return out({token:token,expires_at:now+30*24*60*60*1000,user:{id:user.id,username:user.username,display_name:user.display_name,email:email}});
}
async function requestEmailVerification(request, env, me) {
  const user = await env.DB.prepare('SELECT email,email_verified_at FROM users WHERE id=?').bind(me.id).first();
  if (!user || !user.email) throw new ExtendedError(400,'add an email address first');
  if (user.email_verified_at) return out({ok:true,verified:true});
  if (!env.EMAIL || !env.EMAIL_FROM) throw new ExtendedError(503,'email verification is not configured');
  const last=await env.DB.prepare('SELECT created_at FROM email_verification_codes WHERE user_id=? ORDER BY created_at DESC LIMIT 1').bind(me.id).first();
  if (last && Date.now()-last.created_at < 60000) throw new ExtendedError(429,'wait before requesting another verification email');
  const code=String(crypto.getRandomValues(new Uint32Array(1))[0]%1000000).padStart(6,'0');
  const hash=await crypto.subtle.digest('SHA-256',new TextEncoder().encode('nyx:email-verify:'+me.id+':'+code));
  const codeHash=Array.from(new Uint8Array(hash)).map(v=>v.toString(16).padStart(2,'0')).join('');
  const now=Date.now();
  await env.DB.batch([
    env.DB.prepare('DELETE FROM email_verification_codes WHERE user_id=?').bind(me.id),
    env.DB.prepare('INSERT INTO email_verification_codes(id,user_id,code_hash,expires_at,attempts,created_at,used_at) VALUES(?,?,?,?,0,?,NULL)').bind(id(),me.id,codeHash,now+15*60*1000,now)
  ]);
  await env.EMAIL.send({to:user.email,from:{email:env.EMAIL_FROM,name:'Nyx'},subject:'تأكيد بريد Nyx',text:'رمز تأكيد بريدك: '+code+'\nينتهي خلال 15 دقيقة.',html:'<p>رمز تأكيد بريد Nyx:</p><h2>'+code+'</h2><p>ينتهي خلال 15 دقيقة.</p>'});
  return out({ok:true,sent:true});
}
async function confirmEmailVerification(request, env, me) {
  const b=await readBodyJson(request); const code=text(b.code,6);
  if (!/^\d{6}$/.test(code)) throw new ExtendedError(400,'invalid verification code');
  const row=await env.DB.prepare('SELECT id,code_hash,expires_at,attempts FROM email_verification_codes WHERE user_id=? AND used_at IS NULL ORDER BY created_at DESC LIMIT 1').bind(me.id).first();
  const digest=await crypto.subtle.digest('SHA-256',new TextEncoder().encode('nyx:email-verify:'+me.id+':'+code));
  const hash=Array.from(new Uint8Array(digest)).map(v=>v.toString(16).padStart(2,'0')).join('');
  if (!row || row.expires_at<=Date.now() || row.attempts>=5 || hash!==row.code_hash) {
    if (row) await env.DB.prepare('UPDATE email_verification_codes SET attempts=attempts+1 WHERE id=?').bind(row.id).run();
    throw new ExtendedError(400,'verification code is invalid or expired');
  }
  const now=Date.now();
  await env.DB.batch([env.DB.prepare('UPDATE email_verification_codes SET used_at=? WHERE id=?').bind(now,row.id),env.DB.prepare('UPDATE users SET email_verified_at=? WHERE id=?').bind(now,me.id)]);
  return out({ok:true,verified:true});
}

async function capabilities(env, userId) {
  const row = await env.DB.prepare('SELECT capabilities_json, active FROM admin_profiles WHERE user_id=?').bind(userId).first();
  if (!row || row.active !== 1) return [];
  return safeJson(row.capabilities_json, []);
}
async function requireAdmin(env, me, cap = null) {
  if (me.role === 'super_admin') {
    await requireSuper(me);
    return;
  }
  if (me.role !== 'admin') throw new ExtendedError(403, 'admin access required');
  const caps = await capabilities(env, me.id);
  if (cap && !caps.includes(cap)) throw new ExtendedError(403, 'permission denied');
  requireRecentAdminReauth(me);
}
async function requireSuper(me) {
  if (me.role !== 'super_admin') throw new ExtendedError(403, 'super admin access required');
  requireRecentAdminReauth(me);
}
async function groupMember(env, groupId, userId) {
  const row = await env.DB.prepare('SELECT role FROM group_members WHERE group_id=? AND user_id=?').bind(groupId, userId).first();
  if (!row) throw new ExtendedError(404, 'group not found');
  return row;
}
async function canReadScope(env, me, type, scopeId, allowSuperAdmin = true) {
  // Super Admin can inspect all stored media; every such access is audited.
  if (allowSuperAdmin && me.role === 'super_admin') {
    await requireSuper(me);
    await audit(env, me, 'view_media_scope', 'media_scope', scopeId, { scope_type: type });
    return;
  }
  if (type === 'direct') {
    const c = await env.DB.prepare("SELECT id FROM conversations WHERE id=? AND status='active' AND (user_a=? OR user_b=?)")
      .bind(scopeId, me.id, me.id).first();
    if (!c) throw new ExtendedError(403, 'not a conversation member');
  } else if (type === 'group') {
    await groupMember(env, scopeId, me.id);
  } else throw new ExtendedError(400, 'invalid media scope');
}

async function groupCreate(request, env, me) {
  const b = await readBodyJson(request);
  const name = text(b.name, 80);
  const description = text(b.description, 500);
  const members = Array.isArray(b.members) ? [...new Set(b.members.map(x => text(x, 20)).filter(Boolean))] : [];
  if (!name) throw new ExtendedError(400, 'group name required');
  if (members.length + 1 > MAX_GROUP_MEMBERS) throw new ExtendedError(400, 'group member limit exceeded');
  const groupId = id();
  const now = Date.now();
  const statements = [
    env.DB.prepare('INSERT INTO groups(id,name,description,owner_id,created_at,updated_at) VALUES(?,?,?,?,?,?)').bind(groupId, name, description, me.id, now, now),
    env.DB.prepare("INSERT INTO group_members(group_id,user_id,role,added_by,joined_at) VALUES(?,?,'owner',?,?)").bind(groupId, me.id, me.id, now),
  ];
  for (const username of members) {
    const user = await env.DB.prepare("SELECT id,account_status FROM users WHERE username=?").bind(username).first();
    if (!user || user.account_status !== 'active') throw new ExtendedError(404, 'active user not found: ' + username);
    if (user.id === me.id) continue;
    statements.push(env.DB.prepare("INSERT OR IGNORE INTO group_members(group_id,user_id,role,added_by,joined_at) VALUES(?,?,'member',?,?)").bind(groupId, user.id, me.id, now));
    statements.push(env.DB.prepare("INSERT INTO events(user_id,type,payload,created_at) VALUES(?,'group',?,?)").bind(user.id, JSON.stringify({ id: groupId, name, action: 'added' }), now));
  }
  await env.DB.batch(statements);
  try {
    const recipientIds = [];
    for (const username of members) {
      const row = await env.DB.prepare('SELECT id FROM users WHERE username=?').bind(username).first();
      if (row && row.id !== me.id) recipientIds.push(row.id);
    }
    await pushUsers(env, recipientIds, { type: 'group_added', group_id: groupId });
  } catch (e) { console.error('push error', String(e)); }
  return out({ id: groupId, name, member_count: members.filter(x => x.toLowerCase() !== me.username.toLowerCase()).length + 1 }, 201);
}

async function groupList(env, me) {
  const rows = await env.DB.prepare(
    'SELECT g.id,g.name,g.description,g.owner_id,g.created_at,g.updated_at,gm.role,' +
    '(SELECT COUNT(*) FROM group_members x WHERE x.group_id=g.id) AS member_count,' +
    '(SELECT body FROM group_messages m WHERE m.group_id=g.id ORDER BY m.created_at DESC LIMIT 1) AS last_message,' +
    '(SELECT created_at FROM group_messages m WHERE m.group_id=g.id ORDER BY m.created_at DESC LIMIT 1) AS last_message_at ' +
    'FROM groups g JOIN group_members gm ON gm.group_id=g.id WHERE gm.user_id=? ORDER BY COALESCE(last_message_at,g.updated_at) DESC'
  ).bind(me.id).all();
  return out({ groups: rows.results || [] });
}

async function groupMembersList(env, me, groupId) {
  await groupMember(env, groupId, me.id);
  const rows = await env.DB.prepare("SELECT u.id,u.username,u.display_name,gm.role,gm.joined_at FROM group_members gm JOIN users u ON u.id=gm.user_id WHERE gm.group_id=? ORDER BY CASE gm.role WHEN 'owner' THEN 0 WHEN 'admin' THEN 1 ELSE 2 END,gm.joined_at")
    .bind(groupId).all();
  return out({ members: rows.results || [] });
}

async function groupUpdate(request, env, me, groupId) {
  if (me.role === 'super_admin') await requireSuper(me);
  const membership = me.role === 'super_admin' ? { role: 'owner' } : await groupMember(env, groupId, me.id);
  if (!['owner','admin'].includes(membership.role)) throw new ExtendedError(403, 'group admin required');
  const b = await readBodyJson(request);
  const name = text(b.name,80); const description = text(b.description,500);
  if (!name) throw new ExtendedError(400,'group name required');
  const now = Date.now();
  const result = await env.DB.prepare('UPDATE groups SET name=?,description=?,updated_at=? WHERE id=?').bind(name,description,now,groupId).run();
  if (!result.meta?.changes) throw new ExtendedError(404,'group not found');
  const members = await env.DB.prepare('SELECT user_id FROM group_members WHERE group_id=?').bind(groupId).all();
  if ((members.results || []).length) await env.DB.batch((members.results || []).map(m =>
    env.DB.prepare("INSERT INTO events(user_id,type,payload,created_at) VALUES(?,'group',?,?)")
      .bind(m.user_id,JSON.stringify({id:groupId,name,action:'updated'}),now)
  ));
  try { await pushUsers(env,(members.results || []).map(m=>m.user_id).filter(uid=>uid!==me.id),{type:'group_updated',group_id:groupId}); } catch (e) { console.error('push error',String(e)); }
  await audit(env,me,'update_group','group',groupId,{name,description_changed:true},request);
  return out({ok:true,name,description});
}

async function groupLeave(env, me, groupId, request) {
  const membership = await groupMember(env,groupId,me.id);
  if (membership.role === 'owner') throw new ExtendedError(409,'group owner must transfer ownership before leaving');
  const now = Date.now();
  const members = await env.DB.prepare('SELECT user_id FROM group_members WHERE group_id=?').bind(groupId).all();
  const statements = [env.DB.prepare('DELETE FROM group_members WHERE group_id=? AND user_id=?').bind(groupId,me.id)];
  for (const member of members.results || []) statements.push(
    env.DB.prepare("INSERT INTO events(user_id,type,payload,created_at) VALUES(?,'group',?,?)")
      .bind(member.user_id,JSON.stringify({id:groupId,action:member.user_id===me.id?'left':'member_left',username:me.username}),now)
  );
  await env.DB.batch(statements);
  try { await pushUsers(env,(members.results || []).map(m=>m.user_id).filter(uid=>uid!==me.id),{type:'group_updated',group_id:groupId}); } catch (e) { console.error('push error',String(e)); }
  await audit(env,me,'leave_group','group',groupId,{},request);
  return out({ok:true});
}

async function deleteGroupData(env, groupId) {
  const media = await env.DB.prepare("SELECT id,object_key FROM media_assets WHERE scope_type='group' AND scope_id=?").bind(groupId).all();
  const retained = await env.DB.prepare('SELECT DISTINCT evidence_media_id FROM reports WHERE group_id=? AND evidence_media_id IS NOT NULL').bind(groupId).all();
  const retainedIds = new Set((retained.results || []).map(row => row.evidence_media_id));
  for (const row of media.results || []) {
    // Keep reported attachments available as moderation evidence after group deletion.
    if (retainedIds.has(row.id)) continue;
    if (env.MEDIA_BUCKET) { try { await env.MEDIA_BUCKET.delete(row.object_key); } catch (e) { console.error('R2 group cleanup failed', String(e)); } }
    await env.DB.prepare('DELETE FROM media_assets WHERE id=?').bind(row.id).run();
  }
  // Keep moderation history/evidence while detaching its group foreign key.
  await env.DB.prepare('UPDATE reports SET group_id=NULL,group_message_id=NULL WHERE group_id=?').bind(groupId).run();
  await env.DB.prepare('DELETE FROM groups WHERE id=?').bind(groupId).run();
}

async function groupDelete(env, me, groupId, request) {
  if (me.role === 'super_admin') await requireSuper(me);
  const membership = me.role === 'super_admin' ? { role:'owner' } : await groupMember(env,groupId,me.id);
  if (membership.role !== 'owner') throw new ExtendedError(403,'group owner required');
  const group = await env.DB.prepare('SELECT id,name FROM groups WHERE id=?').bind(groupId).first();
  if (!group) throw new ExtendedError(404,'group not found');
  const members = await env.DB.prepare('SELECT user_id FROM group_members WHERE group_id=?').bind(groupId).all();
  const memberIds = (members.results || []).map(m=>m.user_id);
  if (memberIds.length) await env.DB.batch(memberIds.map(uid =>
    env.DB.prepare("INSERT INTO events(user_id,type,payload,created_at) VALUES(?,'group',?,?)")
      .bind(uid,JSON.stringify({id:groupId,action:'deleted',name:group.name}),Date.now())
  ));
  await deleteGroupData(env,groupId);
  try { await pushUsers(env,memberIds,{type:'group_deleted'}); } catch (e) { console.error('push error',String(e)); }
  await audit(env,me,'delete_owned_group','group',groupId,{name:group.name},request);
  return out({ok:true});
}

async function groupMessages(env, me, groupId, url) {
  await groupMember(env, groupId, me.id);
  const before = Math.max(0, Number(url.searchParams.get('before') || 0));
  const rows = await env.DB.prepare(
    'SELECT m.id,m.sender_id,u.username,u.display_name,m.body,m.media_id,m.created_at,m.deleted ' +
    'FROM group_messages m JOIN users u ON u.id=m.sender_id WHERE m.group_id=? AND (?=0 OR m.created_at < ?) ORDER BY m.created_at DESC LIMIT 100'
  ).bind(groupId, before, before).all();
  return out({ messages: (rows.results || []).reverse() });
}

async function groupSend(request, env, me, groupId) {
  await groupMember(env, groupId, me.id);
  const b = await readBodyJson(request);
  const body = text(b.body, 100000);
  const clientId = text(b.client_id, 64);
  const mediaId = text(b.media_id, 64) || null;
  if (clientId.length < 8 || (!body && !mediaId)) throw new ExtendedError(400, 'message content required');
  if (mediaId) {
    const media = await env.DB.prepare("SELECT id FROM media_assets WHERE id=? AND owner_id=? AND scope_type='group' AND scope_id=?").bind(mediaId, me.id, groupId).first();
    if (!media) throw new ExtendedError(403, 'media not available for this group');
  }
  const existing = await env.DB.prepare('SELECT id,created_at FROM group_messages WHERE sender_id=? AND group_id=? AND client_id=?').bind(me.id, groupId, clientId).first();
  if (existing) return out(existing);
  const msgId = id(); const now = Date.now();
  const members = await env.DB.prepare('SELECT user_id FROM group_members WHERE group_id=?').bind(groupId).all();
  const statements = [env.DB.prepare('INSERT INTO group_messages(id,group_id,sender_id,client_id,body,media_id,created_at) VALUES(?,?,?,?,?,?,?)').bind(msgId, groupId, me.id, clientId, body, mediaId, now)];
  for (const m of members.results || []) statements.push(
    env.DB.prepare("INSERT INTO events(user_id,type,payload,created_at) VALUES(?,'group_msg',?,?)")
      .bind(m.user_id, JSON.stringify({ id: msgId, group_id: groupId, sender_id: me.id, body, media_id: mediaId, created_at: now }), now)
  );
  await env.DB.batch(statements);
  try { await pushUsers(env, (members.results || []).map(m => m.user_id).filter(uid => uid !== me.id), { type: 'group_message', group_id: groupId }); } catch (e) { console.error('push error', String(e)); }
  return out({ id: msgId, created_at: now }, 201);
}

async function groupMembersAction(request, env, me, groupId) {
  if (me.role === 'super_admin') await requireSuper(me);
  const actorRole = me.role === 'super_admin' ? { role: 'owner' } : await groupMember(env, groupId, me.id);
  if (!['owner', 'admin'].includes(actorRole.role)) throw new ExtendedError(403, 'group admin required');
  const b = await readBodyJson(request); const username = text(b.username, 20); const action = text(b.action, 12);
  const target = await env.DB.prepare("SELECT id,account_status FROM users WHERE username=?").bind(username).first();
  if (!target || target.account_status !== 'active') throw new ExtendedError(404, 'active user not found');
  const now = Date.now();
  if (action === 'add') {
    const existing = await env.DB.prepare('SELECT 1 AS yes FROM group_members WHERE group_id=? AND user_id=?').bind(groupId,target.id).first();
    if (!existing) {
      const count = await env.DB.prepare('SELECT COUNT(*) AS n FROM group_members WHERE group_id=?').bind(groupId).first();
      if ((count?.n || 0) >= MAX_GROUP_MEMBERS) throw new ExtendedError(400, 'group member limit exceeded');
      await env.DB.prepare("INSERT INTO group_members(group_id,user_id,role,added_by,joined_at) VALUES(?,?,'member',?,?)").bind(groupId,target.id,me.id,now).run();
      await env.DB.prepare("INSERT INTO events(user_id,type,payload,created_at) VALUES(?,'group',?,?)").bind(target.id,JSON.stringify({id:groupId,action:'added'}),now).run();
      try { await pushUsers(env, [target.id], { type: 'group_added', group_id: groupId }); } catch (e) { console.error('push error', String(e)); }
    }
  } else if (action === 'remove') {
    if (target.id === me.id && actorRole.role === 'owner') throw new ExtendedError(400, 'transfer ownership before leaving');
    const removed = await env.DB.prepare("DELETE FROM group_members WHERE group_id=? AND user_id=? AND role<>'owner'").bind(groupId,target.id).run();
    if (!removed.meta?.changes) throw new ExtendedError(404, 'member not found or cannot remove owner');
    await env.DB.prepare("INSERT INTO events(user_id,type,payload,created_at) VALUES(?,'group',?,?)")
      .bind(target.id,JSON.stringify({id:groupId,action:'removed'}),now).run();
    try { await pushUsers(env,[target.id],{type:'group_removed'}); } catch (e) { console.error('push error',String(e)); }
  } else if (action === 'promote' || action === 'demote') {
    if (actorRole.role !== 'owner') throw new ExtendedError(403,'only the group owner can change admin roles');
    if (target.id === me.id) throw new ExtendedError(400,'owner cannot change own role');
    const changed = await env.DB.prepare("UPDATE group_members SET role=? WHERE group_id=? AND user_id=? AND role<>'owner'")
      .bind(action === 'promote' ? 'admin' : 'member',groupId,target.id).run();
    if (!changed.meta?.changes) throw new ExtendedError(404,'member not found');
    await env.DB.prepare("INSERT INTO events(user_id,type,payload,created_at) VALUES(?,'group',?,?)")
      .bind(target.id,JSON.stringify({id:groupId,action:'role_changed'}),now).run();
    try { await pushUsers(env,[target.id],{type:'group_updated',group_id:groupId}); } catch (e) { console.error('push error',String(e)); }
  } else if (action === 'transfer_owner') {
    if (actorRole.role !== 'owner' || me.role === 'super_admin' && target.id === me.id) throw new ExtendedError(403,'only the current group owner can transfer ownership');
    if (target.id === me.id) throw new ExtendedError(400,'choose another group member');
    const targetMember = await env.DB.prepare('SELECT role FROM group_members WHERE group_id=? AND user_id=?').bind(groupId,target.id).first();
    if (!targetMember) throw new ExtendedError(404,'new owner must already be a group member');
    await env.DB.batch([
      env.DB.prepare("UPDATE group_members SET role='member' WHERE group_id=? AND role='owner'").bind(groupId),
      env.DB.prepare("UPDATE group_members SET role='owner' WHERE group_id=? AND user_id=?").bind(groupId,target.id),
      env.DB.prepare('UPDATE groups SET owner_id=?,updated_at=? WHERE id=?').bind(target.id,now,groupId),
      env.DB.prepare("INSERT INTO events(user_id,type,payload,created_at) VALUES(?,'group',?,?)").bind(target.id,JSON.stringify({id:groupId,action:'owner_transferred'}),now),
    ]);
    try { await pushUsers(env,[me.id,target.id],{type:'group_updated',group_id:groupId}); } catch (e) { console.error('push error',String(e)); }
  } else throw new ExtendedError(400, 'invalid action');
  await audit(env,me,'group_member_'+action,'group',groupId,{target_user_id:target.id},request);
  return out({ ok: true });
}

async function uploadMedia(request, env, me, url) {
  if (!env.MEDIA_BUCKET) throw new ExtendedError(503, 'media storage is not configured');
  const scopeType = text(url.searchParams.get('scope_type'), 10);
  const scopeId = text(url.searchParams.get('scope_id'), 64);
  // Super Admin inspection is read-only: uploads must still originate from a conversation/group member.
  await canReadScope(env, me, scopeType, scopeId, false);
  const mime = text(request.headers.get('content-type'), 100).split(';')[0].toLowerCase();
  const declaredLength = Number(request.headers.get('content-length') || 0);
  if (!ALLOWED_MEDIA.has(mime)) throw new ExtendedError(415, 'unsupported media type');
  if (declaredLength > MAX_UPLOAD_BYTES) throw new ExtendedError(413, 'media must not exceed 25 MB');
  if (!request.body) throw new ExtendedError(400, 'empty upload');
  // Enforce the limit while reading the body. Content-Length alone is not trusted.
  const reader = request.body.getReader();
  const chunks = []; let length = 0;
  try {
    while (true) {
      const { value, done } = await reader.read();
      if (done) break;
      if (value) {
        length += value.byteLength;
        if (length > MAX_UPLOAD_BYTES) {
          await reader.cancel();
          throw new ExtendedError(413, 'media must not exceed 25 MB');
        }
        chunks.push(value);
      }
    }
  } catch (e) {
    try { await reader.cancel(); } catch (_) {}
    throw e;
  }
  if (!length || (declaredLength && declaredLength !== length)) throw new ExtendedError(400, 'upload size mismatch or empty upload');
  const bytes = new Uint8Array(length); let offset = 0;
  for (const chunk of chunks) { bytes.set(chunk, offset); offset += chunk.byteLength; }
  const mediaId = id(); const key = `u/${me.id}/${mediaId}`; const now = Date.now();
  const originalName = text(request.headers.get('x-file-name'), 180);
  await env.MEDIA_BUCKET.put(key, bytes, { httpMetadata: { contentType: mime } });
  try {
    await env.DB.prepare('INSERT INTO media_assets(id,owner_id,scope_type,scope_id,object_key,mime_type,size_bytes,original_name,created_at) VALUES(?,?,?,?,?,?,?,?,?)')
      .bind(mediaId, me.id, scopeType, scopeId, key, mime, length, originalName, now).run();
  } catch (e) { await env.MEDIA_BUCKET.delete(key); throw e; }
  return out({ id: mediaId, mime_type: mime, size_bytes: length, original_name: originalName }, 201);
}

async function downloadMedia(env, me, mediaId, url, request) {
  const media = await env.DB.prepare('SELECT * FROM media_assets WHERE id=?').bind(mediaId).first();
  if (!media) throw new ExtendedError(404, 'media not found');
  const reportId = text(url.searchParams.get('report_id'),64);
  if (reportId) {
    await requireAdmin(env,me,'review_reports');
    const report = await env.DB.prepare('SELECT id FROM reports WHERE id=? AND evidence_media_id=?').bind(reportId,mediaId).first();
    if (!report) throw new ExtendedError(403,'media is not evidence for this report');
    await audit(env,me,'download_report_evidence','report',reportId,{media_id:mediaId},request);
  } else {
    await canReadScope(env, me, media.scope_type, media.scope_id);
    if (me.role !== 'super_admin') await audit(env,me,'download_member_media','media',mediaId,{scope_type:media.scope_type},request);
  }
  if (!env.MEDIA_BUCKET) throw new ExtendedError(503, 'media storage is not configured');
  const object = await env.MEDIA_BUCKET.get(media.object_key);
  if (!object) throw new ExtendedError(404, 'media object missing');
  return new Response(object.body, { headers: {
    'content-type': media.mime_type, 'content-length': String(media.size_bytes),
    'content-disposition': 'inline; filename="' + media.original_name.replace(/[\r\n"\\]/g, '_') + '"',
    'cache-control': 'private, no-store', 'x-content-type-options': 'nosniff'
  } });
}

async function createReport(request, env, me) {
  const b = await readBodyJson(request);
  const targetUsername = text(b.target_username, 20);
  let target = targetUsername ? await env.DB.prepare("SELECT id FROM users WHERE username=? AND account_status='active'").bind(targetUsername).first() : null;
  if (targetUsername && !target) throw new ExtendedError(404, 'reported user not found');
  const conversationId = text(b.conversation_id, 64) || null;
  const messageId = text(b.message_id, 64) || null;
  const groupId = text(b.group_id, 64) || null;
  const groupMessageId = text(b.group_message_id, 64) || null;
  const reason = text(b.reason, 60); const details = text(b.details, 2000);
  if (!reason) throw new ExtendedError(400, 'report reason required');
  if (messageId && groupMessageId) throw new ExtendedError(400, 'choose one message type');

  let evidence = null;
  if (messageId) {
    const message = await env.DB.prepare('SELECT m.id,m.conv_id,m.sender_id,m.body,m.media_id,u.username AS sender_username,c.user_a,c.user_b FROM messages m JOIN users u ON u.id=m.sender_id JOIN conversations c ON c.id=m.conv_id WHERE m.id=?').bind(messageId).first();
    if (!message || (message.user_a !== me.id && message.user_b !== me.id) || (conversationId && conversationId !== message.conv_id)) throw new ExtendedError(404, 'message not found in your conversation');
    if (target && target.id !== message.sender_id && target.id !== (message.sender_id === message.user_a ? message.user_b : message.user_a)) throw new ExtendedError(400, 'reported account is not part of this conversation');
    if (!target) {
      const reportedId = message.sender_id === me.id ? (message.user_a === me.id ? message.user_b : message.user_a) : message.sender_id;
      target = { id: reportedId };
    }
    evidence = { kind:'direct_message', body:message.body || '', sender_username:message.sender_username || '', media_id:message.media_id || null };
  } else if (conversationId) {
    const conv = await env.DB.prepare('SELECT id,user_a,user_b FROM conversations WHERE id=?').bind(conversationId).first();
    if (!conv || (conv.user_a !== me.id && conv.user_b !== me.id)) throw new ExtendedError(404, 'conversation not found');
    if (target && target.id !== conv.user_a && target.id !== conv.user_b) throw new ExtendedError(400, 'reported account is not part of this conversation');
    if (!target) target = { id: conv.user_a === me.id ? conv.user_b : conv.user_a };
  }

  if (groupMessageId) {
    const message = await env.DB.prepare('SELECT gm.id,gm.group_id,gm.sender_id,gm.body,gm.media_id,u.username AS sender_username FROM group_messages gm JOIN users u ON u.id=gm.sender_id JOIN group_members gmbr ON gmbr.group_id=gm.group_id WHERE gm.id=? AND gmbr.user_id=?').bind(groupMessageId,me.id).first();
    if (!message || (groupId && groupId !== message.group_id)) throw new ExtendedError(404, 'group message not found');
    if (target && target.id !== message.sender_id) throw new ExtendedError(400, 'reported account does not match message sender');
    if (!target) target = { id: message.sender_id };
    evidence = { kind:'group_message', body:message.body || '', sender_username:message.sender_username || '', media_id:message.media_id || null };
  } else if (groupId) {
    const member = await env.DB.prepare('SELECT 1 AS yes FROM group_members WHERE group_id=? AND user_id=?').bind(groupId,me.id).first();
    if (!member) throw new ExtendedError(404, 'group not found');
    if (target) {
      const targetMember = await env.DB.prepare('SELECT 1 AS yes FROM group_members WHERE group_id=? AND user_id=?').bind(groupId,target.id).first();
      if (!targetMember) throw new ExtendedError(400, 'reported account is not a member of this group');
    }
  }
  if (target?.id === me.id) throw new ExtendedError(400, 'you cannot report your own account');

  const now = Date.now();
  const limit = await env.DB.prepare('SELECT window_started_at,attempt_count FROM report_rate_limits WHERE user_id=?').bind(me.id).first();
  if (limit && now - limit.window_started_at < 60 * 60 * 1000 && limit.attempt_count >= 10) throw new ExtendedError(429, 'report limit reached; try again later');
  await env.DB.prepare(
    'INSERT INTO report_rate_limits(user_id,window_started_at,attempt_count,updated_at) VALUES(?,?,1,?) ' +
    'ON CONFLICT(user_id) DO UPDATE SET window_started_at=CASE WHEN report_rate_limits.window_started_at <= ? THEN excluded.window_started_at ELSE report_rate_limits.window_started_at END, ' +
    'attempt_count=CASE WHEN report_rate_limits.window_started_at <= ? THEN 1 ELSE report_rate_limits.attempt_count+1 END, updated_at=excluded.updated_at'
  ).bind(me.id,now,now,now-60*60*1000,now-60*60*1000).run();

  const reportId = id();
  await env.DB.prepare('INSERT INTO reports(id,reporter_id,target_user_id,conversation_id,message_id,reason,details,created_at,group_id,group_message_id,evidence_kind,evidence_body,evidence_sender_username,evidence_media_id,evidence_captured_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)')
    .bind(reportId, me.id, target?.id || null, conversationId, messageId, reason, details, now, groupId, groupMessageId,
      evidence?.kind || '', evidence?.body || '', evidence?.sender_username || '', evidence?.media_id || null, evidence ? now : null).run();
  const moderators = await env.DB.prepare("SELECT u.id FROM users u LEFT JOIN admin_profiles ap ON ap.user_id=u.id WHERE u.role='super_admin' OR (u.role='admin' AND ap.active=1 AND ap.capabilities_json LIKE '%review_reports%')").all();
  try { await pushUsers(env, (moderators.results || []).map(x => x.id), { type: 'new_report', report_id: reportId }); } catch (e) { console.error('push error', String(e)); }
  return out({ id: reportId, status: 'open' }, 201);
}

async function bootstrapSuper(request, env, me) {
  const configured = env.SUPER_ADMIN_BOOTSTRAP_SECRET;
  if (!configured) throw new ExtendedError(503, 'super admin bootstrap secret is not configured');
  const given = request.headers.get('x-nyx-bootstrap-secret') || '';
  if (given.length !== configured.length) throw new ExtendedError(403, 'invalid bootstrap secret');
  let diff = 0; for (let i=0;i<given.length;i++) diff |= given.charCodeAt(i) ^ configured.charCodeAt(i);
  if (diff !== 0) throw new ExtendedError(403, 'invalid bootstrap secret');
  if (me.role !== 'user') throw new ExtendedError(403, 'only a regular account can be bootstrapped');
  const count = await env.DB.prepare("SELECT COUNT(*) AS n FROM users WHERE role='super_admin'").first();
  const initialized = await env.DB.prepare("SELECT key FROM system_flags WHERE key='super_admin_initialized'").first();
  if ((count?.n || 0) > 0 || initialized) throw new ExtendedError(409, 'super admin already initialized');
  const now = Date.now();
  // Unique system flag is inserted in the same D1 batch as promotion, preventing two concurrent first admins.
  await env.DB.batch([
    env.DB.prepare("INSERT INTO system_flags(key,value,updated_at) VALUES('super_admin_initialized',?,?)").bind(me.id,now),
    env.DB.prepare("UPDATE users SET role='super_admin' WHERE id=? AND role='user'").bind(me.id),
    env.DB.prepare('INSERT INTO admin_audit(actor_id,action,entity_type,entity_id,details_json,created_at) VALUES(?,?,?,?,?,?)')
      .bind(me.id,'bootstrap_super_admin','user',me.id,'{}',now),
  ]);
  return out({ ok: true, role: 'super_admin' });
}

async function adminCreate(request, env, me) {
  await requireSuper(me);
  const b = await readBodyJson(request); const username = text(b.username,20); const password = String(b.password || '');
  const caps = Array.isArray(b.capabilities) ? [...new Set(b.capabilities.map(x=>text(x,60)).filter(x=>['review_reports','manage_users','manage_groups'].includes(x)))] : [];
  if (!/^[A-Za-z0-9_]{3,20}$/.test(username) || password.length < 12 || password.length > 128) throw new ExtendedError(400,'valid username and 12+ character password required');
  const exists = await env.DB.prepare('SELECT id FROM users WHERE username=?').bind(username).first();
  if (exists) throw new ExtendedError(409,'username already exists');
  const uid = id(); const saltArr = new Uint8Array(16); crypto.getRandomValues(saltArr); const salt = [...saltArr].map(v=>v.toString(16).padStart(2,'0')).join('');
  const key = await crypto.subtle.importKey('raw',new TextEncoder().encode(password),'PBKDF2',false,['deriveBits']);
  const hashBuf = await crypto.subtle.deriveBits({name:'PBKDF2',hash:'SHA-256',salt:saltArr,iterations:100000},key,256);
  const passHash = [...new Uint8Array(hashBuf)].map(v=>v.toString(16).padStart(2,'0')).join(''); const now=Date.now();
  await env.DB.batch([
    env.DB.prepare("INSERT INTO users(id,username,display_name,pass_salt,pass_hash,created_at,role) VALUES(?,?,?,?,?,?,'admin')").bind(uid,username,text(b.display_name,50)||username,salt,passHash,now),
    env.DB.prepare('INSERT INTO admin_profiles(user_id,created_by,capabilities_json,active,created_at) VALUES(?,?,?,1,?)').bind(uid,me.id,JSON.stringify(caps),now),
  ]);
  await audit(env,me,'create_admin','user',uid,{capabilities:caps},request);
  return out({id:uid,username,role:'admin',capabilities:caps},201);
}

async function adminUsers(url, env, me, request) {
  await requireAdmin(env,me,'manage_users');
  const query = text(url.searchParams.get('q'),50);
  const rows = query
    ? await env.DB.prepare('SELECT id,username,display_name,role,account_status,created_at FROM users WHERE username LIKE ? OR display_name LIKE ? ORDER BY created_at DESC LIMIT 100').bind('%'+query+'%','%'+query+'%').all()
    : await env.DB.prepare('SELECT id,username,display_name,role,account_status,created_at FROM users ORDER BY created_at DESC LIMIT 100').all();
  await audit(env,me,'list_users','users','search',{query},request);
  return out({users:rows.results||[]});
}

async function adminUserDetail(env, me, userId, request) {
  await requireSuper(me);
  const user = await env.DB.prepare('SELECT id,username,display_name,role,account_status,created_at FROM users WHERE id=?').bind(userId).first();
  if (!user) throw new ExtendedError(404,'user not found');
  const devices = await env.DB.prepare('SELECT id,platform,created_at,updated_at FROM device_tokens WHERE user_id=?').bind(userId).all();
  const sessions = await env.DB.prepare('SELECT session_id,device_name,platform,created_at,last_seen_at,expires_at,revoked_at FROM tokens WHERE user_id=? ORDER BY created_at DESC LIMIT 50').bind(userId).all();
  const groups = await env.DB.prepare('SELECT g.id,g.name,gm.role FROM group_members gm JOIN groups g ON g.id=gm.group_id WHERE gm.user_id=?').bind(userId).all();
  const [sent,received,reportsMade,reportsAgainst] = await Promise.all([
    env.DB.prepare('SELECT COUNT(*) AS n FROM messages WHERE sender_id=?').bind(userId).first(),
    env.DB.prepare('SELECT COUNT(*) AS n FROM messages m JOIN conversations c ON c.id=m.conv_id WHERE (c.user_a=? OR c.user_b=?) AND m.sender_id<>?').bind(userId,userId,userId).first(),
    env.DB.prepare('SELECT COUNT(*) AS n FROM reports WHERE reporter_id=?').bind(userId).first(),
    env.DB.prepare('SELECT COUNT(*) AS n FROM reports WHERE target_user_id=?').bind(userId).first(),
  ]);
  const activity={sent_messages:sent?.n||0,received_messages:received?.n||0,reports_made:reportsMade?.n||0,reports_against:reportsAgainst?.n||0};
  await audit(env,me,'view_sensitive_user_record','user',userId,{sections:['profile','device_metadata','session_metadata','groups','activity_counts']},request);
  return out({user,devices:devices.results||[],sessions:sessions.results||[],groups:groups.results||[],activity,sensitive_secrets_excluded:true});
}

async function updateOwnAccountProfile(request,env,me) {
  const b=await readBodyJson(request);
  const email=text(b.email,254).toLowerCase();
  const phone=text(b.phone_e164,16);
  const birthDate=text(b.birth_date,10);
  if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email) ||
      !/^\+[1-9][0-9]{7,14}$/.test(phone) ||
      !/^\d{4}-\d{2}-\d{2}$/.test(birthDate) ||
      Number.isNaN(Date.parse(birthDate)) || Date.parse(birthDate)>Date.now() ||
      Date.parse(birthDate)<Date.now()-120*366*86400000) {
    throw new ExtendedError(400,'valid email, international phone number and birth date are required');
  }
  const previous=await env.DB.prepare('SELECT email,phone_e164 FROM users WHERE id=?').bind(me.id).first();
  if (!previous) throw new ExtendedError(404,'account not found');
  const duplicate=await env.DB.prepare('SELECT id FROM users WHERE id<>? AND (email=? COLLATE NOCASE OR phone_e164=?) LIMIT 1').bind(me.id,email,phone).first();
  if (duplicate) throw new ExtendedError(409,'email or phone number is already linked to another account');
  const emailChanged=(previous.email||'').toLowerCase()!==email;
  const phoneChanged=(previous.phone_e164||'')!==phone;
  await env.DB.batch([
    env.DB.prepare(
      'UPDATE users SET email=?,phone_e164=?,birth_date=?,email_verified_at=CASE WHEN ?=1 THEN NULL ELSE email_verified_at END,phone_verified_at=CASE WHEN ?=1 THEN NULL ELSE phone_verified_at END WHERE id=?'
    ).bind(email,phone,birthDate,emailChanged?1:0,phoneChanged?1:0,me.id),
    ...(emailChanged?[env.DB.prepare('DELETE FROM email_verification_codes WHERE user_id=?').bind(me.id)]:[])
  ]);
  await audit(env,me,'update_account_contact_details','user',me.id,{email_changed:emailChanged,phone_changed:phoneChanged},request);
  return out({ok:true,email:email,phone_e164:phone,birth_date:birthDate,email_verified:!emailChanged && Boolean(previous.email_verified_at),phone_verified:!phoneChanged && Boolean(previous.phone_verified_at)});
}

async function createRecoveryCode(request, env, me) {
  const b=await readBodyJson(request);
  const user=await env.DB.prepare('SELECT pass_salt,pass_hash FROM users WHERE id=?').bind(me.id).first();
  const password=String(b.current_password||'');
  const key=await crypto.subtle.importKey('raw',new TextEncoder().encode(password),'PBKDF2',false,['deriveBits']);
  const salt=new Uint8Array(user.pass_salt.match(/../g).map(h=>parseInt(h,16)));
  const bits=await crypto.subtle.deriveBits({name:'PBKDF2',hash:'SHA-256',salt,iterations:100000},key,256);
  const hash=Array.from(new Uint8Array(bits)).map(v=>v.toString(16).padStart(2,'0')).join('');
  let diff=hash.length===user.pass_hash.length?0:1;
  if (!diff) for (let i=0;i<hash.length;i++) diff|=hash.charCodeAt(i)^user.pass_hash.charCodeAt(i);
  if (diff!==0) throw new ExtendedError(403,'current password is incorrect');
  const code=Array.from(crypto.getRandomValues(new Uint8Array(16))).map(v=>v.toString(16).padStart(2,'0')).join('');
  const codeHash=Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256',new TextEncoder().encode(code)))).map(v=>v.toString(16).padStart(2,'0')).join('');
  const now=Date.now();
  await env.DB.prepare('INSERT INTO recovery_credentials(user_id,code_hash,created_at,used_at) VALUES(?,?,?,NULL) ON CONFLICT(user_id) DO UPDATE SET code_hash=excluded.code_hash,created_at=excluded.created_at,used_at=NULL').bind(me.id,codeHash,now).run();
  await audit(env,me,'create_account_recovery_code','user',me.id,{},request);
  return out({recovery_code:code,created_at:now,display_once:true});
}
async function listOwnSessions(env,me) {
  const rows=await env.DB.prepare('SELECT session_id,device_name,platform,created_at,last_seen_at,expires_at,session_id=? AS current FROM tokens WHERE user_id=? AND revoked_at IS NULL AND expires_at>? ORDER BY current DESC,last_seen_at DESC LIMIT 50').bind(me.session_id,me.id,Date.now()).all();
  return out({sessions:rows.results||[]});
}
async function revokeOwnSession(env,me,sessionId) {
  if (sessionId===me.session_id) throw new ExtendedError(400,'use sign out for the current device');
  const r=await env.DB.prepare('UPDATE tokens SET revoked_at=? WHERE user_id=? AND session_id=? AND revoked_at IS NULL').bind(Date.now(),me.id,sessionId).run();
  if (!(r.meta?.changes||0)) throw new ExtendedError(404,'session not found');
  return out({ok:true});
}
async function revokeOtherSessions(env,me) {
  const r=await env.DB.prepare('UPDATE tokens SET revoked_at=? WHERE user_id=? AND session_id<>? AND revoked_at IS NULL').bind(Date.now(),me.id,me.session_id).run();
  return out({ok:true,revoked:r.meta?.changes||0});
}
async function superAdminOverview(env,me,request) {
  await requireSuper(me); const now=Date.now(); const day=now-86400000;
  const results=await Promise.all([
    env.DB.prepare('SELECT COUNT(*) AS n FROM users').first(),
    env.DB.prepare("SELECT COUNT(*) AS n FROM users WHERE account_status='active'").first(),
    env.DB.prepare("SELECT COUNT(*) AS n FROM users WHERE account_status='suspended'").first(),
    env.DB.prepare('SELECT COUNT(*) AS n FROM groups').first(),
    env.DB.prepare('SELECT COUNT(*) AS n FROM messages').first(),
    env.DB.prepare('SELECT COUNT(*) AS n FROM users WHERE created_at>=?').bind(day).first(),
    env.DB.prepare("SELECT COUNT(*) AS n FROM reports WHERE status='open'").first(),
    env.DB.prepare("SELECT COUNT(*) AS n FROM users WHERE role='admin'").first(),
    env.DB.prepare('SELECT COUNT(*) AS n FROM tokens WHERE revoked_at IS NULL AND expires_at>?').bind(now).first(),
    env.DB.prepare('SELECT COUNT(*) AS n FROM device_tokens').first(),
    env.DB.prepare('SELECT COALESCE(SUM(attempt_count),0) AS n FROM login_attempts WHERE updated_at>=?').bind(day).first()
  ]);
  await audit(env,me,'view_super_admin_overview','system','overview',{},request);
  return out({users:results[0]?.n||0,active_users:results[1]?.n||0,suspended_users:results[2]?.n||0,groups:results[3]?.n||0,messages:results[4]?.n||0,new_users_24h:results[5]?.n||0,open_reports:results[6]?.n||0,admins:results[7]?.n||0,active_sessions:results[8]?.n||0,registered_push_devices:results[9]?.n||0,login_attempts_24h:results[10]?.n||0,generated_at:now});
}
async function superAdminSessions(url,env,me,request) {
  await requireSuper(me); const q=text(url.searchParams.get('q'),60); const now=Date.now();
  const rows=q?await env.DB.prepare('SELECT t.session_id,t.user_id,u.username,t.device_name,t.platform,t.created_at,t.last_seen_at,t.expires_at FROM tokens t JOIN users u ON u.id=t.user_id WHERE t.revoked_at IS NULL AND t.expires_at>? AND (u.username LIKE ? OR t.device_name LIKE ?) ORDER BY t.last_seen_at DESC LIMIT 200').bind(now,'%'+q+'%','%'+q+'%').all():await env.DB.prepare('SELECT t.session_id,t.user_id,u.username,t.device_name,t.platform,t.created_at,t.last_seen_at,t.expires_at FROM tokens t JOIN users u ON u.id=t.user_id WHERE t.revoked_at IS NULL AND t.expires_at>? ORDER BY t.last_seen_at DESC LIMIT 200').bind(now).all();
  await audit(env,me,'list_all_active_sessions','sessions','all',{count:(rows.results||[]).length},request);
  return out({sessions:rows.results||[]});
}
async function superAdminRevokeSession(env,me,sessionId,request) {
  await requireSuper(me); const row=await env.DB.prepare('SELECT user_id FROM tokens WHERE session_id=? AND revoked_at IS NULL').bind(sessionId).first();
  if (!row) throw new ExtendedError(404,'session not found');
  await env.DB.prepare('UPDATE tokens SET revoked_at=? WHERE session_id=? AND revoked_at IS NULL').bind(Date.now(),sessionId).run();
  await audit(env,me,'revoke_user_session','session',sessionId,{user_id:row.user_id},request); return out({ok:true});
}
async function superAdminInvalidateRecovery(env,me,userId,request) {
  await requireSuper(me);
  const result=await env.DB.prepare('DELETE FROM recovery_credentials WHERE user_id=?').bind(userId).run();
  await audit(env,me,'invalidate_recovery_code','user',userId,{had_code:(result.meta?.changes||0)>0},request);
  return out({ok:true,invalidated:(result.meta?.changes||0)>0});
}

async function superAdminUserSessions(env,me,userId,request) {
  await requireSuper(me); const r=await env.DB.prepare('UPDATE tokens SET revoked_at=? WHERE user_id=? AND revoked_at IS NULL').bind(Date.now(),userId).run();
  await audit(env,me,'revoke_all_user_sessions','user',userId,{revoked:r.meta?.changes||0},request); return out({ok:true,revoked:r.meta?.changes||0});
}

async function adminListAdmins(env, me, request) {
  await requireSuper(me);
  const rows=await env.DB.prepare("SELECT u.id,u.username,u.display_name,ap.capabilities_json,ap.active,ap.created_at FROM users u JOIN admin_profiles ap ON ap.user_id=u.id WHERE u.role='admin' ORDER BY ap.created_at DESC").all();
  await audit(env,me,'list_admin_accounts','admins','all',{count:(rows.results||[]).length},request);
  return out({admins:(rows.results||[]).map(x=>({...x,capabilities:safeJson(x.capabilities_json,[])}))});
}
async function adminGroups(url, env, me, request) {
  await requireAdmin(env,me,'manage_groups');
  const q=text(url.searchParams.get('q'),80);
  const rows=q
    ? await env.DB.prepare('SELECT g.id,g.name,g.owner_id,u.username AS owner_username,g.created_at,(SELECT COUNT(*) FROM group_members gm WHERE gm.group_id=g.id) AS member_count FROM groups g JOIN users u ON u.id=g.owner_id WHERE g.name LIKE ? ORDER BY g.updated_at DESC LIMIT 200').bind('%'+q+'%').all()
    : await env.DB.prepare('SELECT g.id,g.name,g.owner_id,u.username AS owner_username,g.created_at,(SELECT COUNT(*) FROM group_members gm WHERE gm.group_id=g.id) AS member_count FROM groups g JOIN users u ON u.id=g.owner_id ORDER BY g.updated_at DESC LIMIT 200').all();
  await audit(env,me,'list_all_groups','groups','all',{count:(rows.results||[]).length},request);
  return out({groups:rows.results||[]});
}

async function adminGroupMembers(env, me, groupId, request) {
  await requireSuper(me);
  const group=await env.DB.prepare('SELECT id,name,owner_id FROM groups WHERE id=?').bind(groupId).first();
  if (!group) throw new ExtendedError(404,'group not found');
  const rows=await env.DB.prepare("SELECT u.id,u.username,u.display_name,gm.role,gm.joined_at FROM group_members gm JOIN users u ON u.id=gm.user_id WHERE gm.group_id=? ORDER BY CASE gm.role WHEN 'owner' THEN 0 WHEN 'admin' THEN 1 ELSE 2 END,gm.joined_at").bind(groupId).all();
  await audit(env,me,'view_private_group_members','group',groupId,{member_count:(rows.results||[]).length},request);
  return out({group,members:rows.results||[]});
}
async function adminGroupMessages(env, me, groupId, request) {
  await requireSuper(me);
  const group=await env.DB.prepare('SELECT id,name,owner_id,created_at FROM groups WHERE id=?').bind(groupId).first();
  if (!group) throw new ExtendedError(404,'group not found');
  const rows=await env.DB.prepare('SELECT m.id,m.sender_id,u.username,m.body,m.media_id,m.created_at,m.deleted FROM group_messages m JOIN users u ON u.id=m.sender_id WHERE m.group_id=? ORDER BY m.created_at ASC LIMIT 500').bind(groupId).all();
  await audit(env,me,'view_private_group_messages','group',groupId,{message_count:(rows.results||[]).length},request);
  return out({group,messages:rows.results||[]});
}
async function adminUserConversations(env, me, userId, request) {
  await requireSuper(me);
  const user=await env.DB.prepare('SELECT id FROM users WHERE id=?').bind(userId).first();
  if (!user) throw new ExtendedError(404,'user not found');
  const rows=await env.DB.prepare('SELECT c.id,c.status,c.created_at,CASE WHEN c.user_a=? THEN ub.username ELSE ua.username END AS peer_username,CASE WHEN c.user_a=? THEN ub.display_name ELSE ua.display_name END AS peer_name,(SELECT body FROM messages m WHERE m.conv_id=c.id ORDER BY m.created_at DESC LIMIT 1) AS last_message FROM conversations c JOIN users ua ON ua.id=c.user_a JOIN users ub ON ub.id=c.user_b WHERE c.user_a=? OR c.user_b=? ORDER BY c.created_at DESC').bind(userId,userId,userId,userId).all();
  await audit(env,me,'view_user_conversation_index','user',userId,{count:(rows.results||[]).length},request);
  return out({conversations:rows.results||[]});
}

async function adminConversationMessages(env, me, convId, request) {
  await requireSuper(me);
  const conv = await env.DB.prepare('SELECT id,user_a,user_b,status,created_at FROM conversations WHERE id=?').bind(convId).first();
  if (!conv) throw new ExtendedError(404,'conversation not found');
  const rows = await env.DB.prepare('SELECT id,sender_id,body,media_id,created_at,edited_at,deleted FROM messages WHERE conv_id=? ORDER BY created_at ASC LIMIT 500').bind(convId).all();
  await audit(env,me,'view_private_conversation','conversation',convId,{message_count:(rows.results||[]).length},request);
  return out({conversation:conv,messages:rows.results||[]});
}

async function changeUserStatus(request, env, me, userId) {
  await requireAdmin(env,me,'manage_users');
  if (userId===me.id) throw new ExtendedError(400,'cannot suspend your own account');
  const target=await env.DB.prepare('SELECT role FROM users WHERE id=?').bind(userId).first();
  if (!target) throw new ExtendedError(404,'user not found');
  if (target.role==='super_admin') throw new ExtendedError(403,'super admin account cannot be suspended here');
  if (target.role==='admin' && me.role!=='super_admin') throw new ExtendedError(403,'only Super Admin can change an admin account');
  const b=await readBodyJson(request); const status=text(b.status,20);
  if (!['active','suspended'].includes(status)) throw new ExtendedError(400,'invalid account status');
  await env.DB.prepare('UPDATE users SET account_status=? WHERE id=?').bind(status,userId).run();
  if (status==='suspended') {
    const now=Date.now();
    await env.DB.batch([env.DB.prepare('UPDATE tokens SET revoked_at=? WHERE user_id=? AND revoked_at IS NULL').bind(now,userId),env.DB.prepare('DELETE FROM device_tokens WHERE user_id=?').bind(userId)]);
  }
  await audit(env,me,'change_user_status','user',userId,{status},request);
  return out({ok:true,status});
}
async function adminDeleteGroup(env, me, groupId, request) {
  await requireAdmin(env,me,'manage_groups');
  const group=await env.DB.prepare('SELECT id,name FROM groups WHERE id=?').bind(groupId).first();
  if (!group) throw new ExtendedError(404,'group not found');
  const members=await env.DB.prepare('SELECT user_id FROM group_members WHERE group_id=?').bind(groupId).all();
  const memberIds=(members.results||[]).map(m=>m.user_id);
  if(memberIds.length) await env.DB.batch(memberIds.map(uid=>env.DB.prepare("INSERT INTO events(user_id,type,payload,created_at) VALUES(?,'group',?,?)").bind(uid,JSON.stringify({id:groupId,action:'deleted',name:group.name}),Date.now())));
  await deleteGroupData(env,groupId);
  try { await pushUsers(env,memberIds,{type:'group_deleted'}); } catch(e) { console.error('push error',String(e)); }
  await audit(env,me,'delete_group','group',groupId,{name:group.name},request);
  return out({ok:true});
}

async function reportList(url, env, me, request) {
  await requireAdmin(env,me,'review_reports');
  const status = text(url.searchParams.get('status'),20) || 'open';
  const rows = await env.DB.prepare('SELECT r.id,r.reason,r.details,r.status,r.created_at,r.target_user_id,r.conversation_id,r.message_id,r.group_id,r.group_message_id,ru.username AS reporter,tu.username AS target_username FROM reports r JOIN users ru ON ru.id=r.reporter_id LEFT JOIN users tu ON tu.id=r.target_user_id WHERE r.status=? ORDER BY r.created_at DESC LIMIT 200').bind(status).all();
  await audit(env,me,'list_reports','reports',status,{count:(rows.results||[]).length},request);
  return out({reports:rows.results||[]});
}
async function reportContext(env, me, reportId, request) {
  await requireAdmin(env,me,'review_reports');
  const report=await env.DB.prepare('SELECT id,message_id,group_message_id,conversation_id,group_id,target_user_id,evidence_kind,evidence_body,evidence_sender_username,evidence_media_id,evidence_captured_at FROM reports WHERE id=?').bind(reportId).first();
  if (!report) throw new ExtendedError(404,'report not found');
  let context = report.evidence_kind ? {
    kind: report.evidence_kind, body: report.evidence_body, sender_username: report.evidence_sender_username,
    media_id: report.evidence_media_id, captured_at: report.evidence_captured_at, snapshot: true,
  } : null;
  if (!context && report.message_id) {
    context=await env.DB.prepare('SELECT m.id,m.sender_id,u.username AS sender_username,m.body,m.media_id,m.created_at,c.id AS conversation_id FROM messages m JOIN users u ON u.id=m.sender_id JOIN conversations c ON c.id=m.conv_id WHERE m.id=?').bind(report.message_id).first();
    if (context) context.kind='direct_message';
  } else if (!context && report.group_message_id) {
    context=await env.DB.prepare('SELECT m.id,m.sender_id,u.username AS sender_username,m.body,m.media_id,m.created_at,g.id AS group_id,g.name AS group_name FROM group_messages m JOIN users u ON u.id=m.sender_id JOIN groups g ON g.id=m.group_id WHERE m.id=?').bind(report.group_message_id).first();
    if (context) context.kind='group_message';
  }
  await audit(env,me,'view_reported_content','report',reportId,{has_message:!!context,scope:context?.kind||'account_only'},request);
  return out({report_id:reportId,context,full_conversation_not_included:true});
}

async function reportResolve(request, env, me, reportId) {
  await requireAdmin(env,me,'review_reports');
  const b=await readBodyJson(request); const status=text(b.status,20); const resolution=text(b.resolution,1000);
  if (!['reviewing','resolved','dismissed'].includes(status)) throw new ExtendedError(400,'invalid report status');
  const now=Date.now();
  const result=await env.DB.prepare('UPDATE reports SET status=?,reviewed_by=?,reviewed_at=?,resolution=? WHERE id=?').bind(status,me.id,now,resolution,reportId).run();
  if (!result.meta?.changes) throw new ExtendedError(404,'report not found');
  await audit(env,me,'resolve_report','report',reportId,{status},request);
  return out({ok:true,status});
}

async function adminUpdate(request, env, me, adminId) {
  await requireSuper(me);
  const target=await env.DB.prepare("SELECT id,role FROM users WHERE id=?").bind(adminId).first();
  if (!target || target.role!=='admin') throw new ExtendedError(404,'admin not found');
  const b=await readBodyJson(request);
  const caps=Array.isArray(b.capabilities)?[...new Set(b.capabilities.map(x=>text(x,60)).filter(x=>['review_reports','manage_users','manage_groups'].includes(x)))]:[];
  const active=b.active===undefined?true:!!b.active;
  await env.DB.prepare('UPDATE admin_profiles SET capabilities_json=?,active=? WHERE user_id=?').bind(JSON.stringify(caps),active?1:0,adminId).run();
  if (!active) await env.DB.prepare('UPDATE tokens SET revoked_at=? WHERE user_id=? AND revoked_at IS NULL').bind(Date.now(),adminId).run();
  await audit(env,me,'update_admin','user',adminId,{capabilities:caps,active},request);
  return out({ok:true,capabilities:caps,active});
}
async function adminDelete(env, me, adminId, request) {
  await requireSuper(me);
  const target=await env.DB.prepare("SELECT id,role FROM users WHERE id=?").bind(adminId).first();
  if (!target || target.role!=='admin') throw new ExtendedError(404,'admin not found');
  await env.DB.batch([
    env.DB.prepare("UPDATE users SET role='user' WHERE id=?").bind(adminId),
    env.DB.prepare('DELETE FROM admin_profiles WHERE user_id=?').bind(adminId),
    env.DB.prepare('UPDATE tokens SET revoked_at=? WHERE user_id=? AND revoked_at IS NULL').bind(Date.now(),adminId),
  ]);
  await audit(env,me,'remove_admin_role','user',adminId,{},request);
  return out({ok:true,role:'user'});
}
async function verifyParentLink(request, env, me, linkId) {
  await requireSuper(me);
  if (env.PARENTAL_FEATURE_ENABLED !== 'true') throw new ExtendedError(503,'parental supervision is disabled pending legal approval');
  const link=await env.DB.prepare('SELECT id,guardian_id,child_id,status FROM parent_links WHERE id=?').bind(linkId).first();
  if (!link || link.status!=='active') throw new ExtendedError(404,'active parent link not found');
  const b=await readBodyJson(request);
  if (b.verified !== true) throw new ExtendedError(400,'verification must be explicitly confirmed');
  await env.DB.prepare('UPDATE parent_links SET guardian_verified_at=? WHERE id=?').bind(Date.now(),linkId).run();
  await audit(env,me,'verify_guardian_identity','parent_link',linkId,{guardian_id:link.guardian_id,child_id:link.child_id},request);
  return out({ok:true,guardian_verified:true});
}

async function allParentLinks(env, me, request) {
  await requireSuper(me);
  const rows=await env.DB.prepare('SELECT p.id,p.status,p.created_at,p.accepted_at,p.guardian_verified_at,g.id AS guardian_id,g.username AS guardian_username,c.id AS child_id,c.username AS child_username FROM parent_links p JOIN users g ON g.id=p.guardian_id JOIN users c ON c.id=p.child_id ORDER BY p.created_at DESC LIMIT 500').all();
  await audit(env,me,'view_all_parent_links','parent_links','all',{count:(rows.results||[]).length},request);
  return out({links:rows.results||[]});
}

async function parentRequest(request, env, me) {
  if (env.PARENTAL_FEATURE_ENABLED !== 'true') throw new ExtendedError(503,'parental supervision is disabled pending legal approval');
  const b=await readBodyJson(request); const username=text(b.child_username,20);
  const child=await env.DB.prepare('SELECT id,username FROM users WHERE username=?').bind(username).first();
  if (!child) throw new ExtendedError(404,'account not found');
  if (child.id===me.id) throw new ExtendedError(400,'invalid guardian link');
  const linkId=id(); const now=Date.now();
  await env.DB.prepare("INSERT INTO parent_links(id,guardian_id,child_id,status,created_at) VALUES(?,?,?,'pending',?) ON CONFLICT(guardian_id,child_id) DO UPDATE SET id=excluded.id,status='pending',created_at=excluded.created_at,accepted_at=NULL").bind(linkId,me.id,child.id,now).run();
  await env.DB.prepare("INSERT INTO events(user_id,type,payload,created_at) VALUES(?,'parent_link_request',?,?)").bind(child.id,JSON.stringify({id:linkId,guardian_username:me.username}),now).run();
  try { await pushUsers(env,[child.id],{type:'parent_link_request',link_id:linkId}); } catch (e) { console.error('push error', String(e)); }
  return out({id:linkId,status:'pending'},201);
}
async function parentRespond(request, env, me, linkId) {
  if (env.PARENTAL_FEATURE_ENABLED !== 'true') throw new ExtendedError(503,'parental supervision is disabled pending legal approval');
  const b=await readBodyJson(request); const action=text(b.action,10);
  if (!['accept','reject'].includes(action)) throw new ExtendedError(400,'invalid action');
  const link=await env.DB.prepare('SELECT * FROM parent_links WHERE id=? AND child_id=?').bind(linkId,me.id).first();
  if (!link || link.status!=='pending') throw new ExtendedError(404,'pending link not found');
  await env.DB.prepare('UPDATE parent_links SET status=?,accepted_at=? WHERE id=?').bind(action==='accept'?'active':'rejected',action==='accept'?Date.now():null,linkId).run();
  try { await pushUsers(env,[link.guardian_id],{type:'parent_link_response',link_id:linkId,status:action==='accept'?'active':'rejected'}); } catch (e) { console.error('push error',String(e)); }
  return out({ok:true,status:action==='accept'?'active':'rejected'});
}
async function parentLinks(env, me) {
  const rows=await env.DB.prepare('SELECT p.id,p.guardian_id,p.child_id,p.status,p.created_at,p.accepted_at,p.guardian_verified_at,g.username AS guardian_username,g.display_name AS guardian_name,c.username AS child_username,c.display_name AS child_name FROM parent_links p JOIN users g ON g.id=p.guardian_id JOIN users c ON c.id=p.child_id WHERE p.guardian_id=? OR p.child_id=? ORDER BY p.created_at DESC').bind(me.id,me.id).all();
  return out({links:rows.results||[]});
}
async function parentChildChats(env, me, childId, request) {
  if (env.PARENTAL_FEATURE_ENABLED !== 'true') throw new ExtendedError(503,'parental supervision is disabled pending legal approval');
  const link=await env.DB.prepare("SELECT id FROM parent_links WHERE guardian_id=? AND child_id=? AND status='active' AND guardian_verified_at IS NOT NULL").bind(me.id,childId).first();
  if (!link && me.role === 'super_admin') await requireSuper(me);
  if (!link && me.role!=='super_admin') throw new ExtendedError(403,'active guardian link required');
  const rows=await env.DB.prepare('SELECT c.id,c.status,c.created_at,CASE WHEN c.user_a=? THEN ub.username ELSE ua.username END AS peer_username,CASE WHEN c.user_a=? THEN ub.display_name ELSE ua.display_name END AS peer_name,(SELECT body FROM messages m WHERE m.conv_id=c.id ORDER BY m.created_at DESC LIMIT 1) AS last_message,(SELECT created_at FROM messages m WHERE m.conv_id=c.id ORDER BY m.created_at DESC LIMIT 1) AS last_message_at FROM conversations c JOIN users ua ON ua.id=c.user_a JOIN users ub ON ub.id=c.user_b WHERE c.user_a=? OR c.user_b=? ORDER BY last_message_at DESC').bind(childId,childId,childId,childId).all();
  await audit(env,me,'parental_view_chat_list','child_account',childId,{count:(rows.results||[]).length},request);
  return out({conversations:rows.results||[]});
}
async function parentChildMessages(env, me, childId, convId, request) {
  if (env.PARENTAL_FEATURE_ENABLED !== 'true') throw new ExtendedError(503,'parental supervision is disabled pending legal approval');
  const link=await env.DB.prepare("SELECT id FROM parent_links WHERE guardian_id=? AND child_id=? AND status='active' AND guardian_verified_at IS NOT NULL").bind(me.id,childId).first();
  if (!link && me.role === 'super_admin') await requireSuper(me);
  if (!link && me.role!=='super_admin') throw new ExtendedError(403,'active guardian link required');
  const conv=await env.DB.prepare('SELECT id FROM conversations WHERE id=? AND (user_a=? OR user_b=?)').bind(convId,childId,childId).first();
  if (!conv) throw new ExtendedError(404,'conversation not found');
  const rows=await env.DB.prepare('SELECT id,sender_id,body,media_id,created_at,edited_at,deleted FROM messages WHERE conv_id=? ORDER BY created_at ASC LIMIT 500').bind(convId).all();
  await audit(env,me,'parental_view_messages','conversation',convId,{child_id:childId,message_count:(rows.results||[]).length},request);
  return out({messages:rows.results||[]});
}

async function parentChildGroups(env, me, childId, request) {
  if (env.PARENTAL_FEATURE_ENABLED !== 'true') throw new ExtendedError(503,'parental supervision is disabled pending legal approval');
  const link=await env.DB.prepare("SELECT id FROM parent_links WHERE guardian_id=? AND child_id=? AND status='active' AND guardian_verified_at IS NOT NULL").bind(me.id,childId).first();
  if (!link && me.role === 'super_admin') await requireSuper(me);
  if (!link && me.role !== 'super_admin') throw new ExtendedError(403,'active verified guardian link required');
  const rows=await env.DB.prepare('SELECT g.id,g.name,g.description,gm.role,(SELECT COUNT(*) FROM group_members x WHERE x.group_id=g.id) AS member_count FROM group_members gm JOIN groups g ON g.id=gm.group_id WHERE gm.user_id=? ORDER BY g.updated_at DESC').bind(childId).all();
  await audit(env,me,'parental_view_group_list','child_account',childId,{count:(rows.results||[]).length},request);
  return out({groups:rows.results||[]});
}
async function parentChildGroupMessages(env, me, childId, groupId, request) {
  if (env.PARENTAL_FEATURE_ENABLED !== 'true') throw new ExtendedError(503,'parental supervision is disabled pending legal approval');
  const link=await env.DB.prepare("SELECT id FROM parent_links WHERE guardian_id=? AND child_id=? AND status='active' AND guardian_verified_at IS NOT NULL").bind(me.id,childId).first();
  if (!link && me.role === 'super_admin') await requireSuper(me);
  if (!link && me.role !== 'super_admin') throw new ExtendedError(403,'active verified guardian link required');
  const membership=await env.DB.prepare('SELECT 1 AS yes FROM group_members WHERE group_id=? AND user_id=?').bind(groupId,childId).first();
  if (!membership) throw new ExtendedError(404,'group not found for child');
  const rows=await env.DB.prepare('SELECT m.id,m.sender_id,u.username,m.body,m.media_id,m.created_at,m.deleted FROM group_messages m JOIN users u ON u.id=m.sender_id WHERE m.group_id=? ORDER BY m.created_at ASC LIMIT 500').bind(groupId).all();
  await audit(env,me,'parental_view_group_messages','group',groupId,{child_id:childId,message_count:(rows.results||[]).length},request);
  return out({messages:rows.results||[]});
}

async function listStories(env, me) {
  const now = Date.now();
  await env.DB.prepare('DELETE FROM stories WHERE expires_at<=?').bind(now).run();
  const rows = await env.DB.prepare(
    "SELECT s.id,s.user_id,u.username,u.display_name,s.body,s.created_at,s.expires_at," +
    "CASE WHEN s.user_id=? THEN 1 ELSE 0 END AS is_mine " +
    "FROM stories s JOIN users u ON u.id=s.user_id " +
    "WHERE s.expires_at>? AND (" +
    "s.user_id=? OR EXISTS (" +
    "SELECT 1 FROM conversations c WHERE c.status='active' AND " +
    "((c.user_a=? AND c.user_b=s.user_id) OR (c.user_b=? AND c.user_a=s.user_id))" +
    ")) ORDER BY is_mine DESC,s.created_at DESC LIMIT 200"
  ).bind(me.id,now,me.id,me.id,me.id).all();
  return out({ stories: rows.results || [] });
}

async function createStory(request, env, me) {
  const body = await readBodyJson(request);
  const value = text(body.body, 1000);
  if (!value.trim()) throw new ExtendedError(400, 'story text required');
  const now = Date.now();
  const existing = await env.DB.prepare('SELECT COUNT(*) AS n FROM stories WHERE user_id=? AND expires_at>?')
    .bind(me.id,now).first();
  if ((existing?.n || 0) >= 10) throw new ExtendedError(429, 'you can have up to 10 active stories');
  const storyId = id();
  const expires = now + 24 * 60 * 60 * 1000;
  await env.DB.prepare('INSERT INTO stories(id,user_id,body,created_at,expires_at) VALUES(?,?,?,?,?)')
    .bind(storyId,me.id,value.trim(),now,expires).run();
  return out({id:storyId,body:value.trim(),created_at:now,expires_at:expires,is_mine:1},201);
}

async function deleteStory(env, me, storyId) {
  const result = await env.DB.prepare('DELETE FROM stories WHERE id=? AND user_id=?').bind(storyId,me.id).run();
  if (!result.meta?.changes) throw new ExtendedError(404, 'story not found');
  return out({ok:true});
}

async function nearbyPresence(request,env,me) {
  const b=await readBodyJson(request); const presenceId=text(b.presence_id,64); const radioId=text(b.radio_id,32);
  if (!/^[0-9a-f]{32}$/i.test(presenceId) || !/^[0-9a-f]{16}$/i.test(radioId)) throw new ExtendedError(400,'invalid presence id');
  const now=Date.now();
  await env.DB.prepare('DELETE FROM nearby_presence WHERE expires_at<=?').bind(now).run();
  await env.DB.prepare('INSERT INTO nearby_presence(presence_id,radio_id,user_id,created_at,expires_at) VALUES(?,?,?,?,?) ON CONFLICT(presence_id) DO UPDATE SET radio_id=excluded.radio_id,expires_at=excluded.expires_at').bind(presenceId,radioId,me.id,now,now+120000).run();
  return out({ok:true,expires_at:now+120000});
}
async function nearbyResolve(url,env,me) {
  const radioId=text(url.searchParams.get('radio_id'),32);
  if (!/^[0-9a-f]{16}$/i.test(radioId)) throw new ExtendedError(400,'invalid radio id');
  const row=await env.DB.prepare("SELECT p.presence_id,u.id AS user_id,u.username,u.display_name FROM nearby_presence p JOIN users u ON u.id=p.user_id WHERE p.radio_id=? AND p.expires_at>? AND u.id<>? AND u.account_status='active'").bind(radioId,Date.now(),me.id).first();
  if (!row) throw new ExtendedError(404,'nearby user is no longer visible');
  return out({user:{id:row.user_id,username:row.username,display_name:row.display_name}});
}
async function nearbyStop(env,me,presenceId) {
  await env.DB.prepare('DELETE FROM nearby_presence WHERE presence_id=? AND user_id=?').bind(presenceId,me.id).run();
  return out({ok:true});
}
async function validateLocationScope(env,me,scopeType,scopeId) {
  if (scopeType==='direct') {
    const row=await env.DB.prepare("SELECT id FROM conversations WHERE id=? AND status='active' AND (user_a=? OR user_b=?)").bind(scopeId,me.id,me.id).first();
    if (!row) throw new ExtendedError(403,'not a conversation member');
  } else if (scopeType==='group') {
    await groupMember(env,scopeId,me.id);
  } else throw new ExtendedError(400,'invalid location scope');
}
async function createLocationShare(request,env,me) {
  const b=await readBodyJson(request); const scopeType=text(b.scope_type,10); const scopeId=text(b.scope_id,36);
  const lat=Number(b.latitude); const lon=Number(b.longitude); const accuracy=Math.max(0,Math.min(10000,Number(b.accuracy_m)||0));
  const duration=Math.max(1,Math.min(60,Number(b.duration_minutes)||15));
  if (!scopeId || !Number.isFinite(lat) || lat < -90 || lat > 90 || !Number.isFinite(lon) || lon < -180 || lon > 180) throw new ExtendedError(400,'invalid coordinates');
  await validateLocationScope(env,me,scopeType,scopeId);
  const now=Date.now(); const shareId=id(); const expires=now+duration*60000;
  await env.DB.prepare('UPDATE location_shares SET stopped_at=? WHERE owner_id=? AND scope_type=? AND scope_id=? AND stopped_at IS NULL').bind(now,me.id,scopeType,scopeId).run();
  await env.DB.prepare('INSERT INTO location_shares(id,owner_id,scope_type,scope_id,latitude,longitude,accuracy_m,created_at,updated_at,expires_at,stopped_at) VALUES(?,?,?,?,?,?,?,?,?,?,NULL)').bind(shareId,me.id,scopeType,scopeId,lat,lon,accuracy,now,now,expires).run();
  return out({id:shareId,expires_at:expires});
}
async function updateLocationShare(request,env,me,shareId) {
  const b=await readBodyJson(request); const lat=Number(b.latitude); const lon=Number(b.longitude); const accuracy=Math.max(0,Math.min(10000,Number(b.accuracy_m)||0));
  if (!Number.isFinite(lat)||lat < -90||lat>90||!Number.isFinite(lon)||lon < -180||lon>180) throw new ExtendedError(400,'invalid coordinates');
  const now=Date.now(); const row=await env.DB.prepare('SELECT expires_at FROM location_shares WHERE id=? AND owner_id=? AND stopped_at IS NULL').bind(shareId,me.id).first();
  if (!row || row.expires_at<=now) throw new ExtendedError(404,'location share expired');
  await env.DB.prepare('UPDATE location_shares SET latitude=?,longitude=?,accuracy_m=?,updated_at=? WHERE id=? AND owner_id=? AND stopped_at IS NULL').bind(lat,lon,accuracy,now,shareId,me.id).run();
  return out({ok:true,updated_at:now});
}
async function stopLocationShare(env,me,shareId) {
  const r=await env.DB.prepare('UPDATE location_shares SET stopped_at=? WHERE id=? AND owner_id=? AND stopped_at IS NULL').bind(Date.now(),shareId,me.id).run();
  if (!(r.meta?.changes||0)) throw new ExtendedError(404,'location share not found');
  return out({ok:true});
}
async function listLocationShares(url,env,me) {
  const scopeType=text(url.searchParams.get('scope_type'),10); const scopeId=text(url.searchParams.get('scope_id'),36);
  await validateLocationScope(env,me,scopeType,scopeId); const now=Date.now();
  await env.DB.prepare('DELETE FROM location_shares WHERE expires_at<? OR stopped_at IS NOT NULL').bind(now-86400000).run();
  const rows=await env.DB.prepare("SELECT l.id,l.owner_id,u.username,u.display_name,l.latitude,l.longitude,l.accuracy_m,l.created_at,l.updated_at,l.expires_at FROM location_shares l JOIN users u ON u.id=l.owner_id WHERE l.scope_type=? AND l.scope_id=? AND l.stopped_at IS NULL AND l.expires_at>? ORDER BY l.created_at DESC LIMIT 20").bind(scopeType,scopeId,now).all();
  return out({shares:rows.results||[]});
}

async function deviceRegister(request, env, me) {
  const b=await readBodyJson(request); const token=text(b.token,4096); const platform=text(b.platform,20)||'android';
  if (token.length<20) throw new ExtendedError(400,'invalid device token');
  const now=Date.now();
  await env.DB.prepare('INSERT INTO device_tokens(id,user_id,platform,token,created_at,updated_at) VALUES(?,?,?,?,?,?) ON CONFLICT(token) DO UPDATE SET user_id=excluded.user_id,platform=excluded.platform,updated_at=excluded.updated_at').bind(id(),me.id,platform,token,now,now).run();
  return out({ok:true});
}


const PARENT_LIVE_REQUEST_TTL_MS = 2 * 60 * 1000;
const PARENT_LIVE_ACCEPT_TTL_MS = 5 * 60 * 1000;
const PARENT_LIVE_HEARTBEAT_GRACE_MS = 90 * 1000;

function requireParentLiveEnabled(env) {
  if (env.PARENTAL_FEATURE_ENABLED !== 'true' || env.PARENTAL_LIVE_MEDIA_ENABLED !== 'true') {
    throw new ExtendedError(503, 'parental live audio/video is disabled pending legal approval and explicit deployment enablement');
  }
}

async function expireParentLiveSessions(env, now = Date.now()) {
  // Requests and accepted-but-not-started sessions have short deadlines.
  await env.DB.prepare(
    "UPDATE parental_live_sessions SET status='expired',ended_at=?,end_reason='request_timeout' " +
    "WHERE status IN ('requested','accepted') AND expires_at<=?"
  ).bind(now, now).run();
  // Active sessions have no fixed maximum duration. A session ends only when either
  // participant stops heartbeating (app closed, disconnected, or explicit stop).
  const staleBefore = now - PARENT_LIVE_HEARTBEAT_GRACE_MS;
  await env.DB.prepare(
    "UPDATE parental_live_sessions SET status='expired',ended_at=?,end_reason='participant_disconnected' " +
    "WHERE status='live' AND (guardian_last_seen_at IS NULL OR guardian_last_seen_at<? " +
    "OR child_last_seen_at IS NULL OR child_last_seen_at<?)"
  ).bind(now, staleBefore, staleBefore).run();
  await env.DB.prepare("DELETE FROM parental_live_signals WHERE session_id IN (SELECT id FROM parental_live_sessions WHERE status IN ('ended','expired','rejected','cancelled'))").run();
}

async function touchParentLiveParticipant(env, session, userId, now = Date.now()) {
  // Column names are selected only from these two fixed constants, never from user input.
  const column = userId === session.guardian_id ? 'guardian_last_seen_at' : 'child_last_seen_at';
  await env.DB.prepare(`UPDATE parental_live_sessions SET ${column}=? WHERE id=? AND status='live'`)
    .bind(now, session.id).run();
}

const TURN_USAGE_REFRESH_MS = 2 * 60 * 1000;
const TURN_DEFAULT_STOP_BYTES = 850_000_000_000; // 850 GB hard ceiling; leave 150 GB buffer below the shared 1,000 GB Realtime free tier.

function turnMonthKey(now = new Date()) {
  return now.toISOString().slice(0, 7).replace('-', '');
}

async function parentTurnUsage(env, me, request = null) {
  const accountId = String(env.NYX_CLOUDFLARE_ACCOUNT_ID || '');
  const keyId = String(env.PARENTAL_TURN_KEY_ID || '');
  const analyticsToken = String(env.PARENTAL_TURN_ANALYTICS_TOKEN || '');
  const configuredStopBytes = env.PARENTAL_TURN_USAGE_STOP_BYTES == null
    ? TURN_DEFAULT_STOP_BYTES
    : Number(env.PARENTAL_TURN_USAGE_STOP_BYTES);
  if (!/^[a-f0-9]{32}$/i.test(accountId) || !/^[a-f0-9]{32}$/i.test(keyId) ||
      analyticsToken.length < 20 || !Number.isFinite(configuredStopBytes) || configuredStopBytes < 1) {
    throw new ExtendedError(503, 'TURN credentials and monthly usage guard are not configured');
  }
  // A deployment variable may lower the stop point, but must never raise it above the free-tier safety ceiling.
  const stopBytes = Math.min(configuredStopBytes, TURN_DEFAULT_STOP_BYTES);

  const now = Date.now();
  const month = turnMonthKey(new Date(now));
  const cacheKey = 'parental_turn_usage_' + month;
  const cached = await env.DB.prepare('SELECT value,updated_at FROM system_flags WHERE key=?').bind(cacheKey).first();
  let cache = cached?.value ? safeJson(cached.value, null) : null;

  if (cache?.stopped === true) {
    return { stopped: true, month, egress_bytes: Number(cache.egress_bytes || 0), stop_bytes: stopBytes };
  }
  if (cache?.checked_at && now - Number(cache.checked_at) < TURN_USAGE_REFRESH_MS) {
    return { stopped: false, month, egress_bytes: Number(cache.egress_bytes || 0), stop_bytes: stopBytes };
  }

  const dateFrom = new Date(Date.UTC(new Date(now).getUTCFullYear(), new Date(now).getUTCMonth(), 1)).toISOString();
  const dateTo = new Date(now).toISOString();
  // All Nyx devices share one Cloudflare customIdentifier so the query returns one
  // accurately sampled monthly total for the product, not one arbitrary user's usage.
  const gql = 'query NyxTurnMonthlyUsage { viewer { accounts(filter: { accountTag: "' + accountId + '" }) {' +
    ' callsTurnUsageAdaptiveGroups(limit: 1, orderBy: [customIdentifier_ASC], ' +
    ' filter: { datetimeMinute_gt: "' + dateFrom + '", datetimeMinute_lt: "' + dateTo + '", customIdentifier: "nyx" }) {' +
    ' dimensions { customIdentifier } sum { egressBytes } } } } }';
  let response;
  try {
    response = await fetch('https://api.cloudflare.com/client/v4/graphql', {
      method: 'POST',
      headers: { 'Authorization': 'Bearer ' + analyticsToken, 'Content-Type': 'application/json' },
      body: JSON.stringify({ query: gql }),
    });
  } catch (_) {
    throw new ExtendedError(503, 'TURN usage monitor is unavailable; new live sessions are blocked');
  }
  if (!response.ok) throw new ExtendedError(503, 'TURN usage monitor could not verify current usage; new live sessions are blocked');
  const payload = await response.json().catch(() => null);
  if (!payload || (Array.isArray(payload.errors) && payload.errors.length)) {
    throw new ExtendedError(503, 'TURN usage monitor could not verify current usage; new live sessions are blocked');
  }
  const groups = payload?.data?.viewer?.accounts?.[0]?.callsTurnUsageAdaptiveGroups;
  if (!Array.isArray(groups)) throw new ExtendedError(503, 'TURN analytics returned an unexpected result; new live sessions are blocked');
  const egressBytes = Number(groups[0]?.sum?.egressBytes || 0);
  if (!Number.isFinite(egressBytes) || egressBytes < 0) {
    throw new ExtendedError(503, 'TURN analytics returned invalid usage; new live sessions are blocked');
  }
  const stopped = egressBytes >= stopBytes;
  cache = { month, egress_bytes: egressBytes, stop_bytes: stopBytes, checked_at: now, stopped };
  await env.DB.prepare(
    'INSERT INTO system_flags(key,value,updated_at) VALUES(?,?,?) ' +
    'ON CONFLICT(key) DO UPDATE SET value=excluded.value,updated_at=excluded.updated_at'
  ).bind(cacheKey, JSON.stringify(cache), String(now)).run();

  if (stopped && me) {
    await audit(env, me, 'parental_turn_monthly_safety_stop', 'turn_usage', month, {
      egress_bytes: egressBytes, stop_bytes: stopBytes,
    }, request);
  }
  return { stopped, month, egress_bytes: egressBytes, stop_bytes: stopBytes };
}

async function parentLiveIceConfig(env, me, request = null) {
  requireParentLiveEnabled(env);
  const keyId = String(env.PARENTAL_TURN_KEY_ID || '');
  const turnToken = String(env.PARENTAL_TURN_API_TOKEN || '');
  if (!/^[a-f0-9]{32}$/i.test(keyId) || turnToken.length < 32) {
    throw new ExtendedError(503, 'secure Cloudflare TURN key is not configured');
  }
  const usage = await parentTurnUsage(env, me, request);
  if (usage.stopped) {
    throw new ExtendedError(503, 'Nyx has paused new live sessions before reaching the monthly free TURN allowance; it will check again next month');
  }
  let response;
  try {
    response = await fetch(
      'https://rtc.live.cloudflare.com/v1/turn/keys/' + keyId + '/credentials/generate-ice-servers',
      {
        method: 'POST',
        headers: { 'Authorization': 'Bearer ' + turnToken, 'Content-Type': 'application/json' },
        // Use one product-level identifier so Cloudflare can aggregate all Nyx devices into a single usage group.
        body: JSON.stringify({ ttl: 900, customIdentifier: 'nyx' }), // 15-minute credentials are refreshed by the clients every 5 minutes.
      },
    );
  } catch (_) {
    throw new ExtendedError(503, 'Cloudflare TURN could not issue secure connection credentials');
  }
  if (!response.ok) throw new ExtendedError(503, 'Cloudflare TURN could not issue secure connection credentials');
  const payload = await response.json().catch(() => null);
  const iceServers = payload?.result?.iceServers || payload?.iceServers;
  if (!Array.isArray(iceServers) || !iceServers.some(server => server?.urls)) {
    throw new ExtendedError(503, 'Cloudflare TURN returned an invalid ICE configuration');
  }
  await audit(env, me, 'obtain_parental_live_turn_credential', 'parental_live', me.id, {
    key_id: keyId, expires_in_seconds: 900, custom_identifier: 'nyx', month_egress_bytes: usage.egress_bytes,
    safety_stop_bytes: usage.stop_bytes,
  }, request);
  return out({
    ice_transport_policy: 'relay',
    ice_servers: iceServers,
    credential_expires_at: Date.now() + 86400 * 1000,
    usage_guard: { month: usage.month, egress_bytes: usage.egress_bytes, stop_bytes: usage.stop_bytes },
  });
}

async function parentLiveCreate(request, env, me, linkId, childId) {
  requireParentLiveEnabled(env);
  const usage = await parentTurnUsage(env, me, request);
  if (usage.stopped) {
    throw new ExtendedError(503, 'Nyx has paused new live sessions before reaching the monthly free TURN allowance; it will check again next month');
  }
  const link = await env.DB.prepare(
    "SELECT id FROM parent_links WHERE id=? AND guardian_id=? AND child_id=? AND status='active' AND guardian_verified_at IS NOT NULL"
  ).bind(linkId, me.id, childId).first();
  if (!link) throw new ExtendedError(403, 'active, verified guardian link required');
  const b = await readBodyJson(request);
  const mode = text(b.media_mode || 'audio_video', 20);
  if (!['audio','audio_video'].includes(mode)) throw new ExtendedError(400, 'invalid media mode');
  const now = Date.now();
  await expireParentLiveSessions(env, now);
  const open = await env.DB.prepare(
    "SELECT id FROM parental_live_sessions WHERE child_id=? AND status IN ('requested','accepted','live')"
  ).bind(childId).first();
  if (open) throw new ExtendedError(409, 'a live supervision session is already pending or active for this account');
  const recent = await env.DB.prepare(
    'SELECT requested_at FROM parental_live_sessions WHERE guardian_id=? AND child_id=? ORDER BY requested_at DESC LIMIT 1'
  ).bind(me.id, childId).first();
  if (recent && now - recent.requested_at < 60_000) throw new ExtendedError(429, 'please wait before sending another live request');
  const sessionId = id();
  await env.DB.prepare(
    "INSERT INTO parental_live_sessions(id,parent_link_id,guardian_id,child_id,media_mode,status,requested_at,expires_at) VALUES(?,?,?,?,?,'requested',?,?)"
  ).bind(sessionId, linkId, me.id, childId, mode, now, now + PARENT_LIVE_REQUEST_TTL_MS).run();
  await audit(env, me, 'request_parental_live_session', 'parental_live_session', sessionId, { child_id: childId, media_mode: mode }, request);
  try { await pushUsers(env, [childId], { type: 'parent_live_request', session_id: sessionId, media_mode: mode }); }
  catch (e) { console.error('parent live push error', String(e)); }
  return out({ id: sessionId, status: 'requested', media_mode: mode, expires_at: now + PARENT_LIVE_REQUEST_TTL_MS }, 201);
}

async function parentLiveRequests(env, me) {
  requireParentLiveEnabled(env);
  const now = Date.now();
  await expireParentLiveSessions(env, now);
  const rows = await env.DB.prepare(
    "SELECT s.id,s.parent_link_id,s.guardian_id,s.media_mode,s.status,s.requested_at,s.expires_at,u.username AS guardian_username,u.display_name AS guardian_name " +
    "FROM parental_live_sessions s JOIN users u ON u.id=s.guardian_id WHERE s.child_id=? AND s.status='requested' AND s.expires_at>? ORDER BY s.requested_at DESC LIMIT 10"
  ).bind(me.id, now).all();
  return out({ requests: rows.results || [] });
}

async function parentLiveSessions(env, me) {
  requireParentLiveEnabled(env);
  const now = Date.now();
  await expireParentLiveSessions(env, now);
  const rows = await env.DB.prepare(
    "SELECT s.id,s.parent_link_id,s.guardian_id,s.child_id,s.media_mode,s.status,s.requested_at,s.accepted_at,s.child_started_at,s.expires_at," +
    "g.username AS guardian_username,c.username AS child_username " +
    "FROM parental_live_sessions s JOIN users g ON g.id=s.guardian_id JOIN users c ON c.id=s.child_id " +
    "WHERE (s.guardian_id=? OR s.child_id=?) AND s.status IN ('requested','accepted','live') ORDER BY s.requested_at DESC LIMIT 20"
  ).bind(me.id, me.id).all();
  return out({ sessions: rows.results || [] });
}

async function parentLiveRespond(request, env, me, sessionId) {
  requireParentLiveEnabled(env);
  const b = await readBodyJson(request);
  const action = text(b.action, 12);
  if (!['accept','reject'].includes(action)) throw new ExtendedError(400, 'invalid response');
  const now = Date.now();
  await expireParentLiveSessions(env, now);
  const session = await env.DB.prepare("SELECT * FROM parental_live_sessions WHERE id=? AND child_id=? AND status='requested'").bind(sessionId, me.id).first();
  if (!session || session.expires_at <= now) throw new ExtendedError(404, 'pending live request not found or expired');
  const nextStatus = action === 'accept' ? 'accepted' : 'rejected';
  const updated = await env.DB.prepare("UPDATE parental_live_sessions SET status=?,accepted_at=?,expires_at=? WHERE id=? AND status='requested'")
    .bind(nextStatus, action === 'accept' ? now : null, action === 'accept' ? now + PARENT_LIVE_ACCEPT_TTL_MS : now, sessionId).run();
  if (!updated.meta?.changes) throw new ExtendedError(409, 'live request was already answered');
  await audit(env, me, action === 'accept' ? 'accept_parental_live_request' : 'reject_parental_live_request', 'parental_live_session', sessionId, { media_mode: session.media_mode }, request);
  try { await pushUsers(env, [session.guardian_id], { type: 'parent_live_response', session_id: sessionId, status: nextStatus }); }
  catch (e) { console.error('parent live push error', String(e)); }
  return out({ ok: true, status: nextStatus, media_mode: session.media_mode });
}

async function parentLiveStart(request, env, me, sessionId) {
  requireParentLiveEnabled(env);
  const b = await readBodyJson(request);
  const now = Date.now();
  await expireParentLiveSessions(env, now);
  const session = await env.DB.prepare("SELECT * FROM parental_live_sessions WHERE id=? AND child_id=? AND status='accepted'").bind(sessionId, me.id).first();
  if (!session || session.expires_at <= now) throw new ExtendedError(404, 'accepted live session not found or expired');
  // Android must request and receive runtime permissions on the child's device before this call.
  // The API never opens sensors itself; this assertion is an auditable client confirmation only.
  if (b.microphone_permission_granted !== true) throw new ExtendedError(403, 'microphone permission must be granted on the child device');
  if (session.media_mode === 'audio_video' && b.camera_permission_granted !== true) {
    throw new ExtendedError(403, 'camera permission must be granted on the child device');
  }
  const updated = await env.DB.prepare(
    "UPDATE parental_live_sessions SET status='live',child_started_at=?,expires_at=0,guardian_last_seen_at=?,child_last_seen_at=? WHERE id=? AND status='accepted'"
  ).bind(now, now, now, sessionId).run();
  if (!updated.meta?.changes) throw new ExtendedError(409, 'live session has already started or ended');
  await audit(env, me, 'start_parental_live_stream', 'parental_live_session', sessionId, { media_mode: session.media_mode, microphone_permission_granted: true, camera_permission_granted: session.media_mode === 'audio_video' }, request);
  try { await pushUsers(env, [session.guardian_id], { type: 'parent_live_started', session_id: sessionId, media_mode: session.media_mode }); }
  catch (e) { console.error('parent live push error', String(e)); }
  return out({ ok: true, status: 'live', expires_at: null, duration_limit: null });
}

async function parentLiveSignal(request, env, me, sessionId) {
  requireParentLiveEnabled(env);
  const b = await readBodyJson(request, 60000);
  const type = text(b.signal_type, 20);
  const payload = typeof b.payload === 'string' ? b.payload : '';
  if (!['offer','answer','candidate'].includes(type) || !payload || payload.length > 50000) throw new ExtendedError(400, 'invalid WebRTC signal');
  if (type === 'candidate') {
    try {
      const candidate = JSON.parse(payload);
      if (!candidate || typeof candidate.candidate !== 'string' || candidate.candidate.length > 4000 ||
          typeof candidate.sdp_m_line_index !== 'number' || typeof candidate.sdp_mid !== 'string') throw new Error('invalid candidate');
    } catch (_) { throw new ExtendedError(400, 'invalid ICE candidate'); }
  } else if (!payload.startsWith('v=0\r\n') || !payload.includes('a=') ) {
    throw new ExtendedError(400, 'invalid session description');
  }
  const now = Date.now();
  await expireParentLiveSessions(env, now);
  const session = await env.DB.prepare("SELECT * FROM parental_live_sessions WHERE id=? AND status='live' AND (guardian_id=? OR child_id=?)")
    .bind(sessionId, me.id, me.id).first();
  if (!session) throw new ExtendedError(404, 'live session not found or ended');
  await touchParentLiveParticipant(env, session, me.id, now);
  if (type === 'offer' && me.id !== session.child_id) throw new ExtendedError(403, 'only the child device may send the initial offer');
  if (type === 'answer' && me.id !== session.guardian_id) throw new ExtendedError(403, 'only the verified guardian may answer the offer');
  const count = await env.DB.prepare('SELECT COUNT(*) AS n FROM parental_live_signals WHERE session_id=?').bind(sessionId).first();
  if ((count?.n || 0) >= 150) throw new ExtendedError(429, 'live signalling message limit reached');
  const to = me.id === session.child_id ? session.guardian_id : session.child_id;
  await env.DB.prepare('INSERT INTO parental_live_signals(session_id,from_user_id,to_user_id,signal_type,payload,created_at) VALUES(?,?,?,?,?,?)')
    .bind(sessionId, me.id, to, type, payload, now).run();
  return out({ ok: true });
}

async function parentLiveGetSignals(url, env, me, sessionId) {
  requireParentLiveEnabled(env);
  const now = Date.now();
  await expireParentLiveSessions(env, now);
  const session = await env.DB.prepare("SELECT id,guardian_id,child_id FROM parental_live_sessions WHERE id=? AND status='live' AND (guardian_id=? OR child_id=?)")
    .bind(sessionId, me.id, me.id).first();
  if (!session) throw new ExtendedError(404, 'live session not found or ended');
  await touchParentLiveParticipant(env, session, me.id, now);
  const requestedAfterId = Number.parseInt(url.searchParams.get('after_id') || '0', 10);
  const afterId = Number.isFinite(requestedAfterId) ? Math.max(0, requestedAfterId) : 0;
  const rows = await env.DB.prepare('SELECT id,from_user_id,signal_type,payload,created_at FROM parental_live_signals WHERE session_id=? AND to_user_id=? AND id>? ORDER BY id ASC LIMIT 50')
    .bind(sessionId, me.id, afterId).all();
  return out({ signals: rows.results || [] });
}

async function parentLiveEnd(env, me, sessionId, request) {
  requireParentLiveEnabled(env);
  const session = await env.DB.prepare("SELECT * FROM parental_live_sessions WHERE id=? AND (guardian_id=? OR child_id=?) AND status IN ('requested','accepted','live')")
    .bind(sessionId, me.id, me.id).first();
  if (!session) throw new ExtendedError(404, 'open live session not found');
  const now = Date.now();
  await env.DB.batch([
    env.DB.prepare("UPDATE parental_live_sessions SET status='ended',ended_at=?,ended_by=?,end_reason='participant_ended' WHERE id=?").bind(now, me.id, sessionId),
    env.DB.prepare('DELETE FROM parental_live_signals WHERE session_id=?').bind(sessionId),
  ]);
  const peerId = me.id === session.child_id ? session.guardian_id : session.child_id;
  await audit(env, me, 'end_parental_live_session', 'parental_live_session', sessionId, { media_mode: session.media_mode }, request);
  try { await pushUsers(env, [peerId], { type: 'parent_live_ended', session_id: sessionId }); }
  catch (e) { console.error('parent live push error', String(e)); }
  return out({ ok: true, status: 'ended' });
}

export async function extendedRoute(request, env, me) {
  const url=new URL(request.url); const path=url.pathname; const method=request.method;
  let m;
  try {
    if (method==='POST' && path==='/v1/admin/reauth') return await adminReauthenticate(request,env,me);
    if (method==='GET' && path==='/v1/me') {
      const own=await env.DB.prepare('SELECT email,email_verified_at,phone_e164,phone_verified_at,birth_date FROM users WHERE id=?').bind(me.id).first();
      return out({
        id:me.id,username:me.username,display_name:me.display_name,role:me.role||'user',
        capabilities:me.role==='admin'?await capabilities(env,me.id):[],
        email:own?.email||null,email_verified:Boolean(own?.email_verified_at),
        phone_e164:own?.phone_e164||null,phone_verified:Boolean(own?.phone_verified_at),
        birth_date:own?.birth_date||null
      });
    }
    if (method==='POST' && path==='/v1/auth/google') return await googleAuth(request,env);
    if (method==='POST' && path==='/v1/email/verification/request') return await requestEmailVerification(request,env,me);
    if (method==='POST' && path==='/v1/email/verification/confirm') return await confirmEmailVerification(request,env,me);
    if (method==='PUT' && path==='/v1/me/profile') return await updateOwnAccountProfile(request,env,me);
    if (method==='POST' && path==='/v1/recovery-code') return await createRecoveryCode(request,env,me);
    if (method==='GET' && path==='/v1/sessions') return await listOwnSessions(env,me);
    if (method==='POST' && path==='/v1/sessions/revoke-others') return await revokeOtherSessions(env,me);
    m=/^\/v1\/sessions\/([0-9a-f-]{32,36})$/.exec(path);
    if (m && method==='DELETE') return await revokeOwnSession(env,me,m[1]);
    if (method==='POST' && path==='/v1/nearby/presence') return await nearbyPresence(request,env,me);
    if (method==='GET' && path==='/v1/nearby/resolve') return await nearbyResolve(url,env,me);
    m=/^\/v1\/nearby\/presence\/([0-9a-f]{32})$/.exec(path);
    if (m && method==='DELETE') return await nearbyStop(env,me,m[1]);
    if (method==='POST' && path==='/v1/location-shares') return await createLocationShare(request,env,me);
    if (method==='GET' && path==='/v1/location-shares') return await listLocationShares(url,env,me);
    m=/^\/v1\/location-shares\/([0-9a-f-]{36})$/.exec(path);
    if (m && method==='PUT') return await updateLocationShare(request,env,me,m[1]);
    if (m && method==='DELETE') return await stopLocationShare(env,me,m[1]);
    if (method==='GET' && path==='/v1/admin/overview') return await superAdminOverview(env,me,request);
    if (method==='GET' && path==='/v1/admin/sessions') return await superAdminSessions(url,env,me,request);
    m=/^\/v1\/admin\/sessions\/([0-9a-f-]{32,36})$/.exec(path);
    if (m && method==='DELETE') return await superAdminRevokeSession(env,me,m[1],request);
    m=/^\/v1\/admin\/users\/([0-9a-f-]{36})\/recovery$/.exec(path);
    if (m && method==='DELETE') return await superAdminInvalidateRecovery(env,me,m[1],request);
    m=/^\/v1\/admin\/users\/([0-9a-f-]{36})\/sessions$/.exec(path);
    if (m && method==='DELETE') return await superAdminUserSessions(env,me,m[1],request);
    if (method==='POST' && path==='/v1/admin/bootstrap') return await bootstrapSuper(request,env,me);
    if (path==='/v1/stories' && method==='GET') return await listStories(env,me);
    if (path==='/v1/stories' && method==='POST') return await createStory(request,env,me);
    m=/^\/v1\/stories\/([0-9a-f-]{36})$/.exec(path);
    if (m && method==='DELETE') return await deleteStory(env,me,m[1]);
    if (path==='/v1/groups' && method==='GET') return await groupList(env,me);
    if (path==='/v1/groups' && method==='POST') return await groupCreate(request,env,me);
    let gm=/^\/v1\/groups\/([0-9a-f-]{36})\/members$/.exec(path);
    if (gm && method==='GET') return await groupMembersList(env,me,gm[1]);
    if (gm && method==='POST') return await groupMembersAction(request,env,me,gm[1]);
    gm=/^\/v1\/groups\/([0-9a-f-]{36})$/.exec(path);
    if (gm && method==='PUT') return await groupUpdate(request,env,me,gm[1]);
    if (gm && method==='DELETE') return await groupDelete(env,me,gm[1],request);
    gm=/^\/v1\/groups\/([0-9a-f-]{36})\/membership$/.exec(path);
    if (gm && method==='DELETE') return await groupLeave(env,me,gm[1],request);
    let m=/^\/v1\/groups\/([0-9a-f-]{36})\/messages$/.exec(path);
    if (m && method==='GET') return await groupMessages(env,me,m[1],url);
    if (m && method==='POST') return await groupSend(request,env,me,m[1]);
    if (method==='POST' && path==='/v1/media/upload') return await uploadMedia(request,env,me,url);
    m=/^\/v1\/media\/([0-9a-f-]{36})$/.exec(path);
    if (m && method==='GET') return await downloadMedia(env,me,m[1],url,request);
    if (method==='POST' && path==='/v1/reports') return await createReport(request,env,me);
    if (method==='POST' && path==='/v1/parent-links') return await parentRequest(request,env,me);
    if (method==='GET' && path==='/v1/parent-links') return await parentLinks(env,me);
    m=/^\/v1\/parent-links\/([0-9a-f-]{36})\/respond$/.exec(path);
    if (m && method==='POST') return await parentRespond(request,env,me,m[1]);
    m=/^\/v1\/parent-links\/([0-9a-f-]{36})\/children\/([0-9a-f-]{36})\/conversations$/.exec(path);
    if (m && method==='GET') return await parentChildChats(env,me,m[2],request);
    m=/^\/v1\/parent-links\/([0-9a-f-]{36})\/children\/([0-9a-f-]{36})\/groups$/.exec(path);
    if (m && method==='GET') return await parentChildGroups(env,me,m[2],request);
    m=/^\/v1\/parent-links\/([0-9a-f-]{36})\/children\/([0-9a-f-]{36})\/groups\/([0-9a-f-]{36})\/messages$/.exec(path);
    if (m && method==='GET') return await parentChildGroupMessages(env,me,m[2],m[3],request);
    m=/^\/v1\/parent-links\/([0-9a-f-]{36})\/children\/([0-9a-f-]{36})\/conversations\/([0-9a-f-]{36})\/messages$/.exec(path);
    if (m && method==='GET') return await parentChildMessages(env,me,m[2],m[3],request);
    m=/^\/v1\/parent-links\/([0-9a-f-]{36})\/children\/([0-9a-f-]{36})\/live-sessions$/.exec(path);
    if (m && method==='POST') return await parentLiveCreate(request,env,me,m[1],m[2]);
    if (method==='GET' && path==='/v1/parent-live/ice-config') return await parentLiveIceConfig(env,me,request);
    if (method==='GET' && path==='/v1/parent-live/requests') return await parentLiveRequests(env,me);
    if (method==='GET' && path==='/v1/parent-live/sessions') return await parentLiveSessions(env,me);
    m=/^\/v1\/parent-live\/([0-9a-f-]{36})\/(respond|start|signals|end)$/.exec(path);
    if (m && m[2]==='respond' && method==='POST') return await parentLiveRespond(request,env,me,m[1]);
    if (m && m[2]==='start' && method==='POST') return await parentLiveStart(request,env,me,m[1]);
    if (m && m[2]==='signals' && method==='POST') return await parentLiveSignal(request,env,me,m[1]);
    if (m && m[2]==='end' && method==='POST') return await parentLiveEnd(env,me,m[1],request);
    m=/^\/v1\/parent-live\/([0-9a-f-]{36})\/signals$/.exec(path);
    if (m && method==='GET') return await parentLiveGetSignals(url,env,me,m[1]);
    if (method==='POST' && path==='/v1/devices/register') return await deviceRegister(request,env,me);
    if (method==='DELETE' && path==='/v1/devices') { await env.DB.prepare('DELETE FROM device_tokens WHERE user_id=? AND token=?').bind(me.id,text(url.searchParams.get('token'),4096)).run(); return out({ok:true}); }
    if (method==='GET' && path==='/v1/admin/stats') {
      await requireAdmin(env,me,'review_reports');
      const [users,groups,reports,admins]=await Promise.all([
        env.DB.prepare('SELECT COUNT(*) AS n FROM users').first(),env.DB.prepare('SELECT COUNT(*) AS n FROM groups').first(),
        env.DB.prepare("SELECT COUNT(*) AS n FROM reports WHERE status='open'").first(),env.DB.prepare("SELECT COUNT(*) AS n FROM users WHERE role='admin'").first()
      ]);
      await audit(env,me,'view_dashboard','system','stats',{},request);
      return out({users:users.n,groups:groups.n,open_reports:reports.n,admins:admins.n,role:me.role});
    }
    if (method==='GET' && path==='/v1/admin/users') return await adminUsers(url,env,me,request);
    m=/^\/v1\/admin\/users\/([0-9a-f-]{36})$/.exec(path);
    if (m && method==='GET') return await adminUserDetail(env,me,m[1],request);
    m=/^\/v1\/admin\/users\/([0-9a-f-]{36})\/status$/.exec(path);
    if (m && method==='PUT') return await changeUserStatus(request,env,me,m[1]);
    if (method==='POST' && path==='/v1/admins') return await adminCreate(request,env,me);
    if (method==='GET' && path==='/v1/admin/admins') return await adminListAdmins(env,me,request);
    m=/^\/v1\/admins\/([0-9a-f-]{36})$/.exec(path);
    if (m && method==='PUT') return await adminUpdate(request,env,me,m[1]);
    if (m && method==='DELETE') return await adminDelete(env,me,m[1],request);
    if (method==='GET' && path==='/v1/admin/parent-links') return await allParentLinks(env,me,request);
    m=/^\/v1\/admin\/parent-links\/([0-9a-f-]{36})\/verify$/.exec(path);
    if (m && method==='POST') return await verifyParentLink(request,env,me,m[1]);
    m=/^\/v1\/admin\/users\/([0-9a-f-]{36})\/conversations$/.exec(path);
    if (m && method==='GET') return await adminUserConversations(env,me,m[1],request);
    if (method==='GET' && path==='/v1/admin/groups') return await adminGroups(url,env,me,request);
    m=/^\/v1\/admin\/groups\/([0-9a-f-]{36})$/.exec(path);
    if (m && method==='DELETE') return await adminDeleteGroup(env,me,m[1],request);
    m=/^\/v1\/admin\/groups\/([0-9a-f-]{36})\/members$/.exec(path);
    if (m && method==='GET') return await adminGroupMembers(env,me,m[1],request);
    m=/^\/v1\/admin\/groups\/([0-9a-f-]{36})\/messages$/.exec(path);
    if (m && method==='GET') return await adminGroupMessages(env,me,m[1],request);
    m=/^\/v1\/admin\/conversations\/([0-9a-f-]{36})\/messages$/.exec(path);
    if (m && method==='GET') return await adminConversationMessages(env,me,m[1],request);
    if (method==='GET' && path==='/v1/admin/reports') return await reportList(url,env,me,request);
    m=/^\/v1\/admin\/reports\/([0-9a-f-]{36})\/context$/.exec(path);
    if (m && method==='GET') return await reportContext(env,me,m[1],request);
    m=/^\/v1\/admin\/reports\/([0-9a-f-]{36})\/resolve$/.exec(path);
    if (m && method==='POST') return await reportResolve(request,env,me,m[1]);
    m=/^\/v1\/admin\/audit$/.exec(path);
    if (m && method==='GET') { await requireSuper(me); const rows=await env.DB.prepare('SELECT actor_id,action,entity_type,entity_id,details_json,created_at FROM admin_audit ORDER BY id DESC LIMIT 500').all(); await audit(env,me,'view_audit_log','audit','latest',{},request); return out({events:rows.results||[]}); }
    return null;
  } catch (e) {
    if (e instanceof ExtendedError) return out({error:e.message},e.status);
    throw e;
  }
}
