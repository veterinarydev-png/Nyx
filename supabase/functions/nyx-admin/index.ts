import { createClient, type SupabaseClient } from "npm:@supabase/supabase-js@2.105.0";

const CORS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, apikey, content-type, x-client-info, x-request-id",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
  "Content-Type": "application/json; charset=utf-8",
  "Cache-Control": "no-store",
  "Vary": "Origin",
};
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
const CAPABILITIES = new Set(["review_reports", "manage_users", "manage_groups"]);
const MAX_BODY = 24576;

type Actor = {
  id: string; username: string; display_name: string;
  role: "admin" | "super_admin"; account_status: "active" | "suspended";
  capabilities?: string[]; aal?: string;
};
class HttpError extends Error {
  status: number;
  constructor(status: number, message: string) { super(message); this.status = status; }
}
const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: CORS });

function textValue(v: unknown, label: string, min = 1, max = 500): string {
  if (typeof v !== "string") throw new HttpError(400, label + " is required");
  const s = v.trim();
  if (s.length < min || s.length > max) throw new HttpError(400, "invalid " + label);
  return s;
}
function optionalText(v: unknown, max = 500): string | null {
  if (v === undefined || v === null || v === "") return null;
  if (typeof v !== "string" || v.trim().length > max) throw new HttpError(400, "invalid text value");
  return v.trim();
}
function idValue(v: unknown, label: string): string {
  const s = textValue(v, label, 36, 36);
  if (!UUID.test(s)) throw new HttpError(400, label + " must be a UUID");
  return s;
}
function numberValue(v: unknown, fallback: number, min: number, max: number): number {
  const n = Number(v ?? fallback);
  if (!Number.isInteger(n) || n < min || n > max) throw new HttpError(400, "invalid pagination value");
  return n;
}
function decodeJwtPayload(token: string): Record<string, unknown> {
  try {
    const part = token.split(".")[1].replace(/-/g, "+").replace(/_/g, "/");
    const decoded = atob(part.padEnd(Math.ceil(part.length / 4) * 4, "="));
    return JSON.parse(decoded);
  } catch { throw new HttpError(401, "invalid access token"); }
}
async function hash(value: string): Promise<string> {
  if (!value) return "";
  const bytes = new TextEncoder().encode(value);
  const digest = await crypto.subtle.digest("SHA-256", bytes);
  return [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, "0")).join("");
}
function adminClient(): SupabaseClient {
  const url = Deno.env.get("SUPABASE_URL");
  let key = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") || "";
  if (!key) {
    try {
      const parsed = JSON.parse(Deno.env.get("SUPABASE_SECRET_KEYS") || "{}");
      key = typeof parsed.default === "string" ? parsed.default : "";
    } catch { key = ""; }
  }
  if (!url || !key) throw new HttpError(503, "server-side Supabase credentials are unavailable");
  return createClient(url, key, { auth: { autoRefreshToken: false, persistSession: false, detectSessionInUrl: false } });
}
async function getActor(req: Request, db: SupabaseClient): Promise<Actor> {
  const match = /^Bearer\s+(.+)$/i.exec(req.headers.get("Authorization") || "");
  if (!match) throw new HttpError(401, "authentication required");
  const token = match[1];
  const claims = decodeJwtPayload(token);
  const { data, error } = await db.auth.getUser(token);
  if (error || !data.user) throw new HttpError(401, "invalid or expired session");
  const { data: p, error: pe } = await db.from("profiles")
    .select("id,username,display_name,role,account_status").eq("id", data.user.id).maybeSingle();
  if (pe || !p) throw new HttpError(403, "Nyx profile is not initialized");
  if (p.account_status !== "active") throw new HttpError(403, "account is suspended or inactive");
  if (p.role !== "admin" && p.role !== "super_admin") throw new HttpError(403, "administrator access required");
  const sessionId = typeof claims.session_id === "string" ? claims.session_id : "";
  if (!sessionId) throw new HttpError(401, "session id is missing");
  const { data: activeSession, error: sessionError } = await db.from("user_sessions")
    .select("session_id").eq("session_id", sessionId).eq("user_id", p.id)
    .is("revoked_at", null).gt("expires_at", new Date().toISOString()).maybeSingle();
  if (sessionError || !activeSession) throw new HttpError(401, "this administrator session is revoked or expired");
  const actor = { ...p, aal: typeof claims.aal === "string" ? claims.aal : "aal1" } as Actor;
  if (actor.role === "admin") {
    const { data: ap, error: ae } = await db.from("admin_profiles")
      .select("capabilities,active").eq("user_id", actor.id).maybeSingle();
    if (ae || !ap?.active) throw new HttpError(403, "administrator account is inactive");
    actor.capabilities = Array.isArray(ap.capabilities) ? ap.capabilities : [];
  }
  if (actor.aal !== "aal2") throw new HttpError(403, "administrator MFA (AAL2) is required");
  return actor;
}
function superOnly(actor: Actor) {
  if (actor.role !== "super_admin") throw new HttpError(403, "Super Admin permission required");
}
function capability(actor: Actor, cap: string) {
  if (actor.role === "super_admin") return;
  if (actor.role !== "admin" || !(actor.capabilities || []).includes(cap)) {
    throw new HttpError(403, "missing administrator capability: " + cap);
  }
}
async function auditAccess(
  db: SupabaseClient, req: Request, actor: Actor, action: string,
  resourceType: string, resourceId: string, reason: string, targetId: string | null = null,
  outcome: "success" | "failure" | "denied" = "success",
) {
  const forwarded = req.headers.get("x-forwarded-for")?.split(",")[0]?.trim() || "";
  const { error } = await db.from("admin_access_log").insert({
    actor_id: actor.id, actor_role: actor.role, action,
    resource_type: resourceType, resource_id: resourceId, target_user_id: targetId,
    reason, outcome, request_ip_hash: await hash(forwarded),
    user_agent_hash: await hash(req.headers.get("user-agent") || ""),
    request_id: req.headers.get("x-request-id") || crypto.randomUUID(),
  });
  if (error) throw new HttpError(500, "required access audit could not be saved");
}
async function auditMutation(db: SupabaseClient, actor: Actor, action: string, type: string, id: string, details: Record<string, unknown> = {}) {
  const { error } = await db.from("admin_audit").insert({
    actor_id: actor.id, action, entity_type: type, entity_id: id, details,
  });
  if (error) throw new HttpError(500, "required administrative audit could not be saved");
}
async function count(db: SupabaseClient, table: string, filter?: (q: any) => any): Promise<number> {
  let q = db.from(table).select("*", { count: "exact", head: true });
  if (filter) q = filter(q);
  const { count: n, error } = await q;
  if (error) throw new HttpError(500, "failed to count " + table);
  return n || 0;
}
async function overview(db: SupabaseClient) {
  const values = await Promise.all([
    count(db, "profiles"), count(db, "profiles", q => q.eq("account_status", "active")),
    count(db, "profiles", q => q.eq("account_status", "suspended")), count(db, "groups"),
    count(db, "messages"), count(db, "reports", q => q.eq("status", "open")),
    count(db, "profiles", q => q.eq("role", "admin")), count(db, "profiles", q => q.eq("role", "super_admin")),
    count(db, "user_sessions", q => q.is("revoked_at", null)),
  ]);
  return { users: values[0], active_users: values[1], suspended_users: values[2], groups: values[3],
    messages: values[4], open_reports: values[5], admins: values[6], super_admins: values[7],
    known_active_device_sessions: values[8] };
}
async function listUsers(db: SupabaseClient, actor: Actor, body: Record<string, unknown>) {
  const qtext = optionalText(body.query, 60);
  if (actor.role === "super_admin") {
    let q = db.from("profiles")
      .select("id,username,display_name,bio,birth_date,avatar_path,role,account_status,email,phone_e164,email_verified_at,phone_verified_at,created_at,updated_at")
      .order("created_at", { ascending: false }).limit(100);
    if (qtext) q = q.or("username.ilike.%" + qtext + "%,display_name.ilike.%" + qtext + "%,email.ilike.%" + qtext + "%");
    const { data, error } = await q;
    if (error) throw new HttpError(500, "failed to list users");
    return { users: data || [] };
  }
  capability(actor, "manage_users");
  let q = db.from("profiles").select("id,username,display_name,role,account_status,created_at")
    .eq("role", "user").order("created_at", { ascending: false }).limit(100);
  if (qtext) q = q.or("username.ilike.%" + qtext + "%,display_name.ilike.%" + qtext + "%");
  const { data, error } = await q;
  if (error) throw new HttpError(500, "failed to list users");
  return { users: data || [] };
}
async function userDetail(db: SupabaseClient, uid: string) {
  const [p, sessions, groups, events, auth, sent, made, against, conversations] = await Promise.all([
    db.from("profiles").select("*").eq("id", uid).maybeSingle(),
    db.from("user_sessions").select("session_id,device_name,platform,last_seen_at,created_at,expires_at,revoked_at,ip_hash,user_agent_hash").eq("user_id", uid).order("created_at", { ascending: false }).limit(100),
    db.from("group_members").select("group_id,role,joined_at,groups(id,name,description,owner_id,created_at)").eq("user_id", uid),
    db.from("account_security_events").select("id,event_type,outcome,ip_hash,user_agent_hash,provider,metadata,occurred_at").eq("user_id", uid).order("occurred_at", { ascending: false }).limit(100),
    db.auth.admin.getUserById(uid),
    count(db, "messages", q => q.eq("sender_id", uid)),
    count(db, "reports", q => q.eq("reporter_id", uid)),
    count(db, "reports", q => q.eq("target_user_id", uid)),
    count(db, "conversations", q => q.or("user_a.eq." + uid + ",user_b.eq." + uid)),
  ]);
  if (p.error || !p.data) throw new HttpError(p.data ? 500 : 404, "user profile not found");
  if (sessions.error || groups.error || events.error || auth.error) throw new HttpError(500, "failed to load user activity");
  const au = auth.data.user;
  return {
    profile: p.data,
    auth: au ? {
      id: au.id, email: au.email, phone: au.phone, created_at: au.created_at,
      last_sign_in_at: au.last_sign_in_at, email_confirmed_at: au.email_confirmed_at,
      phone_confirmed_at: au.phone_confirmed_at, banned_until: au.banned_until,
      app_metadata: au.app_metadata, user_metadata: au.user_metadata,
      identities: (au.identities || []).map(x => ({
        id: x.identity_id, provider: x.provider, created_at: x.created_at,
        last_sign_in_at: x.last_sign_in_at, identity_data: x.identity_data,
      })),
    } : null,
    sessions: sessions.data || [], groups: groups.data || [], security_events: events.data || [],
    activity: { sent_messages: sent, reports_made: made, reports_against: against, conversations },
    secrets_excluded: ["passwords","PINs","access_tokens","refresh_tokens","OTP_codes","recovery_codes","encryption_keys"],
  };
}
async function conversations(db: SupabaseClient, body: Record<string, unknown>) {
  const uid = body.user_id ? idValue(body.user_id, "user_id") : null;
  let q = db.from("conversations").select("id,user_a,user_b,status,requested_by,blocked_by,created_at")
    .order("created_at", { ascending: false }).limit(100);
  if (uid) q = q.or("user_a.eq." + uid + ",user_b.eq." + uid);
  const { data, error } = await q;
  if (error) throw new HttpError(500, "failed to list conversations");
  return { conversations: data || [] };
}
async function messages(db: SupabaseClient, body: Record<string, unknown>) {
  const cid = idValue(body.conversation_id, "conversation_id");
  const limit = numberValue(body.limit, 100, 1, 200);
  const offset = numberValue(body.offset, 0, 0, 100000);
  const { data, error } = await db.from("messages")
    .select("id,conv_id,sender_id,client_id,body,reply_preview,media_id,created_at,edited_at,deleted")
    .eq("conv_id", cid).order("created_at", { ascending: true }).range(offset, offset + limit - 1);
  if (error) throw new HttpError(500, "failed to load messages");
  return { messages: data || [], limit, offset };
}
async function groupDetail(db: SupabaseClient, gid: string) {
  const [g, members, msgs] = await Promise.all([
    db.from("groups").select("*").eq("id", gid).maybeSingle(),
    db.from("group_members").select("group_id,user_id,role,added_by,joined_at,profiles(id,username,display_name,role,account_status,email,phone_e164,birth_date)").eq("group_id", gid),
    db.from("group_messages").select("id,group_id,sender_id,client_id,body,media_id,created_at,deleted").eq("group_id", gid).order("created_at", { ascending: false }).limit(200),
  ]);
  if (g.error || members.error || msgs.error) throw new HttpError(500, "failed to load group");
  if (!g.data) throw new HttpError(404, "group not found");
  return { group: g.data, members: members.data || [], recent_messages: msgs.data || [] };
}
async function reportContext(db: SupabaseClient, reportId: string, superAdmin: boolean) {
  const { data: report, error } = await db.from("reports").select("*").eq("id", reportId).maybeSingle();
  if (error || !report) throw new HttpError(404, "report not found");
  let message: unknown = null;
  if (superAdmin && report.message_id) {
    const r = await db.from("messages").select("id,conv_id,sender_id,body,media_id,created_at,edited_at,deleted").eq("id", report.message_id).maybeSingle();
    if (r.error) throw new HttpError(500, "failed to load message");
    message = r.data;
  } else if (superAdmin && report.group_message_id) {
    const r = await db.from("group_messages").select("id,group_id,sender_id,body,media_id,created_at,deleted").eq("id", report.group_message_id).maybeSingle();
    if (r.error) throw new HttpError(500, "failed to load group message");
    message = r.data;
  }
  return { report, preserved_evidence: {
    kind: report.evidence_kind, body: report.evidence_body,
    sender_username: report.evidence_sender_username, media_id: report.evidence_media_id,
    captured_at: report.evidence_captured_at,
  }, current_message: message };
}
async function setStatus(db: SupabaseClient, actor: Actor, uid: string, status: string) {
  if (actor.role !== "super_admin") capability(actor, "manage_users");
  if (status !== "active" && status !== "suspended") throw new HttpError(400, "invalid account status");
  const { data: target, error: te } = await db.from("profiles").select("id,role").eq("id", uid).maybeSingle();
  if (te || !target) throw new HttpError(404, "user not found");
  if (actor.role !== "super_admin" && target.role !== "user") throw new HttpError(403, "regular admins can manage ordinary users only");
  const { error } = await db.from("profiles").update({ account_status: status, updated_at: new Date().toISOString() }).eq("id", uid);
  if (error) throw new HttpError(500, "failed to set account status");
  if (status === "suspended") {
    const { error: se } = await db.from("user_sessions").update({ revoked_at: new Date().toISOString() }).eq("user_id", uid).is("revoked_at", null);
    if (se) throw new HttpError(500, "account suspended but device session metadata update failed");
  }
  return { user_id: uid, account_status: status };
}
async function assignRole(db: SupabaseClient, actor: Actor, uid: string, role: string, caps: unknown) {
  superOnly(actor);
  if (!["user", "admin", "super_admin"].includes(role)) throw new HttpError(400, "invalid role");
  if (uid === actor.id && role !== "super_admin" && await count(db, "profiles", q => q.eq("role", "super_admin")) <= 1) {
    throw new HttpError(409, "cannot demote the last Super Admin");
  }
  const { data: target, error: te } = await db.from("profiles").select("id,role").eq("id", uid).maybeSingle();
  if (te || !target) throw new HttpError(404, "user not found");
  if (target.role === "super_admin" && role !== "super_admin") {
    const totalSuperAdmins = await count(db, "profiles", q => q.eq("role", "super_admin"));
    if (totalSuperAdmins <= 1) throw new HttpError(409, "cannot demote or remove the last Super Admin");
  }
  const { error } = await db.from("profiles").update({ role, updated_at: new Date().toISOString() }).eq("id", uid);
  if (error) throw new HttpError(500, "failed to update role");
  if (role === "admin") {
    const safeCaps = Array.isArray(caps) ? [...new Set(caps.filter(x => typeof x === "string" && CAPABILITIES.has(x)))] : [];
    const { error: ae } = await db.from("admin_profiles").upsert({
      user_id: uid, created_by: actor.id, capabilities: safeCaps, active: true,
    }, { onConflict: "user_id" });
    if (ae) throw new HttpError(500, "role assigned but capabilities could not be saved");
  } else {
    const { error: de } = await db.from("admin_profiles").delete().eq("user_id", uid);
    if (de) throw new HttpError(500, "role changed but admin profile could not be removed");
  }
  return { user_id: uid, role };
}
async function updateProfile(db: SupabaseClient, uid: string, body: Record<string, unknown>) {
  const patch: Record<string, unknown> = { updated_at: new Date().toISOString() };
  for (const key of ["username", "display_name", "bio", "birth_date", "avatar_path"]) {
    if (body[key] !== undefined) patch[key] = optionalText(body[key], key === "bio" ? 1000 : 120);
  }
  if (body.email !== undefined || body.phone_e164 !== undefined) {
    const authPatch: Record<string, unknown> = {};
    if (body.email !== undefined) authPatch.email = textValue(body.email, "email", 3, 254).toLowerCase();
    if (body.phone_e164 !== undefined) authPatch.phone = textValue(body.phone_e164, "phone_e164", 8, 16);
    const { error } = await db.auth.admin.updateUserById(uid, authPatch);
    if (error) throw new HttpError(400, "Auth rejected contact update");
  }
  if (Object.keys(patch).length > 1) {
    const { error } = await db.from("profiles").update(patch).eq("id", uid);
    if (error) throw new HttpError(400, "profile update failed");
  }
  const { data, error } = await db.from("profiles")
    .select("id,username,display_name,bio,birth_date,avatar_path,email,phone_e164,email_verified_at,phone_verified_at,role,account_status,updated_at")
    .eq("id", uid).single();
  if (error) throw new HttpError(500, "failed to reload profile");
  return data;
}
async function reportsList(db: SupabaseClient, body: Record<string, unknown>) {
  const status = optionalText(body.status, 20);
  let q = db.from("reports").select("*").order("created_at", { ascending: false }).limit(100);
  if (status) q = q.eq("status", status);
  const { data, error } = await q;
  if (error) throw new HttpError(500, "failed to list reports");
  const ids = [...new Set((data || []).flatMap(r => [r.reporter_id, r.target_user_id]).filter(Boolean))];
  const { data: profiles, error: profileError } = ids.length
    ? await db.from("profiles").select("id,username,display_name").in("id", ids)
    : { data: [], error: null };
  if (profileError) throw new HttpError(500, "failed to load report account names");
  const byId = new Map((profiles || []).map(p => [p.id, p]));
  return { reports: (data || []).map(r => ({
    ...r,
    reporter: byId.get(r.reporter_id)?.username || "",
    target_username: byId.get(r.target_user_id)?.username || "",
  })) };
}
async function resolveReport(db: SupabaseClient, actor: Actor, rid: string, body: Record<string, unknown>) {
  capability(actor, "review_reports");
  const status = textValue(body.status, "status", 1, 20);
  if (!["reviewing", "resolved", "dismissed"].includes(status)) throw new HttpError(400, "invalid report status");
  const { error } = await db.from("reports").update({
    status, resolution: optionalText(body.resolution, 2000) || "",
    reviewed_by: actor.id, reviewed_at: new Date().toISOString(),
  }).eq("id", rid);
  if (error) throw new HttpError(500, "failed to resolve report");
  return { report_id: rid, status };
}
async function adminsList(db: SupabaseClient) {
  const { data, error } = await db.from("profiles")
    .select("id,username,display_name,email,phone_e164,account_status,role,created_at,admin_profiles(capabilities,active,created_by,created_at)")
    .in("role", ["admin", "super_admin"]).order("created_at", { ascending: true });
  if (error) throw new HttpError(500, "failed to list admins");
  return { admins: (data || []).map(p => {
    const ap = Array.isArray(p.admin_profiles) ? p.admin_profiles[0] : p.admin_profiles;
    return { ...p, capabilities: ap?.capabilities || [], active: p.role === "super_admin" ? 1 : (ap?.active ? 1 : 0) };
  }) };
}
async function auditList(db: SupabaseClient, body: Record<string, unknown>) {
  const limit = numberValue(body.limit, 100, 1, 500);
  const [actions, reads] = await Promise.all([
    db.from("admin_audit").select("*").order("id", { ascending: false }).limit(limit),
    db.from("admin_access_log").select("*").order("id", { ascending: false }).limit(limit),
  ]);
  if (actions.error || reads.error) throw new HttpError(500, "failed to load audit records");
  return { admin_actions: actions.data || [], sensitive_accesses: reads.data || [] };
}
async function securityEvents(db: SupabaseClient, uid: string, body: Record<string, unknown>) {
  const limit = numberValue(body.limit, 100, 1, 500);
  const { data, error } = await db.from("account_security_events").select("*").eq("user_id", uid)
    .order("occurred_at", { ascending: false }).limit(limit);
  if (error) throw new HttpError(500, "failed to load security events");
  return { events: data || [] };
}

async function activeSessions(db: SupabaseClient, body: Record<string, unknown>) {
  const limit = numberValue(body.limit, 100, 1, 500);
  const qText = optionalText(body.query, 60);
  let query = db.from("user_sessions")
    .select("session_id,user_id,device_name,platform,created_at,last_seen_at,expires_at,revoked_at,profiles(username,display_name,role,account_status)")
    .is("revoked_at", null)
    .gt("expires_at", new Date().toISOString())
    .order("last_seen_at", { ascending: false })
    .limit(limit);
  if (body.user_id) query = query.eq("user_id", uuid(body.user_id, "user_id"));
  const { data, error } = await query;
  if (error) throw new HttpError(500, "failed to list active device sessions");
  const filtered = qText
    ? (data || []).filter((s: any) =>
        String(s.profiles?.username || "").toLowerCase().includes(qText.toLowerCase()) ||
        String(s.device_name || "").toLowerCase().includes(qText.toLowerCase()))
    : (data || []);
  return { sessions: filtered };
}

async function revokeDeviceSession(db: SupabaseClient, actor: Profile, sessionId: string) {
  const { data: session, error: readError } = await db.from("user_sessions")
    .select("session_id,user_id,device_name,platform").eq("session_id", sessionId).maybeSingle();
  if (readError || !session) throw new HttpError(404, "device session not found");
  const { data: target, error: targetError } = await db.from("profiles")
    .select("id,role").eq("id", session.user_id).maybeSingle();
  if (targetError || !target) throw new HttpError(404, "session owner not found");
  if (target.role === "super_admin" && target.id !== actor.id) {
    throw new HttpError(403, "a Super Admin cannot revoke another Super Admin's device session");
  }
  const { error } = await db.from("user_sessions")
    .update({ revoked_at: new Date().toISOString() }).eq("session_id", sessionId).is("revoked_at", null);
  if (error) throw new HttpError(500, "device session revocation failed");
  return { session_id: sessionId, user_id: session.user_id, revoked: true };
}

async function revokeAllUserSessions(db: SupabaseClient, actor: Profile, userId: string) {
  const { data: target, error: targetError } = await db.from("profiles").select("id,role")
    .eq("id", userId).maybeSingle();
  if (targetError || !target) throw new HttpError(404, "user not found");
  if (target.role === "super_admin" && target.id !== actor.id) {
    throw new HttpError(403, "a Super Admin cannot revoke another Super Admin's device sessions");
  }
  const { data, error } = await db.from("user_sessions")
    .update({ revoked_at: new Date().toISOString() }, { count: "exact" })
    .eq("user_id", userId).is("revoked_at", null).select("session_id");
  if (error) throw new HttpError(500, "device sessions could not be revoked");
  return { user_id: userId, revoked_count: (data || []).length };
}

async function invalidateRecoveryCode(db: SupabaseClient, userId: string) {
  const { data: target, error: targetError } = await db.from("profiles").select("id")
    .eq("id", userId).maybeSingle();
  if (targetError || !target) throw new HttpError(404, "user not found");
  const { data, error } = await db.from("account_recovery_credentials")
    .delete().eq("user_id", userId).select("user_id");
  if (error) throw new HttpError(500, "recovery credential could not be invalidated");
  return { user_id: userId, invalidated: (data || []).length > 0 };
}
async function parentLinks(db: SupabaseClient) {
  const [links, evidence] = await Promise.all([
    db.from("parent_links").select("*").order("created_at", { ascending: false }).limit(200),
    db.from("parent_link_evidence")
      .select("id,parent_link_id,uploaded_by,mime_type,size_bytes,document_kind,review_status,reviewed_by,reviewed_at,review_note,created_at")
      .order("created_at", { ascending: false }).limit(200),
  ]);
  if (links.error || evidence.error) throw new HttpError(500, "failed to load parent-link records");
  const ids = [...new Set((links.data || []).flatMap(x => [x.guardian_id, x.child_id]))];
  const { data: profiles, error: profileError } = ids.length
    ? await db.from("profiles").select("id,username,display_name").in("id", ids)
    : { data: [], error: null };
  if (profileError) throw new HttpError(500, "failed to load parent-link account names");
  const byId = new Map((profiles || []).map(p => [p.id, p]));
  return {
    links: (links.data || []).map(link => ({
      ...link,
      guardian_username: byId.get(link.guardian_id)?.username || "",
      child_username: byId.get(link.child_id)?.username || "",
    })),
    evidence: evidence.data || [],
  };
}
async function reviewEvidence(db: SupabaseClient, actor: Actor, eid: string, body: Record<string, unknown>) {
  superOnly(actor);
  const status = textValue(body.status, "status", 1, 20);
  if (status !== "accepted" && status !== "rejected") throw new HttpError(400, "invalid review status");
  const { data: row, error: re } = await db.from("parent_link_evidence")
    .select("id,parent_link_id").eq("id", eid).maybeSingle();
  if (re || !row) throw new HttpError(404, "evidence not found");
  const now = new Date().toISOString();
  const { error } = await db.from("parent_link_evidence").update({
    review_status: status, reviewed_by: actor.id, reviewed_at: now,
    review_note: optionalText(body.note, 1000) || "",
  }).eq("id", eid);
  if (error) throw new HttpError(500, "failed to update evidence");
  if (status === "accepted") {
    const { error: le } = await db.from("parent_links").update({ guardian_verified_at: now }).eq("id", row.parent_link_id);
    if (le) throw new HttpError(500, "evidence accepted but link verification update failed");
  }
  return { evidence_id: eid, parent_link_id: row.parent_link_id, review_status: status };
}
async function signMediaAsset(db: SupabaseClient, body: Record<string, unknown>) {
  const assetId = idValue(body.asset_id, "asset_id");
  const { data: asset, error: lookupError } = await db.from("media_assets")
    .select("id,object_key,mime_type,original_name,size_bytes")
    .eq("id", assetId).maybeSingle();
  if (lookupError || !asset) throw new HttpError(404, "media asset not found");
  if (asset.size_bytes > 26214400) throw new HttpError(413, "media asset exceeds the allowed size");
  const { data, error } = await db.storage.from("nyx-media").createSignedUrl(asset.object_key, 60);
  if (error || !data?.signedUrl) throw new HttpError(404, "private media object not found");
  return {
    signed_url: data.signedUrl,
    expires_in_seconds: 60,
    media_id: asset.id,
    mime_type: asset.mime_type,
    original_name: asset.original_name,
    size_bytes: asset.size_bytes,
  };
}

async function signMedia(db: SupabaseClient, body: Record<string, unknown>) {
  const bucket = textValue(body.bucket, "bucket", 1, 50);
  if (!["nyx-media", "nyx-private-evidence"].includes(bucket)) throw new HttpError(400, "unsupported storage bucket");
  const objectKey = textValue(body.object_key, "object_key", 1, 1024);
  const { data, error } = await db.storage.from(bucket).createSignedUrl(objectKey, 60);
  if (error || !data?.signedUrl) throw new HttpError(404, "private media not found");
  return { signed_url: data.signedUrl, expires_in_seconds: 60 };
}
async function updateFlag(db: SupabaseClient, body: Record<string, unknown>) {
  const key = textValue(body.key, "key", 1, 100);
  if (!/^[a-zA-Z0-9_.-]+$/.test(key) || /(secret|token|password|credential|private.?key)/i.test(key)) {
    throw new HttpError(400, "invalid setting key; secrets must use Edge Function Secrets");
  }
  if (body.value === undefined) throw new HttpError(400, "value is required");
  const { error } = await db.from("system_flags").upsert({ key, value: body.value, updated_at: new Date().toISOString() }, { onConflict: "key" });
  if (error) throw new HttpError(500, "failed to update setting");
  return { key, updated: true };
}
async function deleteGroup(db: SupabaseClient, gid: string) {
  const { data: media, error: me } = await db.from("media_assets").select("id,object_key")
    .eq("scope_type", "group").eq("scope_id", gid);
  if (me) throw new HttpError(500, "failed to inspect group media");
  const ids = (media || []).map(x => x.id);
  let retained = new Set<string>();
  if (ids.length) {
    const { data: refs, error: re } = await db.from("reports").select("evidence_media_id").in("evidence_media_id", ids);
    if (re) throw new HttpError(500, "failed to inspect report evidence");
    retained = new Set((refs || []).map(x => x.evidence_media_id).filter(Boolean));
    const remove = (media || []).filter(x => !retained.has(x.id));
    if (remove.length) {
      const { error: se } = await db.storage.from("nyx-media").remove(remove.map(x => x.object_key));
      if (se) throw new HttpError(500, "failed to delete group media");
      const { error: de } = await db.from("media_assets").delete().in("id", remove.map(x => x.id));
      if (de) throw new HttpError(500, "failed to delete group media metadata");
    }
  }
  const { error } = await db.from("groups").delete().eq("id", gid);
  if (error) throw new HttpError(500, "failed to delete group");
  return { group_id: gid, deleted: true, retained_evidence_assets: retained.size };
}


async function dashboardStats(db: SupabaseClient, actor: Actor) {
  capability(actor, "review_reports");
  const since = new Date(Date.now() - 24 * 60 * 60 * 1000).toISOString();
  const values = await Promise.all([
    count(db, "profiles"),
    count(db, "profiles", q => q.eq("account_status", "active")),
    count(db, "profiles", q => q.eq("account_status", "suspended")),
    count(db, "groups"),
    count(db, "messages"),
    count(db, "reports", q => q.eq("status", "open")),
    count(db, "profiles", q => q.eq("role", "admin")),
    count(db, "user_sessions", q => q.is("revoked_at", null).gt("expires_at", new Date().toISOString())),
    count(db, "device_tokens"),
    count(db, "profiles", q => q.gte("created_at", since)),
    count(db, "account_security_events", q => q.eq("event_type", "auth_failure").gte("occurred_at", since)),
  ]);
  return {
    users: values[0], active_users: values[1], suspended_users: values[2],
    groups: values[3], messages: values[4], open_reports: values[5], admins: values[6],
    active_sessions: values[7], registered_push_devices: values[8],
    new_users_24h: values[9], login_attempts_24h: values[10], role: actor.role,
  };
}

async function listGroupMessages(db: SupabaseClient, groupId: string) {
  const { data, error } = await db.from("group_messages")
    .select("id,group_id,sender_id,client_id,body,media_id,created_at,deleted")
    .eq("group_id", groupId).order("created_at", { ascending: false }).limit(200);
  if (error) throw new HttpError(500, "failed to load group messages");
  const ids = [...new Set((data || []).map(x => x.sender_id))];
  const { data: profiles, error: profileError } = ids.length
    ? await db.from("profiles").select("id,username,display_name").in("id", ids)
    : { data: [], error: null };
  if (profileError) throw new HttpError(500, "failed to load group message senders");
  const byId = new Map((profiles || []).map(p => [p.id, p]));
  return { messages: (data || []).map(m => ({
    ...m, sender_username: byId.get(m.sender_id)?.username || "",
    sender_display_name: byId.get(m.sender_id)?.display_name || "",
  })).reverse() };
}

async function listGroupMembers(db: SupabaseClient, groupId: string) {
  const { data, error } = await db.from("group_members")
    .select("group_id,user_id,role,added_by,joined_at,profiles(id,username,display_name,role,account_status)")
    .eq("group_id", groupId).order("joined_at", { ascending: true });
  if (error) throw new HttpError(500, "failed to load group members");
  return { members: data || [] };
}

async function createAdminInvitation(db: SupabaseClient, actor: Actor, body: Record<string, unknown>) {
  superOnly(actor);
  const username = textValue(body.username, "username", 3, 20);
  if (!/^[A-Za-z0-9_]{3,20}$/.test(username)) throw new HttpError(400, "username format is invalid");
  const email = textValue(body.email, "email", 3, 254).toLowerCase();
  if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) throw new HttpError(400, "valid admin email is required");
  const displayName = optionalText(body.display_name, 50) || username;
  const capabilities = Array.isArray(body.capabilities)
    ? [...new Set(body.capabilities.filter(x => typeof x === "string" && CAPABILITIES.has(x)))]
    : [];
  const { data: duplicate, error: duplicateError } = await db.from("profiles")
    .select("id").ilike("username", username).maybeSingle();
  if (duplicateError) throw new HttpError(500, "could not check admin username");
  if (duplicate) throw new HttpError(409, "username is already in use");
  const { data: invitation, error: inviteError } = await db.auth.admin.inviteUserByEmail(email, {
    data: { username, display_name: displayName },
  });
  if (inviteError || !invitation.user) {
    throw new HttpError(503, "admin invitation could not be sent; verify Auth SMTP and the email provider");
  }
  const uid = invitation.user.id;
  let { data: profile, error: profileError } = await db.from("profiles")
    .select("id").eq("id", uid).maybeSingle();
  if (profileError) throw new HttpError(500, "invited Auth user exists but Nyx profile lookup failed");
  if (!profile) {
    const { data: inserted, error: insertError } = await db.from("profiles").insert({
      id: uid, username, display_name: displayName, role: "user", account_status: "active",
      email,
    }).select("id").maybeSingle();
    if (insertError || !inserted) throw new HttpError(500, "invited user was created but the Nyx profile could not be initialized");
  }
  const { error: roleError } = await db.from("profiles")
    .update({ role: "admin", updated_at: new Date().toISOString() }).eq("id", uid);
  if (roleError) throw new HttpError(500, "invited user profile could not be assigned the admin role");
  const { error: adminError } = await db.from("admin_profiles").upsert({
    user_id: uid, created_by: actor.id, capabilities, active: false,
  }, { onConflict: "user_id" });
  if (adminError) throw new HttpError(500, "admin invitation exists but capabilities could not be saved");
  return { id: uid, username, email, role: "admin", active: false, invited: true, capabilities };
}

async function updateAdminAccount(db: SupabaseClient, actor: Actor, userId: string, body: Record<string, unknown>) {
  superOnly(actor);
  const { data: target, error: targetError } = await db.from("profiles")
    .select("id,role").eq("id", userId).maybeSingle();
  if (targetError || !target || target.role !== "admin") throw new HttpError(404, "ordinary admin account not found");
  const { data: authResult, error: authError } = await db.auth.admin.getUserById(userId);
  if (authError || !authResult.user) throw new HttpError(404, "Auth user not found");
  const capabilities = Array.isArray(body.capabilities)
    ? [...new Set(body.capabilities.filter(x => typeof x === "string" && CAPABILITIES.has(x)))]
    : [];
  const requestedActive = body.active === undefined ? true : body.active === true;
  const isVerified = Boolean(authResult.user.email_confirmed_at || authResult.user.phone_confirmed_at);
  if (requestedActive && !isVerified) throw new HttpError(409, "admin must verify an email or phone before activation");
  const { error } = await db.from("admin_profiles").upsert({
    user_id: userId, created_by: actor.id, capabilities, active: requestedActive,
  }, { onConflict: "user_id" });
  if (error) throw new HttpError(500, "admin capabilities could not be updated");
  if (!requestedActive) {
    const { error: revokeError } = await db.from("user_sessions")
      .update({ revoked_at: new Date().toISOString() }).eq("user_id", userId).is("revoked_at", null);
    if (revokeError) throw new HttpError(500, "admin disabled but sessions could not be revoked");
  }
  await auditMutation(db, actor, "update_admin_capabilities", "user", userId, { active: requestedActive, capabilities });
  return { id: userId, active: requestedActive, capabilities };
}

async function deleteAdminAccount(db: SupabaseClient, actor: Actor, userId: string) {
  superOnly(actor);
  const { data: target, error: targetError } = await db.from("profiles")
    .select("id,role").eq("id", userId).maybeSingle();
  if (targetError || !target || target.role !== "admin") throw new HttpError(404, "ordinary admin account not found");
  const { error: revokeError } = await db.from("user_sessions")
    .update({ revoked_at: new Date().toISOString() }).eq("user_id", userId).is("revoked_at", null);
  if (revokeError) throw new HttpError(500, "admin sessions could not be revoked");
  const { error: profileError } = await db.from("profiles")
    .update({ role: "user", updated_at: new Date().toISOString() }).eq("id", userId);
  if (profileError) throw new HttpError(500, "admin role could not be removed");
  const { error } = await db.from("admin_profiles").delete().eq("user_id", userId);
  if (error) throw new HttpError(500, "admin permissions could not be removed");
  await auditMutation(db, actor, "remove_admin_role", "user", userId);
  return { id: userId, role: "user", removed: true };
}

async function verifyParentLink(db: SupabaseClient, actor: Actor, linkId: string, body: Record<string, unknown>) {
  superOnly(actor);
  if (body.verified !== true) throw new HttpError(400, "verified must be true");
  const { data: link, error: lookupError } = await db.from("parent_links")
    .select("id,status,guardian_id,child_id").eq("id", linkId).maybeSingle();
  if (lookupError || !link) throw new HttpError(404, "parent link not found");
  if (link.status !== "active") throw new HttpError(409, "only an accepted parent link can be verified");
  const now = new Date().toISOString();
  const { error } = await db.from("parent_links")
    .update({ guardian_verified_at: now }).eq("id", linkId);
  if (error) throw new HttpError(500, "parent link verification failed");
  return { id: linkId, verified: true, guardian_verified_at: now };
}

function auditResource(action: string, body: Record<string, unknown>) {
  const mappings: Record<string, { type: string; field?: string; target?: boolean }> = {
    user_detail: { type: "user", field: "user_id", target: true },
    update_user: { type: "user", field: "user_id", target: true },
    set_user_status: { type: "user", field: "user_id", target: true },
    assign_role: { type: "user", field: "user_id", target: true },
    user_security_events: { type: "user_security_events", field: "user_id", target: true },
    revoke_user_sessions: { type: "user_sessions", field: "user_id", target: true },
    invalidate_recovery_code: { type: "recovery_credential", field: "user_id", target: true },
    revoke_session: { type: "session", field: "session_id" },
    list_conversations: { type: "conversations", field: "user_id", target: true },
    conversation_messages: { type: "conversation", field: "conversation_id" },
    group_detail: { type: "group", field: "group_id" },
    delete_group: { type: "group", field: "group_id" },
    report_context: { type: "report", field: "report_id" },
    resolve_report: { type: "report", field: "report_id" },
    review_parent_evidence: { type: "parent_link_evidence", field: "evidence_id" },
    signed_media: { type: "media", field: "object_key" },
    signed_media_asset: { type: "media_asset", field: "asset_id" },
    group_members: { type: "group_members", field: "group_id" },
    group_messages: { type: "group_messages", field: "group_id" },
    update_admin: { type: "admin", field: "user_id", target: true },
    delete_admin: { type: "admin", field: "user_id", target: true },
    verify_parent_link: { type: "parent_link", field: "link_id" },
    update_system_flag: { type: "system_flag", field: "key" },
  };
  const m = mappings[action];
  if (!m) {
    const type = action === "list_users" ? "users"
      : action === "list_groups" ? "groups"
      : action === "list_reports" ? "reports"
      : action === "parent_links" ? "parent_links"
      : action === "list_admins" ? "admins"
      : action === "read_audit" ? "audit"
      : action === "list_active_sessions" ? "sessions"
      : "system";
    return { type, id: String(body.query || "all"), target: null as string | null };
  }
  const raw = m.field ? body[m.field] : null;
  const id = raw === undefined || raw === null ? "all" : String(raw).slice(0, 1024);
  return { type: m.type, id, target: m.target && typeof raw === "string" && UUID.test(raw) ? raw : null };
}

async function main(req: Request): Promise<Response> {
  if (req.method === "OPTIONS") return new Response("ok", { headers: CORS });
  if (req.method !== "POST") return json({ error: "POST required" }, 405);
  if (Number(req.headers.get("content-length") || 0) > MAX_BODY) return json({ error: "request body too large" }, 413);
  let body: Record<string, unknown>;
  try {
    const raw = await req.text();
    if (new TextEncoder().encode(raw).length > MAX_BODY) return json({ error: "request body too large" }, 413);
    const parsed = raw ? JSON.parse(raw) : {};
    if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) throw new Error("object required");
    body = parsed;
  } catch { return json({ error: "invalid JSON body" }, 400); }

  let db: SupabaseClient;
  let actor: Actor;
  try {
    db = adminClient();
    actor = await getActor(req, db);
  } catch (e) {
    return json({ error: e instanceof HttpError ? e.message : "authentication failed" }, e instanceof HttpError ? e.status : 401);
  }

  const action = textValue(body.action, "action", 1, 60);
  const reason = textValue(body.reason, "reason", 8, 500);
  const earlyTarget = typeof body.user_id === "string" && UUID.test(body.user_id) ? body.user_id : null;
  const auditRef = auditResource(action, body);
  try {
    let result: unknown;
    switch (action) {
      case "overview":
        superOnly(actor); result = await overview(db); break;

      case "list_users":
        if (actor.role !== "super_admin") capability(actor, "manage_users");
        result = await listUsers(db, actor, body); break;

      case "user_detail": {
        superOnly(actor); const uid = idValue(body.user_id, "user_id");
        result = await userDetail(db, uid); break;
      }
      case "update_user": {
        superOnly(actor); const uid = idValue(body.user_id, "user_id");
        result = await updateProfile(db, uid, body);
        await auditMutation(db, actor, "update_user_profile", "user", uid,
          { changed_fields: ["username","display_name","bio","birth_date","avatar_path","email","phone_e164"].filter(k => body[k] !== undefined) });
        break;
      }
      case "set_user_status": {
        const uid = idValue(body.user_id, "user_id");
        result = await setStatus(db, actor, uid, textValue(body.status, "status", 1, 20));
        await auditMutation(db, actor, "set_user_status", "user", uid, { status: body.status });
        break;
      }
      case "assign_role": {
        superOnly(actor); const uid = idValue(body.user_id, "user_id");
        result = await assignRole(db, actor, uid, textValue(body.role, "role", 1, 20), body.capabilities);
        await auditMutation(db, actor, "assign_role", "user", uid, { role: body.role, capabilities: body.capabilities || [] });
        break;
      }
      case "list_conversations":
        superOnly(actor); result = await conversations(db, body); break;
      case "conversation_messages": {
        superOnly(actor); const cid = idValue(body.conversation_id, "conversation_id");
        result = await messages(db, body); break;
      }
      case "list_groups": {
        if (actor.role !== "super_admin") capability(actor, "manage_groups");
        const { data, error } = await db.from("groups").select("id,name,description,owner_id,created_at,updated_at")
          .order("created_at", { ascending: false }).limit(200);
        if (error) throw new HttpError(500, "failed to list groups");
        const groupIds = (data || []).map(g => g.id);
        const { data: members, error: memberError } = groupIds.length
          ? await db.from("group_members").select("group_id").in("group_id", groupIds)
          : { data: [], error: null };
        if (memberError) throw new HttpError(500, "failed to count group members");
        const counts = new Map<string, number>();
        for (const row of members || []) counts.set(row.group_id, (counts.get(row.group_id) || 0) + 1);
        result = { groups: (data || []).map(g => ({ ...g, member_count: counts.get(g.id) || 0 })) }; break;
      }
      case "group_detail": {
        superOnly(actor); result = await groupDetail(db, idValue(body.group_id, "group_id")); break;
      }
      case "delete_group": {
        if (actor.role !== "super_admin") capability(actor, "manage_groups");
        const gid = idValue(body.group_id, "group_id");
        result = await deleteGroup(db, gid);
        await auditMutation(db, actor, "delete_group", "group", gid);
        break;
      }
      case "list_reports":
        capability(actor, "review_reports"); result = await reportsList(db, body); break;
      case "report_context": {
        capability(actor, "review_reports");
        result = await reportContext(db, idValue(body.report_id, "report_id"), actor.role === "super_admin");
        break;
      }
      case "resolve_report": {
        capability(actor, "review_reports"); const rid = idValue(body.report_id, "report_id");
        result = await resolveReport(db, actor, rid, body);
        await auditMutation(db, actor, "resolve_report", "report", rid, { status: body.status });
        break;
      }
      case "stats":
        result = await dashboardStats(db, actor); break;
      case "group_members": {
        superOnly(actor);
        result = await listGroupMembers(db, idValue(body.group_id, "group_id"));
        break;
      }
      case "group_messages": {
        superOnly(actor);
        result = await listGroupMessages(db, idValue(body.group_id, "group_id"));
        break;
      }
      case "create_admin": {
        superOnly(actor);
        result = await createAdminInvitation(db, actor, body);
        await auditMutation(db, actor, "invite_admin", "user", String((result as any).id), { email: body.email });
        break;
      }
      case "update_admin": {
        superOnly(actor);
        const uid = idValue(body.user_id, "user_id");
        result = await updateAdminAccount(db, actor, uid, body);
        break;
      }
      case "delete_admin": {
        superOnly(actor);
        const uid = idValue(body.user_id, "user_id");
        result = await deleteAdminAccount(db, actor, uid);
        break;
      }
      case "verify_parent_link": {
        superOnly(actor);
        const linkId = idValue(body.link_id, "link_id");
        result = await verifyParentLink(db, actor, linkId, body);
        await auditMutation(db, actor, "verify_parent_link", "parent_link", linkId, { verified: true });
        break;
      }
      case "list_admins":
        superOnly(actor); result = await adminsList(db); break;
      case "read_audit":
        superOnly(actor); result = await auditList(db, body); break;
      case "user_security_events": {
        superOnly(actor); const uid = idValue(body.user_id, "user_id");
        result = await securityEvents(db, uid, body); break;
      }

      case "list_active_sessions":
        superOnly(actor); result = await activeSessions(db, body); break;
      case "revoke_session": {
        superOnly(actor); const sid = textValue(body.session_id, "session_id", 1, 128);
        result = await revokeDeviceSession(db, actor, sid);
        await auditMutation(db, actor, "revoke_device_session", "session", sid);
        break;
      }
      case "revoke_user_sessions": {
        superOnly(actor); const uid = idValue(body.user_id, "user_id");
        result = await revokeAllUserSessions(db, actor, uid);
        await auditMutation(db, actor, "revoke_user_sessions", "user", uid, { revoked_count: (result as any).revoked_count });
        break;
      }
      case "invalidate_recovery_code": {
        superOnly(actor); const uid = idValue(body.user_id, "user_id");
        result = await invalidateRecoveryCode(db, uid);
        await auditMutation(db, actor, "invalidate_recovery_code", "user", uid, { invalidated: (result as any).invalidated });
        break;
      }
      case "parent_links":
        superOnly(actor); result = await parentLinks(db); break;
      case "review_parent_evidence": {
        superOnly(actor); const eid = idValue(body.evidence_id, "evidence_id");
        result = await reviewEvidence(db, actor, eid, body);
        await auditMutation(db, actor, "review_parent_evidence", "parent_link_evidence", eid, { status: body.status });
        break;
      }
      case "signed_media":
        superOnly(actor); result = await signMedia(db, body); break;
      case "signed_media_asset":
        superOnly(actor); result = await signMediaAsset(db, body); break;
      case "update_system_flag":
        superOnly(actor); result = await updateFlag(db, body);
        await auditMutation(db, actor, "update_system_flag", "system_flag", String(body.key));
        break;
      default:
        throw new HttpError(400, "unknown admin action");
    }
    await auditAccess(db, req, actor, action, auditRef.type, auditRef.id, reason, auditRef.target, "success");
    return json({ ok: true, result, request_id: req.headers.get("x-request-id") || null });
  } catch (e) {
    const status = e instanceof HttpError ? e.status : 500;
    const message = e instanceof HttpError ? e.message : "unexpected server error";
    try {
      await auditAccess(db, req, actor, action, auditRef.type, auditRef.id, reason, auditRef.target, status === 403 ? "denied" : "failure");
    } catch { /* Do not return sensitive data when the access audit cannot be saved. */ }
    return json({ error: message }, status);
  }
}

Deno.serve(main);
