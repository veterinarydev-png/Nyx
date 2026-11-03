import { createClient, type SupabaseClient } from "npm:@supabase/supabase-js@2.105.0";

const HEADERS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, apikey, content-type, x-client-info, x-request-id",
  "Access-Control-Allow-Methods": "GET, POST, PUT, DELETE, OPTIONS",
  "Content-Type": "application/json; charset=utf-8",
  "Cache-Control": "no-store",
  "Vary": "Origin",
};
const USERNAME = /^[A-Za-z0-9_]{3,20}$/;
const EMAIL = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
const PHONE = /^\+[1-9][0-9]{7,14}$/;
const MAX_BODY = 32768;
const SESSION_TTL_MS = 30 * 24 * 60 * 60 * 1000;

class HttpError extends Error {
  status: number;
  constructor(status: number, message: string) { super(message); this.status = status; }
}
type SessionResult = {
  access_token: string;
  refresh_token: string;
  expires_in: number;
  expires_at?: number;
  user: { id: string; email?: string; phone?: string; user_metadata?: Record<string, unknown> };
};

const json = (data: unknown, status = 200) =>
  new Response(JSON.stringify(data), { status, headers: HEADERS });

function requiredText(v: unknown, label: string, min = 1, max = 500): string {
  if (typeof v !== "string") throw new HttpError(400, label + " is required");
  const s = v.trim();
  if (s.length < min || s.length > max) throw new HttpError(400, "invalid " + label);
  return s;
}
function optionalText(v: unknown, max = 500): string {
  if (v === undefined || v === null) return "";
  if (typeof v !== "string" || v.trim().length > max) throw new HttpError(400, "invalid text value");
  return v.trim();
}
function getJwtClaims(token: string): Record<string, unknown> {
  try {
    const part = token.split(".")[1].replace(/-/g, "+").replace(/_/g, "/");
    return JSON.parse(atob(part.padEnd(Math.ceil(part.length / 4) * 4, "=")));
  } catch { throw new HttpError(401, "invalid access token"); }
}
async function digest(value: string): Promise<string> {
  const bytes = new TextEncoder().encode(value);
  const result = await crypto.subtle.digest("SHA-256", bytes);
  return [...new Uint8Array(result)].map(b => b.toString(16).padStart(2, "0")).join("");
}
function getUrl(): string {
  const value = Deno.env.get("SUPABASE_URL");
  if (!value) throw new HttpError(503, "Supabase URL is not configured");
  return value.replace(/\/+$/, "");
}
function getApiKey(kind: "public" | "secret"): string {
  if (kind === "public") {
    if (Deno.env.get("SUPABASE_ANON_KEY")) return Deno.env.get("SUPABASE_ANON_KEY")!;
    try {
      const keys = JSON.parse(Deno.env.get("SUPABASE_PUBLISHABLE_KEYS") || "{}");
      if (typeof keys.default === "string") return keys.default;
    } catch { /* no-op */ }
    throw new HttpError(503, "Supabase publishable key is unavailable");
  }
  if (Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")) return Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;
  try {
    const keys = JSON.parse(Deno.env.get("SUPABASE_SECRET_KEYS") || "{}");
    if (typeof keys.default === "string") return keys.default;
  } catch { /* no-op */ }
  throw new HttpError(503, "server-side Supabase key is unavailable");
}
function adminClient(): SupabaseClient {
  return createClient(getUrl(), getApiKey("secret"), {
    auth: { autoRefreshToken: false, persistSession: false, detectSessionInUrl: false },
  });
}
function publicClient(): SupabaseClient {
  return createClient(getUrl(), getApiKey("public"), {
    auth: { autoRefreshToken: false, persistSession: false, detectSessionInUrl: false },
  });
}
async function readJson(req: Request): Promise<Record<string, unknown>> {
  const declared = Number(req.headers.get("content-length") || 0);
  if (declared > MAX_BODY) throw new HttpError(413, "request body too large");
  const raw = await req.text();
  if (new TextEncoder().encode(raw).length > MAX_BODY) throw new HttpError(413, "request body too large");
  try {
    const value = raw ? JSON.parse(raw) : {};
    if (!value || typeof value !== "object" || Array.isArray(value)) throw new Error("object required");
    return value;
  } catch { throw new HttpError(400, "invalid JSON body"); }
}
function requestIp(req: Request): string {
  return (req.headers.get("x-forwarded-for") || "").split(",")[0].trim();
}
async function securityEvent(
  db: SupabaseClient, req: Request, userId: string | null, eventType: string,
  outcome: "success" | "failure" | "denied" = "success", provider = "password",
  metadata: Record<string, unknown> = {},
) {
  const { error } = await db.from("account_security_events").insert({
    user_id: userId,
    event_type: eventType,
    outcome,
    ip_hash: await digest(requestIp(req)),
    user_agent_hash: await digest(req.headers.get("user-agent") || ""),
    provider,
    metadata,
    occurred_at: new Date().toISOString(),
  });
  if (error) throw new HttpError(500, "security event could not be recorded");
}
async function rateLimitKeys(req: Request, usernameOrEmail: string) {
  const normalized = usernameOrEmail.trim().toLowerCase();
  const ip = requestIp(req) || "unknown";
  return [
    await digest("nyx:login:account-ip:" + normalized + ":" + ip),
    await digest("nyx:login:ip:" + ip),
  ];
}
async function checkRateLimit(db: SupabaseClient, keys: string[]) {
  const now = new Date().toISOString();
  const { data, error } = await db.from("auth_rate_limits")
    .select("key_hash,blocked_until").in("key_hash", keys);
  if (error) throw new HttpError(503, "authentication rate limit could not be checked");
  if ((data || []).some(row => row.blocked_until && row.blocked_until > now)) {
    throw new HttpError(429, "too many attempts; try again later");
  }
}
async function recordFailedAttempt(db: SupabaseClient, keys: string[]) {
  const now = new Date().toISOString();
  for (const key of keys) {
    const { error } = await db.rpc("nyx_register_auth_failure", {
      p_key_hash: key,
      p_now: now,
      p_window_seconds: 900,
      p_max_attempts: 5,
      p_block_seconds: 900,
    });
    if (error) throw new HttpError(503, "authentication rate limit could not be updated");
  }
}
async function clearFailedAttempts(db: SupabaseClient, keys: string[]) {
  // Clear only the account+IP bucket. Keep the shared-IP bucket so a successful
  // login to one account cannot reset the cross-account password-spray counter.
  const { error } = await db.from("auth_rate_limits").delete().eq("key_hash", keys[0]);
  if (error) throw new HttpError(503, "authentication rate limit could not be cleared");
}
async function findProfileByUsername(db: SupabaseClient, username: string) {
  const { data, error } = await db.from("profiles")
    .select("id,username,display_name,email,phone_e164,birth_date,email_verified_at,phone_verified_at,role,account_status")
    .ilike("username", username).maybeSingle();
  if (error) throw new HttpError(503, "account lookup failed");
  return data;
}
async function getActor(req: Request, db: SupabaseClient) {
  const match = /^Bearer\s+(.+)$/i.exec(req.headers.get("Authorization") || "");
  if (!match) throw new HttpError(401, "login required");
  const token = match[1];
  const { data, error } = await db.auth.getUser(token);
  if (error || !data.user) throw new HttpError(401, "invalid or expired session");
  const claims = getJwtClaims(token);
  const sessionId = typeof claims.session_id === "string" ? claims.session_id : "";
  if (!sessionId) throw new HttpError(401, "session id is missing");
  const { data: profile, error: profileError } = await db.from("profiles")
    .select("id,username,display_name,email,phone_e164,birth_date,email_verified_at,phone_verified_at,role,account_status")
    .eq("id", data.user.id).maybeSingle();
  if (profileError || !profile) throw new HttpError(403, "Nyx account profile is unavailable");
  if (profile.account_status !== "active") throw new HttpError(403, "account is suspended");
  const { data: activeSession, error: sessionError } = await db.from("user_sessions")
    .select("session_id").eq("session_id", sessionId).eq("user_id", profile.id)
    .is("revoked_at", null).gt("expires_at", new Date().toISOString()).maybeSingle();
  if (sessionError || !activeSession) throw new HttpError(401, "this device session has been revoked or expired");
  return { user: data.user, profile, token, sessionId };
}
async function storeSession(
  db: SupabaseClient, req: Request, result: SessionResult,
  deviceName: string, platform: string,
) {
  const claims = getJwtClaims(result.access_token);
  const sessionId = typeof claims.session_id === "string" ? claims.session_id : "";
  const userId = result.user.id;
  if (!sessionId || !userId) throw new HttpError(500, "Auth did not return a valid session identifier");
  const now = new Date().toISOString();
  const expiry = new Date((result.expires_at || (Math.floor(Date.now() / 1000) + result.expires_in)) * 1000).toISOString();
  const { error } = await db.from("user_sessions").upsert({
    session_id: sessionId,
    user_id: userId,
    device_name: deviceName || "Android device",
    platform: platform || "android",
    created_at: now,
    last_seen_at: now,
    expires_at: new Date(Date.now() + SESSION_TTL_MS).toISOString(),
    revoked_at: null,
    ip_hash: await digest(requestIp(req)),
    user_agent_hash: await digest(req.headers.get("user-agent") || ""),
  }, { onConflict: "session_id" });
  if (error) throw new HttpError(500, "device session could not be registered");
  return { sessionId, expiresAt: Date.parse(expiry) };
}
function safeUser(profile: Record<string, unknown>) {
  return {
    id: profile.id,
    username: profile.username,
    display_name: profile.display_name,
    email: profile.email || null,
    phone_e164: profile.phone_e164 || null,
    birth_date: profile.birth_date || null,
    role: profile.role || "user",
  };
}
async function signOutRest(token: string, scope: "local" | "global" | "others") {
  const response = await fetch(getUrl() + "/auth/v1/logout?scope=" + scope, {
    method: "POST",
    headers: { apikey: getApiKey("public"), Authorization: "Bearer " + token },
  });
  if (!response.ok && response.status !== 401) {
    const body = await response.text();
    throw new HttpError(502, "Auth sign-out failed: " + body.slice(0, 180));
  }
}
async function register(req: Request, body: Record<string, unknown>, db: SupabaseClient) {
  const username = requiredText(body.username, "username", 3, 20);
  const displayName = requiredText(body.display_name, "display_name", 1, 50);
  const password = requiredText(body.password, "password", 8, 128);
  const email = requiredText(body.email, "email", 3, 254).toLowerCase();
  const phone = requiredText(body.phone_e164, "phone_e164", 9, 16);
  const birthDate = requiredText(body.birth_date, "birth_date", 10, 10);
  if (!USERNAME.test(username)) throw new HttpError(400, "invalid username");
  if (!EMAIL.test(email)) throw new HttpError(400, "invalid email");
  if (!PHONE.test(phone)) throw new HttpError(400, "invalid international phone number");
  if (!/^\d{4}-\d{2}-\d{2}$/.test(birthDate) || Number.isNaN(Date.parse(birthDate)) ||
      Date.parse(birthDate) > Date.now() || Date.parse(birthDate) < Date.now() - 120 * 366 * 86400000) {
    throw new HttpError(400, "invalid birth date");
  }
  const existing = await findProfileByUsername(db, username);
  if (existing) throw new HttpError(409, "username already taken");
  const { data: phoneTaken, error: phoneError } = await db.from("profiles")
    .select("id").eq("phone_e164", phone).maybeSingle();
  if (phoneError) throw new HttpError(503, "phone lookup failed");
  if (phoneTaken) throw new HttpError(409, "phone number already linked to another account");

  const auth = publicClient();
  const { data, error } = await auth.auth.signUp({
    email,
    password,
    options: { data: { username, display_name: displayName, birth_date: birthDate } },
  });
  if (error || !data.user) throw new HttpError(400, "registration failed; check the supplied details");
  const { error: profileError } = await db.from("profiles").update({
    phone_e164: phone,
    updated_at: new Date().toISOString(),
  }).eq("id", data.user.id);
  if (profileError) {
    await securityEvent(db, req, data.user.id, "sign_up", "failure", "email", { profile_sync_failed: true });
    throw new HttpError(500, "account created but profile details could not be saved");
  }
  await securityEvent(db, req, data.user.id, "sign_up", "success", "email");
  if (data.session) {
    const device = optionalText(body.device_name, 80) || "Android device";
    const platform = optionalText(body.platform, 20) || "android";
    await storeSession(db, req, data.session as SessionResult, device, platform);
    return json({
      token: data.session.access_token,
      refresh_token: data.session.refresh_token,
      expires_at: (data.session.expires_at || Math.floor(Date.now() / 1000) + data.session.expires_in) * 1000,
      user: safeUser({
        ...((await db.from("profiles").select("id,username,display_name,email,phone_e164,birth_date,role").eq("id", data.user.id).single()).data || {}),
      }),
      email_verification_required: false,
    }, 201);
  }
  return json({
    verification_required: true,
    email_verification_required: true,
    message: "Check your email for the verification code.",
    user: { id: data.user.id, username, display_name: displayName, email, phone_e164: phone, birth_date: birthDate, role: "user" },
  }, 202);
}
async function login(req: Request, body: Record<string, unknown>, db: SupabaseClient) {
  const identifier = requiredText(body.username, "username", 3, 254);
  const password = requiredText(body.password, "password", 1, 128);
  const keys = await rateLimitKeys(req, identifier);
  await checkRateLimit(db, keys);
  let profile: Record<string, unknown> | null = null;
  if (EMAIL.test(identifier)) {
    const { data, error } = await db.from("profiles")
      .select("id,username,display_name,email,phone_e164,birth_date,role,account_status")
      .ilike("email", identifier).maybeSingle();
    if (error) throw new HttpError(503, "account lookup failed");
    profile = data;
  } else if (USERNAME.test(identifier)) {
    profile = await findProfileByUsername(db, identifier);
  }
  if (!profile?.email || profile.account_status !== "active") {
    await recordFailedAttempt(db, keys);
    await securityEvent(db, req, profile?.id ? String(profile.id) : null, "auth_failure", "failure", "password");
    throw new HttpError(401, "wrong username or password");
  }

  const auth = publicClient();
  const { data, error } = await auth.auth.signInWithPassword({ email: String(profile.email), password });
  if (error || !data.session || !data.user) {
    await recordFailedAttempt(db, keys);
    await securityEvent(db, req, String(profile.id), "auth_failure", "failure", "password");
    throw new HttpError(401, "wrong username or password");
  }
  await clearFailedAttempts(db, keys);
  const device = optionalText(body.device_name, 80) || "Android device";
  const platform = optionalText(body.platform, 20) || "android";
  await storeSession(db, req, data.session as SessionResult, device, platform);
  await securityEvent(db, req, String(profile.id), "sign_in", "success", "password");
  return json({
    token: data.session.access_token,
    refresh_token: data.session.refresh_token,
    expires_at: (data.session.expires_at || Math.floor(Date.now() / 1000) + data.session.expires_in) * 1000,
    user: safeUser(profile),
  });
}

async function refreshSession(req: Request, body: Record<string, unknown>, db: SupabaseClient) {
  const refreshToken = requiredText(body.refresh_token, "refresh_token", 20, 8192);
  const auth = publicClient();
  const { data, error } = await auth.auth.refreshSession({ refresh_token: refreshToken });
  if (error || !data.user || !data.session) throw new HttpError(401, "refresh token is invalid or expired");

  const claims = getJwtClaims(data.session.access_token);
  const sessionId = typeof claims.session_id === "string" ? claims.session_id : "";
  if (!sessionId) throw new HttpError(401, "refreshed session id is missing");

  // A refresh token must never resurrect a device session revoked by the user or Super Admin.
  const { data: currentSession, error: sessionError } = await db.from("user_sessions")
    .select("session_id,device_name,platform").eq("session_id", sessionId)
    .eq("user_id", data.user.id).is("revoked_at", null)
    .gt("expires_at", new Date().toISOString()).maybeSingle();
  if (sessionError || !currentSession) {
    await auth.auth.signOut({ scope: "local" });
    throw new HttpError(401, "device session has been revoked or expired");
  }
  const { data: profile, error: profileError } = await db.from("profiles")
    .select("id,username,display_name,email,phone_e164,birth_date,role,account_status")
    .eq("id", data.user.id).maybeSingle();
  if (profileError || !profile || profile.account_status !== "active") {
    await auth.auth.signOut({ scope: "local" });
    throw new HttpError(403, "account is unavailable");
  }
  await storeSession(
    db, req, data.session as SessionResult,
    currentSession.device_name || "Android device",
    currentSession.platform || "android",
  );
  await recordSessionActivity(db, req, {
    user: data.user, profile, token: data.session.access_token, sessionId,
  } as Awaited<ReturnType<typeof getActor>>);
  return json({
    token: data.session.access_token,
    refresh_token: data.session.refresh_token,
    expires_at: (data.session.expires_at || Math.floor(Date.now() / 1000) + data.session.expires_in) * 1000,
    user: safeUser(profile),
  });
}

async function googleSignIn(req: Request, body: Record<string, unknown>, db: SupabaseClient) {
  const idToken = requiredText(body.id_token, "Google ID token", 100, 8192);
  const auth = publicClient();
  const { data, error } = await auth.auth.signInWithIdToken({ provider: "google", token: idToken });
  if (error || !data.user || !data.session) throw new HttpError(401, "Google sign-in failed; provider may not be configured");
  let { data: profile, error: pe } = await db.from("profiles")
    .select("id,username,display_name,email,phone_e164,birth_date,role,account_status")
    .eq("id", data.user.id).maybeSingle();
  if (pe || !profile) throw new HttpError(500, "Google account profile was not created");
  if (!profile.username.startsWith("nyx_")) {
    // Existing Nyx username remains unchanged.
  } else {
    const username = optionalText(body.username, 20);
    const displayName = optionalText(body.display_name, 50) || data.user.user_metadata?.full_name || data.user.email || "Nyx user";
    const phone = optionalText(body.phone_e164, 16);
    const birthDate = optionalText(body.birth_date, 10);
    if (username) {
      if (!USERNAME.test(username)) throw new HttpError(400, "invalid username");
      const used = await findProfileByUsername(db, username);
      if (used && used.id !== data.user.id) throw new HttpError(409, "username already taken");
    } else {
      throw new HttpError(409, "choose a Nyx username to complete Google sign-in");
    }
    if (phone && !PHONE.test(phone)) throw new HttpError(400, "invalid phone number");
    if (birthDate && !/^\d{4}-\d{2}-\d{2}$/.test(birthDate)) throw new HttpError(400, "invalid birth date");
    const { error: updateError } = await db.from("profiles").update({
      username, display_name: String(displayName).slice(0, 50), phone_e164: phone || null,
      birth_date: birthDate || null, updated_at: new Date().toISOString(),
    }).eq("id", data.user.id);
    if (updateError) throw new HttpError(400, "Google profile completion failed");
    const reload = await db.from("profiles")
      .select("id,username,display_name,email,phone_e164,birth_date,role,account_status")
      .eq("id", data.user.id).single();
    if (reload.error) throw new HttpError(500, "Google profile reload failed");
    profile = reload.data;
  }
  if (profile.account_status !== "active") throw new HttpError(403, "account is suspended");
  await storeSession(db, req, data.session as SessionResult, optionalText(body.device_name, 80) || "Android device", optionalText(body.platform, 20) || "android");
  await securityEvent(db, req, data.user.id, "google_sign_in", "success", "google");
  return json({
    token: data.session.access_token,
    refresh_token: data.session.refresh_token,
    expires_at: (data.session.expires_at || Math.floor(Date.now() / 1000) + data.session.expires_in) * 1000,
    user: safeUser(profile),
  });
}
async function recordSessionActivity(db: SupabaseClient, req: Request, actor: Awaited<ReturnType<typeof getActor>>) {
  const now = new Date().toISOString();
  await db.from("user_sessions").update({
    last_seen_at: now,
    ip_hash: await digest(requestIp(req)),
    user_agent_hash: await digest(req.headers.get("user-agent") || ""),
  }).eq("session_id", actor.sessionId).eq("user_id", actor.profile.id).is("revoked_at", null);
}
async function requestPasswordReset(body: Record<string, unknown>, db: SupabaseClient) {
  const email = requiredText(body.email, "email", 3, 254).toLowerCase();
  if (!EMAIL.test(email)) throw new HttpError(400, "valid email required");
  const { error } = await publicClient().auth.resetPasswordForEmail(email);
  if (error) {
    // Keep the public response independent of whether the account exists.
    return json({ ok: true, message: "If this email is registered, a recovery message will be sent." }, 202);
  }
  return json({ ok: true, message: "If this email is registered, a recovery message will be sent." }, 202);
}
async function completePasswordReset(body: Record<string, unknown>, db: SupabaseClient) {
  const email = requiredText(body.email, "email", 3, 254).toLowerCase();
  const code = requiredText(body.code, "code", 6, 12);
  const password = requiredText(body.new_password, "new_password", 12, 128);
  const auth = publicClient();
  const { data, error } = await auth.auth.verifyOtp({ email, token: code, type: "recovery" });
  if (error || !data.user || !data.session) throw new HttpError(400, "recovery code is invalid or expired");
  const { error: passwordError } = await auth.auth.updateUser({ password });
  if (passwordError) throw new HttpError(400, "password update failed");
  await db.from("user_sessions").update({ revoked_at: new Date().toISOString() })
    .eq("user_id", data.user.id).is("revoked_at", null);
  const { error: signoutError } = await fetch(getUrl() + "/auth/v1/logout?scope=global", {
    method: "POST",
    headers: { apikey: getApiKey("public"), Authorization: "Bearer " + data.session.access_token },
  }).then(async r => ({ error: r.ok ? null : await r.text() }));
  if (signoutError) throw new HttpError(502, "password changed but active sessions could not be fully revoked");
  await db.from("account_recovery_credentials").delete().eq("user_id", data.user.id);
  await securityEvent(db, new Request("https://local.invalid"), data.user.id, "password_reset_completed", "success", "email");
  return json({ ok: true, sessions_revoked: true });
}
async function generateRecoveryCode(req: Request, body: Record<string, unknown>, db: SupabaseClient, actor: Awaited<ReturnType<typeof getActor>>) {
  const password = requiredText(body.current_password, "current_password", 8, 128);
  const auth = publicClient();
  const { data, error } = await auth.auth.signInWithPassword({ email: actor.user.email || "", password });
  if (error || !data.session) throw new HttpError(403, "current password is incorrect");
  // Reauthentication creates a temporary session only. Revoke it before returning the recovery code.
  await signOutRest(data.session.access_token, "local");
  const raw = crypto.getRandomValues(new Uint8Array(16));
  const code = [...raw].map(v => v.toString(16).padStart(2, "0")).join("");
  const { error: saveError } = await db.from("account_recovery_credentials").upsert({
    user_id: actor.profile.id,
    code_hash: await digest(code),
    created_at: new Date().toISOString(),
    used_at: null,
    attempt_count: 0,
  }, { onConflict: "user_id" });
  if (saveError) throw new HttpError(500, "recovery code could not be saved");
  await securityEvent(db, req, actor.profile.id, "password_reset_requested", "success", "recovery_code");
  return json({ recovery_code: code, display_once: true, created_at: new Date().toISOString() });
}
async function recoverAccount(req: Request, body: Record<string, unknown>, db: SupabaseClient) {
  const username = requiredText(body.username, "username", 3, 20);
  const code = requiredText(body.recovery_code, "recovery_code", 32, 32).toLowerCase();
  const password = requiredText(body.new_password, "new_password", 12, 128);
  if (!USERNAME.test(username) || !/^[0-9a-f]{32}$/.test(code)) throw new HttpError(400, "invalid recovery details");
  const profile = await findProfileByUsername(db, username);
  const { data: credential, error } = profile ? await db.from("account_recovery_credentials")
    .select("code_hash,attempt_count,created_at,used_at").eq("user_id", profile.id).maybeSingle() : { data: null, error: null };
  if (error) throw new HttpError(503, "recovery lookup failed");
  const candidate = await digest(code);
  const expires = credential ? Date.parse(credential.created_at) + 30 * 24 * 60 * 60 * 1000 : 0;
  if (!profile || profile.account_status !== "active" || !credential || credential.used_at ||
      credential.attempt_count >= 5 || expires < Date.now() || candidate !== credential.code_hash) {
    if (profile && credential && !credential.used_at) {
      await db.from("account_recovery_credentials").update({ attempt_count: credential.attempt_count + 1 }).eq("user_id", profile.id);
    }
    throw new HttpError(401, "recovery details are invalid or expired");
  }
  const { error: updateError } = await db.auth.admin.updateUserById(profile.id, { password });
  if (updateError) throw new HttpError(400, "password reset failed");
  await db.from("account_recovery_credentials").update({ used_at: new Date().toISOString() }).eq("user_id", profile.id);
  await db.from("user_sessions").update({ revoked_at: new Date().toISOString() }).eq("user_id", profile.id).is("revoked_at", null);
  await securityEvent(db, req, profile.id, "password_reset_completed", "success", "recovery_code");
  return json({ ok: true, sessions_revoked: true });
}
async function updateOwnProfile(req: Request, body: Record<string, unknown>, db: SupabaseClient, actor: Awaited<ReturnType<typeof getActor>>) {
  const patch: Record<string, unknown> = { updated_at: new Date().toISOString() };
  if (body.birth_date !== undefined) {
    const birth = requiredText(body.birth_date, "birth_date", 10, 10);
    if (!/^\d{4}-\d{2}-\d{2}$/.test(birth) || Number.isNaN(Date.parse(birth)) || Date.parse(birth) > Date.now()) {
      throw new HttpError(400, "invalid birth date");
    }
    patch.birth_date = birth;
  }
  let authUpdated = false;
  const authPatch: Record<string, string> = {};
  if (body.email !== undefined) authPatch.email = requiredText(body.email, "email", 3, 254).toLowerCase();
  if (body.phone_e164 !== undefined) authPatch.phone = requiredText(body.phone_e164, "phone_e164", 9, 16);
  if (authPatch.email && !EMAIL.test(authPatch.email)) throw new HttpError(400, "invalid email");
  if (authPatch.phone && !PHONE.test(authPatch.phone)) throw new HttpError(400, "invalid phone number");
  if (Object.keys(authPatch).length) {
    const response = await fetch(getUrl() + "/auth/v1/user", {
      method: "PUT",
      headers: { apikey: getApiKey("public"), Authorization: "Bearer " + actor.token, "Content-Type": "application/json" },
      body: JSON.stringify(authPatch),
    });
    if (!response.ok) throw new HttpError(400, "Auth rejected the contact update");
    authUpdated = true;
  }
  if (Object.keys(patch).length > 1) {
    const { error } = await db.from("profiles").update(patch).eq("id", actor.profile.id);
    if (error) throw new HttpError(500, "profile update failed");
  }
  const { data, error } = await db.from("profiles")
    .select("id,username,display_name,email,phone_e164,birth_date,email_verified_at,phone_verified_at,role,account_status")
    .eq("id", actor.profile.id).single();
  if (error) throw new HttpError(500, "profile reload failed");
  await securityEvent(db, req, actor.profile.id, "email_change_requested", "success", "account", { auth_contact_updated: authUpdated });
  return json({
    ok: true, email: data.email, phone_e164: data.phone_e164, birth_date: data.birth_date,
    email_verified: Boolean(data.email_verified_at), phone_verified: Boolean(data.phone_verified_at),
  });
}

async function confirmSignupEmail(req: Request, body: Record<string, unknown>, db: SupabaseClient) {
  const email = requiredText(body.email, "email", 3, 254).toLowerCase();
  const code = requiredText(body.code, "code", 6, 12);
  const auth = publicClient();
  const { data, error } = await auth.auth.verifyOtp({ email, token: code, type: "signup" });
  if (error || !data.user || !data.session) throw new HttpError(400, "signup verification code is invalid or expired");
  const { data: profile, error: profileError } = await db.from("profiles")
    .select("id,username,display_name,email,phone_e164,birth_date,role,account_status")
    .eq("id", data.user.id).maybeSingle();
  if (profileError || !profile || profile.account_status !== "active") throw new HttpError(403, "account profile is unavailable");
  await storeSession(
    db, req, data.session as SessionResult,
    optionalText(body.device_name, 80) || "Android device",
    optionalText(body.platform, 20) || "android",
  );
  await securityEvent(db, req, data.user.id, "sign_up", "success", "email", { email_verified: true });
  return json({
    token: data.session.access_token,
    refresh_token: data.session.refresh_token,
    expires_at: (data.session.expires_at || Math.floor(Date.now() / 1000) + data.session.expires_in) * 1000,
    user: safeUser(profile),
  });
}

async function emailVerificationRequest(body: Record<string, unknown>, actor: Awaited<ReturnType<typeof getActor>>, db: SupabaseClient, req: Request) {
  const email = (actor.user as any).new_email || actor.user.email;
  if (!email) throw new HttpError(400, "email is not configured on this account");
  const { error } = await publicClient().auth.resend({ type: "email_change", email });
  if (error) throw new HttpError(503, "email verification could not be sent");
  await securityEvent(db, req, actor.profile.id, "email_change_requested", "success", "email");
  return json({ ok: true });
}
async function emailVerificationConfirm(body: Record<string, unknown>, actor: Awaited<ReturnType<typeof getActor>>, db: SupabaseClient, req: Request) {
  const code = requiredText(body.code, "code", 6, 12);
  const email = (actor.user as any).new_email || actor.user.email;
  if (!email) throw new HttpError(400, "email is not configured on this account");
  const { error, data } = await publicClient().auth.verifyOtp({ email, token: code, type: "email_change" });
  if (error || !data.user) throw new HttpError(400, "email verification code is invalid or expired");
  await securityEvent(db, req, actor.profile.id, "email_changed", "success", "email");
  return json({ ok: true, email_verified: true });
}
async function sessions(req: Request, db: SupabaseClient, actor: Awaited<ReturnType<typeof getActor>>) {
  await recordSessionActivity(db, req, actor);
  const { data, error } = await db.from("user_sessions")
    .select("session_id,device_name,platform,created_at,last_seen_at,expires_at,revoked_at")
    .eq("user_id", actor.profile.id).order("last_seen_at", { ascending: false }).limit(50);
  if (error) throw new HttpError(500, "failed to load device sessions");
  return json({ sessions: (data || []).map(s => ({ ...s, current: s.session_id === actor.sessionId })) });
}
async function logout(req: Request, scope: "local" | "global" | "others", db: SupabaseClient, actor: Awaited<ReturnType<typeof getActor>>) {
  await signOutRest(actor.token, scope);
  const now = new Date().toISOString();
  let query = db.from("user_sessions").update({ revoked_at: now });
  if (scope === "local") query = query.eq("session_id", actor.sessionId);
  else if (scope === "global") query = query.eq("user_id", actor.profile.id);
  else query = query.eq("user_id", actor.profile.id).neq("session_id", actor.sessionId);
  const { error } = await query.is("revoked_at", null);
  if (error) throw new HttpError(500, "session registry update failed");
  await securityEvent(db, req, actor.profile.id, scope === "global" ? "sign_out_all" : "sign_out");
  return json({ ok: true, scope });
}
async function main(req: Request): Promise<Response> {
  if (req.method === "OPTIONS") return new Response("ok", { headers: HEADERS });
  const url = new URL(req.url);
  let db: SupabaseClient;
  try { db = adminClient(); }
  catch (e) { return json({ error: e instanceof HttpError ? e.message : "server configuration error" }, e instanceof HttpError ? e.status : 503); }

  try {
    if (req.method === "POST" && url.pathname === "/v1/register") return await register(req, await readJson(req), db);
    if (req.method === "POST" && url.pathname === "/v1/login") return await login(req, await readJson(req), db);
    if (req.method === "POST" && url.pathname === "/v1/refresh") return await refreshSession(req, await readJson(req), db);
    if (req.method === "POST" && url.pathname === "/v1/auth/google") return await googleSignIn(req, await readJson(req), db);
    if (req.method === "POST" && url.pathname === "/v1/email/verification/confirm-signup") return await confirmSignupEmail(req, await readJson(req), db);
    if (req.method === "POST" && url.pathname === "/v1/password/reset-request") return await requestPasswordReset(await readJson(req), db);
    if (req.method === "POST" && url.pathname === "/v1/password/reset") return await completePasswordReset(await readJson(req), db);
    if (req.method === "POST" && url.pathname === "/v1/recover") return await recoverAccount(req, await readJson(req), db);

    const actor = await getActor(req, db);
    if (req.method === "GET" && url.pathname === "/v1/me") {
      await recordSessionActivity(db, req, actor);
      let capabilities: string[] = [];
      if (actor.profile.role === "admin") {
        const { data: adminProfile, error: adminError } = await db.from("admin_profiles")
          .select("capabilities,active").eq("user_id", actor.profile.id).maybeSingle();
        if (adminError) throw new HttpError(503, "administrator capabilities could not be loaded");
        if (adminProfile?.active && Array.isArray(adminProfile.capabilities)) {
          capabilities = adminProfile.capabilities.filter((value: unknown): value is string =>
            typeof value === "string" && ["review_reports","manage_users","manage_groups"].includes(value));
        }
      } else if (actor.profile.role === "super_admin") {
        capabilities = ["review_reports","manage_users","manage_groups"];
      }
      return json({ ...safeUser(actor.profile), capabilities, email_verified: Boolean(actor.profile.email_verified_at), phone_verified: Boolean(actor.profile.phone_verified_at) });
    }
    if (req.method === "PUT" && url.pathname === "/v1/me/profile") return await updateOwnProfile(req, await readJson(req), db, actor);
    if (req.method === "POST" && url.pathname === "/v1/email/verification/request") return await emailVerificationRequest(await readJson(req), actor, db, req);
    if (req.method === "POST" && url.pathname === "/v1/email/verification/confirm") return await emailVerificationConfirm(await readJson(req), actor, db, req);
    if (req.method === "POST" && url.pathname === "/v1/recovery-code") return await generateRecoveryCode(req, await readJson(req), db, actor);
    if (req.method === "GET" && url.pathname === "/v1/sessions") return await sessions(req, db, actor);
    if (req.method === "POST" && url.pathname === "/v1/sessions/revoke-others") return await logout(req, "others", db, actor);
    if (req.method === "POST" && url.pathname === "/v1/logout") return await logout(req, "local", db, actor);
    if (req.method === "POST" && url.pathname === "/v1/logout-all") return await logout(req, "global", db, actor);

    const revoke = /^\/v1\/sessions\/([0-9a-f-]{32,36})$/.exec(url.pathname);
    if (req.method === "DELETE" && revoke) {
      const sessionId = revoke[1];
      if (sessionId === actor.sessionId) throw new HttpError(400, "use sign out to revoke the current device");
      const { error, count } = await db.from("user_sessions").update({ revoked_at: new Date().toISOString() }, { count: "exact" })
        .eq("user_id", actor.profile.id).eq("session_id", sessionId).is("revoked_at", null);
      if (error || !count) throw new HttpError(404, "session not found");
      await securityEvent(db, req, actor.profile.id, "session_revoked", "success", "account", { session_id: sessionId });
      return json({ ok: true });
    }
    return json({ error: "route not found" }, 404);
  } catch (error) {
    if (error instanceof HttpError) return json({ error: error.message }, error.status);
    return json({ error: "unexpected server error" }, 500);
  }
}
Deno.serve(main);
