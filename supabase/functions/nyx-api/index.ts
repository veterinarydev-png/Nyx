import { createClient, type SupabaseClient } from "npm:@supabase/supabase-js@2.105.0";

const CORS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, apikey, content-type, x-client-info, x-file-name, x-request-id",
  "Access-Control-Allow-Methods": "GET, POST, PUT, DELETE, OPTIONS",
  "Content-Type": "application/json; charset=utf-8",
  "Cache-Control": "no-store",
  "Vary": "Origin",
};
const USERNAME = /^[A-Za-z0-9_]{3,20}$/;
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
const MAX_JSON = 400000;
const MAX_MEDIA = 25 * 1024 * 1024;
const MAX_GROUP_MEMBERS = 100;
const MAX_MESSAGE = 20000;
const EDIT_WINDOW_MS = 15 * 60 * 1000;
const MEDIA_TYPES = new Set([
  "image/jpeg", "image/png", "image/webp", "image/gif",
  "video/mp4", "video/webm", "audio/mpeg", "audio/mp4", "audio/ogg", "audio/webm",
  "application/pdf", "text/plain",
]);
type Actor = {
  id: string; username: string; display_name: string;
  role: "user" | "admin" | "super_admin";
  account_status: "active" | "suspended";
  token: string; sessionId: string;
};
class HttpError extends Error {
  status: number;
  constructor(status: number, message: string) { super(message); this.status = status; }
}
const json = (data: unknown, status = 200, extra: Record<string, string> = {}) =>
  new Response(JSON.stringify(data), { status, headers: { ...CORS, ...extra } });

function text(v: unknown, label: string, min = 0, max = 500): string {
  if (v === undefined || v === null) v = "";
  if (typeof v !== "string") throw new HttpError(400, "invalid " + label);
  const value = v.trim();
  if (value.length < min || value.length > max) throw new HttpError(400, "invalid " + label);
  return value;
}
function idValue(v: unknown, label: string): string {
  const value = text(v, label, 36, 36);
  if (!UUID.test(value)) throw new HttpError(400, "invalid " + label);
  return value;
}
function numberValue(v: unknown, fallback: number, min: number, max: number): number {
  const n = Number(v ?? fallback);
  if (!Number.isInteger(n) || n < min || n > max) throw new HttpError(400, "invalid pagination");
  return n;
}
function decodeJwt(token: string): Record<string, unknown> {
  try {
    const part = token.split(".")[1].replace(/-/g, "+").replace(/_/g, "/");
    return JSON.parse(atob(part.padEnd(Math.ceil(part.length / 4) * 4, "=")));
  } catch { throw new HttpError(401, "invalid access token"); }
}
function supabaseUrl(): string {
  const url = Deno.env.get("SUPABASE_URL");
  if (!url) throw new HttpError(503, "Supabase URL is not configured");
  return url.replace(/\/+$/, "");
}
function secretKey(): string {
  if (Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")) return Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;
  try {
    const value = JSON.parse(Deno.env.get("SUPABASE_SECRET_KEYS") || "{}");
    if (typeof value.default === "string") return value.default;
  } catch { /* no-op */ }
  throw new HttpError(503, "server-side database credentials are unavailable");
}

function publicApiKey(): string {
  if (Deno.env.get("SUPABASE_ANON_KEY")) return Deno.env.get("SUPABASE_ANON_KEY")!;
  try {
    const keys = JSON.parse(Deno.env.get("SUPABASE_PUBLISHABLE_KEYS") || "{}");
    if (typeof keys.default === "string") return keys.default;
  } catch { /* no-op */ }
  throw new HttpError(503, "Supabase publishable key is unavailable");
}

function isAuthRoute(path: string): boolean {
  return [
    "/v1/register", "/v1/login", "/v1/refresh", "/v1/auth/google",
    "/v1/password/reset-request", "/v1/password/reset", "/v1/recover",
    "/v1/email/verification/confirm-signup", "/v1/me", "/v1/me/profile", "/v1/email/verification/request",
    "/v1/email/verification/confirm", "/v1/recovery-code",
    "/v1/sessions", "/v1/sessions/revoke-others", "/v1/logout", "/v1/logout-all",
  ].includes(path) || /^\/v1\/sessions\/[0-9a-f-]{32,36}$/.test(path);
}

async function forwardAuth(req: Request, url: URL): Promise<Response> {
  const target = supabaseUrl() + "/functions/v1/nyx-auth" + url.pathname + url.search;
  const headers = new Headers(req.headers);
  headers.set("apikey", publicApiKey());
  headers.delete("host");
  headers.delete("content-length");
  const body = ["GET", "HEAD"].includes(req.method) ? undefined : await req.arrayBuffer();
  const upstream = await fetch(target, {
    method: req.method, headers, body, redirect: "manual",
  });
  const responseHeaders = new Headers(upstream.headers);
  responseHeaders.set("Cache-Control", "no-store");
  responseHeaders.set("Access-Control-Allow-Origin", "*");
  responseHeaders.set("Access-Control-Allow-Headers", "authorization, apikey, content-type, x-client-info, x-file-name, x-request-id");
  responseHeaders.set("Access-Control-Allow-Methods", "GET, POST, PUT, DELETE, OPTIONS");
  return new Response(upstream.body, { status: upstream.status, headers: responseHeaders });
}


function isAdminRoute(method: string, path: string, url: URL): boolean {
  return path === "/v1/admin" || path.startsWith("/v1/admin/") ||
    path === "/v1/admins" || /^\/v1\/admins\/[0-9a-f-]{36}$/.test(path) ||
    (method === "GET" && /^\/v1\/media\/[0-9a-f-]{36}$/.test(path) && url.searchParams.get("admin") === "1");
}

async function forwardAdmin(req: Request, url: URL): Promise<Response> {
  const method = req.method;
  const path = url.pathname;
  let payload: Record<string, unknown> = {};
  if (!["GET", "HEAD", "DELETE"].includes(method)) {
    try {
      const raw = await req.text();
      if (new TextEncoder().encode(raw).length > 24576) return json({ error: "request body too large" }, 413);
      if (raw.trim()) {
        const parsed = JSON.parse(raw);
        if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) throw new Error("object body required");
        payload = parsed;
      }
    } catch { return json({ error: "invalid JSON body" }, 400); }
  }

  let action = "";
  const body: Record<string, unknown> = { ...payload };
  let needsExplicitReason = false;
  let targetId: string | null = null;
  let match: RegExpExecArray | null = null;

  if (method === "GET" && path === "/v1/admin/stats") action = "stats";
  else if (method === "GET" && path === "/v1/admin/overview") action = "overview";
  else if (method === "GET" && path === "/v1/admin/reports") { action = "list_reports"; body.status = url.searchParams.get("status") || undefined; }
  else if (method === "GET" && path === "/v1/admin/users") { action = "list_users"; body.query = url.searchParams.get("q") || undefined; }
  else if (method === "GET" && path === "/v1/admin/groups") action = "list_groups";
  else if (method === "GET" && path === "/v1/admin/audit") action = "read_audit";
  else if (method === "GET" && path === "/v1/admin/admins") action = "list_admins";
  else if (method === "GET" && path === "/v1/admin/parent-links") action = "parent_links";
  else if (method === "GET" && path === "/v1/admin/sessions") {
    action = "list_active_sessions";
    body.query = url.searchParams.get("q") || undefined;
    body.limit = 250;
  }
  else if (method === "POST" && path === "/v1/admin/bootstrap") {
    return json({ error: "Supabase owner bootstrap is intentionally closed. Create and verify the owner Auth account, enroll MFA, then provision the first Super Admin through the controlled owner setup procedure." }, 409);
  }
  else if ((match = /^\/v1\/admin\/reports\/([0-9a-f-]{36})\/context$/.exec(path)) && method === "GET") {
    action = "report_context"; body.report_id = match[1]; needsExplicitReason = true;
  }
  else if ((match = /^\/v1\/admin\/reports\/([0-9a-f-]{36})\/resolve$/.exec(path)) && method === "POST") {
    action = "resolve_report"; body.report_id = match[1];
  }
  else if ((match = /^\/v1\/admin\/users\/([0-9a-f-]{36})\/status$/.exec(path)) && method === "PUT") {
    action = "set_user_status"; body.user_id = match[1];
  }
  else if ((match = /^\/v1\/admin\/users\/([0-9a-f-]{36})\/conversations$/.exec(path)) && method === "GET") {
    action = "list_conversations"; body.user_id = match[1]; needsExplicitReason = true;
  }
  else if ((match = /^\/v1\/admin\/users\/([0-9a-f-]{36})\/sessions$/.exec(path)) && method === "DELETE") {
    action = "revoke_user_sessions"; body.user_id = match[1];
  }
  else if ((match = /^\/v1\/admin\/users\/([0-9a-f-]{36})\/recovery$/.exec(path)) && method === "DELETE") {
    action = "invalidate_recovery_code"; body.user_id = match[1];
  }
  else if ((match = /^\/v1\/admin\/users\/([0-9a-f-]{36})$/.exec(path)) && method === "GET") {
    action = "user_detail"; body.user_id = match[1]; needsExplicitReason = true;
  }
  else if ((match = /^\/v1\/admin\/conversations\/([0-9a-f-]{36})\/messages$/.exec(path)) && method === "GET") {
    action = "conversation_messages"; body.conversation_id = match[1]; needsExplicitReason = true;
  }
  else if ((match = /^\/v1\/admin\/groups\/([0-9a-f-]{36})\/messages$/.exec(path)) && method === "GET") {
    action = "group_messages"; body.group_id = match[1]; needsExplicitReason = true;
  }
  else if ((match = /^\/v1\/admin\/groups\/([0-9a-f-]{36})\/members$/.exec(path)) && method === "GET") {
    action = "group_members"; body.group_id = match[1]; needsExplicitReason = true;
  }
  else if ((match = /^\/v1\/admin\/groups\/([0-9a-f-]{36})$/.exec(path)) && method === "DELETE") {
    action = "delete_group"; body.group_id = match[1];
  }
  else if (method === "GET" && /^\/v1\/media\/[0-9a-f-]{36}$/.test(path) && url.searchParams.get("admin") === "1") {
    action = "signed_media_asset";
    body.asset_id = path.split("/").pop();
    needsExplicitReason = true;
  }
  else if ((match = /^\/v1\/admin\/sessions\/([0-9a-f-]{32,36})$/.exec(path)) && method === "DELETE") {
    action = "revoke_session"; body.session_id = match[1];
  }
  else if ((match = /^\/v1\/admin\/parent-links\/([0-9a-f-]{36})\/verify$/.exec(path)) && method === "POST") {
    action = "verify_parent_link"; body.link_id = match[1];
  }
  else if (method === "POST" && path === "/v1/admins") action = "create_admin";
  else if ((match = /^\/v1\/admins\/([0-9a-f-]{36})$/.exec(path)) && method === "PUT") {
    action = "update_admin"; body.user_id = match[1];
  }
  else if ((match = /^\/v1\/admins\/([0-9a-f-]{36})$/.exec(path)) && method === "DELETE") {
    action = "delete_admin"; body.user_id = match[1];
  }
  else return json({ error: "admin route not found" }, 404);

  const reasonFromRequest = typeof payload.reason === "string" ? payload.reason : (url.searchParams.get("reason") || "");
  if (needsExplicitReason && reasonFromRequest.trim().length < 8) {
    return json({ error: "اكتب سبب الاطلاع في خانة سبب مراجعة البيانات الحساسة أولًا." }, 400);
  }
  const routineReasons: Record<string, string> = {
    stats: "Routine review of the Nyx administration dashboard.",
    overview: "Review of system overview from the Super Admin security console.",
    list_reports: "Review of reports submitted to Nyx moderation.",
    list_users: "Routine account management from the Nyx admin console.",
    list_groups: "Routine group management from the Nyx admin console.",
    read_audit: "Review of the Nyx administrative audit trail.",
    list_admins: "Review of administrator roles and assigned capabilities.",
    parent_links: "Review of pending guardian verification records.",
    list_active_sessions: "Review of active device sessions in the Super Admin security console.",
    resolve_report: "Moderation decision on a submitted Nyx report.",
    set_user_status: "Account status management under Nyx moderation policy.",
    delete_group: "Group management action requested from the Nyx admin console.",
    create_admin: "Super Admin initiated a new administrator invitation.",
    update_admin: "Super Admin updated administrator capabilities or status.",
    delete_admin: "Super Admin removed an ordinary administrator role.",
    verify_parent_link: "Super Admin recorded the result of reviewing guardian verification documents.",
    revoke_session: "Super Admin revoked a selected device session.",
    revoke_user_sessions: "Super Admin revoked all device sessions for the selected account.",
    invalidate_recovery_code: "Super Admin invalidated the selected account recovery credential.",
  };
  body.action = action;
  body.reason = reasonFromRequest.trim() || routineReasons[action] || "Nyx administrator operation requested from the admin console.";

  const headers = new Headers();
  const authorization = req.headers.get("Authorization");
  if (authorization) headers.set("Authorization", authorization);
  headers.set("apikey", publicApiKey());
  headers.set("Content-Type", "application/json");
  headers.set("Accept", "application/json");
  const requestId = req.headers.get("x-request-id");
  if (requestId) headers.set("x-request-id", requestId);

  let upstream: Response;
  try {
    upstream = await fetch(supabaseUrl() + "/functions/v1/nyx-admin", {
      method: "POST", headers, body: JSON.stringify(body), redirect: "manual",
    });
  } catch {
    return json({ error: "admin backend is temporarily unavailable" }, 503);
  }
  const rawResponse = await upstream.text();
  let envelope: any = {};
  try { envelope = rawResponse ? JSON.parse(rawResponse) : {}; }
  catch { return json({ error: "invalid admin backend response" }, 502); }
  if (!upstream.ok) return json(envelope, upstream.status);
  const result = envelope.result || {};

  if (action === "read_audit") {
    const actionRows = (result.admin_actions || []).map((e: any) => ({
      action: e.action, entity_type: e.entity_type, entity_id: e.entity_id,
      actor_id: e.actor_id, created_at: e.created_at, details: e.details,
    }));
    const accessRows = (result.sensitive_accesses || []).map((e: any) => ({
      action: e.action, entity_type: e.resource_type, entity_id: e.resource_id,
      actor_id: e.actor_id, created_at: e.created_at, reason: e.reason,
    }));
    return json({ events: [...actionRows, ...accessRows].sort((a: any, b: any) =>
      String(b.created_at || "").localeCompare(String(a.created_at || ""))) });
  }
  if (action === "report_context") {
    const evidence = result.preserved_evidence || {};
    const message = result.current_message || {};
    return json({
      report: result.report || {},
      context: {
        sender_username: evidence.sender_username || message.sender_username || "",
        body: evidence.body || message.body || "",
        media_id: evidence.media_id || message.media_id || "",
        captured_at: evidence.captured_at || null,
      },
    });
  }
  if (action === "list_active_sessions") {
    return json({ sessions: (result.sessions || []).map((s: any) => ({
      ...s, username: s.profiles?.username || "", display_name: s.profiles?.display_name || "",
    })) });
  }
  if (action === "revoke_user_sessions") {
    return json({ revoked: result.revoked_count || 0, user_id: result.user_id });
  }
  if (action === "signed_media_asset") {
    const signedUrl = String(result.signed_url || "");
    if (!signedUrl.startsWith(supabaseUrl() + "/storage/")) return json({ error: "invalid signed media location" }, 502);
    let media: Response;
    try { media = await fetch(signedUrl, { redirect: "error" }); }
    catch { return json({ error: "private media service is unavailable" }, 502); }
    if (!media.ok) return json({ error: "private media object could not be opened" }, 502);
    const contentLength = Number(media.headers.get("content-length") || result.size_bytes || 0);
    if (contentLength > 25 * 1024 * 1024) return json({ error: "media asset exceeds the allowed size" }, 413);
    const fileName = String(result.original_name || "nyx-media").replace(/[\\r\\n"\\\\]/g, "_").slice(0, 180);
    return new Response(media.body, {
      status: 200,
      headers: {
        "Content-Type": String(result.mime_type || media.headers.get("content-type") || "application/octet-stream"),
        "Content-Disposition": "inline; filename=\"" + fileName + "\"",
        "Cache-Control": "private, no-store",
        "X-Content-Type-Options": "nosniff",
      },
    });
  }
  return json(result);
}

function dbClient(): SupabaseClient {
  return createClient(supabaseUrl(), secretKey(), {
    auth: { autoRefreshToken: false, persistSession: false, detectSessionInUrl: false },
  });
}
async function readJson(req: Request, maxBytes = MAX_JSON) {
  if (Number(req.headers.get("content-length") || 0) > maxBytes) throw new HttpError(413, "request body too large");
  const raw = await req.text();
  if (new TextEncoder().encode(raw).length > maxBytes) throw new HttpError(413, "request body too large");
  try {
    const value = raw ? JSON.parse(raw) : {};
    if (!value || typeof value !== "object" || Array.isArray(value)) throw new Error("object required");
    return value as Record<string, unknown>;
  } catch { throw new HttpError(400, "invalid JSON body"); }
}
async function getActor(req: Request, db: SupabaseClient): Promise<Actor> {
  const m = /^Bearer\s+(.+)$/i.exec(req.headers.get("Authorization") || "");
  if (!m) throw new HttpError(401, "login required");
  const token = m[1];
  const claims = decodeJwt(token);
  const { data, error } = await db.auth.getUser(token);
  if (error || !data.user) throw new HttpError(401, "invalid or expired session");
  const sessionId = typeof claims.session_id === "string" ? claims.session_id : "";
  if (!sessionId) throw new HttpError(401, "session id is missing");
  const { data: profile, error: pe } = await db.from("profiles")
    .select("id,username,display_name,role,account_status").eq("id", data.user.id).maybeSingle();
  if (pe || !profile) throw new HttpError(403, "Nyx account profile is unavailable");
  if (profile.account_status !== "active") throw new HttpError(403, "account is suspended");
  const { data: session, error: se } = await db.from("user_sessions").select("session_id")
    .eq("user_id", profile.id).eq("session_id", sessionId).is("revoked_at", null)
    .gt("expires_at", new Date().toISOString()).maybeSingle();
  if (se || !session) throw new HttpError(401, "device session has been revoked or expired");
  await db.from("user_sessions").update({ last_seen_at: new Date().toISOString() })
    .eq("user_id", profile.id).eq("session_id", sessionId).is("revoked_at", null);
  return { ...profile, token, sessionId } as Actor;
}
async function emitEvent(db: SupabaseClient, userId: string, type: string, payload: unknown) {
  const { error } = await db.from("events").insert({ user_id: userId, type, payload });
  if (error) throw new HttpError(500, "sync event could not be saved");
}
async function emitConversation(db: SupabaseClient, conv: any, a: any, b: any) {
  const statusFor = (userId: string) => conv.status === "blocked" && conv.blocked_by !== userId ? "rejected" : conv.status;
  await Promise.all([
    emitEvent(db, a.id, "conv", {
      id: conv.id, status: statusFor(a.id), requested_by_me: conv.requested_by === a.id,
      peer_username: b.username, peer_name: b.display_name,
    }),
    emitEvent(db, b.id, "conv", {
      id: conv.id, status: statusFor(b.id), requested_by_me: conv.requested_by === b.id,
      peer_username: a.username, peer_name: a.display_name,
    }),
  ]);
}
async function emitMessage(db: SupabaseClient, message: any, recipients: string[], now: number) {
  await Promise.all(recipients.map(userId => emitEvent(db, userId, "msg", {
    id: message.id, conv_id: message.conv_id, from_me: message.sender_id === userId,
    client_id: message.client_id, body: message.body, reply_preview: message.reply_preview ?? null,
    created_at: now, edited_at: message.edited_at ? now : 0,
    deleted: Boolean(message.deleted), media_id: message.media_id ?? null,
  })));
}
async function peerProfile(db: SupabaseClient, userId: string) {
  const { data, error } = await db.from("profiles").select("id,username,display_name,account_status")
    .eq("id", userId).maybeSingle();
  if (error || !data || data.account_status !== "active") throw new HttpError(404, "user not found");
  return data;
}
async function loadConversation(db: SupabaseClient, convId: string, userId: string) {
  const { data, error } = await db.from("conversations").select("*").eq("id", convId).maybeSingle();
  if (error || !data || (data.user_a !== userId && data.user_b !== userId)) throw new HttpError(404, "chat not found");
  return data;
}
async function activeConversation(db: SupabaseClient, convId: string, userId: string) {
  const conv = await loadConversation(db, convId, userId);
  if (conv.status !== "active") throw new HttpError(403, "chat is not active");
  return conv;
}
async function groupMember(db: SupabaseClient, groupId: string, userId: string) {
  const { data, error } = await db.from("group_members").select("role").eq("group_id", groupId).eq("user_id", userId).maybeSingle();
  if (error || !data) throw new HttpError(403, "group membership required");
  return data.role as string;
}
async function groupAdmin(db: SupabaseClient, groupId: string, userId: string) {
  const role = await groupMember(db, groupId, userId);
  if (role !== "owner" && role !== "admin") throw new HttpError(403, "group administrator access required");
  return role;
}
async function validateScope(db: SupabaseClient, actor: Actor, scopeType: string, scopeId: string) {
  if (scopeType === "direct") await activeConversation(db, scopeId, actor.id);
  else if (scopeType === "group") await groupMember(db, scopeId, actor.id);
  else throw new HttpError(400, "invalid media scope");
}

async function userLookup(url: URL, db: SupabaseClient) {
  const username = text(url.searchParams.get("username"), "username", 3, 20);
  if (!USERNAME.test(username)) throw new HttpError(400, "invalid username");
  const { data, error } = await db.from("profiles").select("id,username,display_name")
    .ilike("username", username).maybeSingle();
  if (error) throw new HttpError(500, "user lookup failed");
  if (!data) throw new HttpError(404, "user not found");
  return json({ username: data.username, display_name: data.display_name });
}
async function syncEvents(url: URL, db: SupabaseClient, actor: Actor) {
  const cursor = Math.max(0, Number(url.searchParams.get("cursor") || 0) || 0);
  const { data, error } = await db.from("events").select("id,type,payload")
    .eq("user_id", actor.id).gt("id", cursor).order("id", { ascending: true }).limit(100);
  if (error) throw new HttpError(500, "sync failed");
  const rows = data || [];
  return json({ events: rows.map(row => ({ id: row.id, type: row.type, data: row.payload })), more: rows.length === 100 });
}
async function createRequest(req: Request, db: SupabaseClient, actor: Actor) {
  const body = await readJson(req);
  const username = text(body.username, "username", 3, 20);
  if (!USERNAME.test(username)) throw new HttpError(400, "invalid username");
  const { data: target, error: targetError } = await db.from("profiles")
    .select("id,username,display_name,account_status").ilike("username", username).maybeSingle();
  if (targetError) throw new HttpError(500, "user lookup failed");
  if (!target || target.account_status !== "active") throw new HttpError(404, "user not found");
  if (target.id === actor.id) throw new HttpError(400, "you cannot chat with yourself");
  const pair = actor.id < target.id ? [actor.id, target.id] : [target.id, actor.id];
  const { data: existing, error } = await db.from("conversations").select("*")
    .eq("user_a", pair[0]).eq("user_b", pair[1]).maybeSingle();
  if (error) throw new HttpError(500, "conversation lookup failed");
  if (existing) {
    if (existing.status === "rejected" || existing.status === "blocked") throw new HttpError(403, "not available");
    if (existing.status === "pending" && existing.requested_by !== actor.id) {
      const { data: updated, error: updateError } = await db.from("conversations")
        .update({ status: "active" }).eq("id", existing.id).eq("status", "pending").select("*").single();
      if (updateError) throw new HttpError(409, "conversation was already answered");
      await emitConversation(db, updated, await peerProfile(db, pair[0]), await peerProfile(db, pair[1]));
      return json({ id: updated.id, status: updated.status });
    }
    return json({ id: existing.id, status: existing.status });
  }
  const { count, error: pendingError } = await db.from("conversations")
    .select("id", { count: "exact", head: true }).eq("requested_by", actor.id).eq("status", "pending");
  if (pendingError) throw new HttpError(500, "pending request count failed");
  if ((count || 0) >= 50) throw new HttpError(429, "too many pending requests");
  const { data: conv, error: createError } = await db.from("conversations").insert({
    user_a: pair[0], user_b: pair[1], status: "pending", requested_by: actor.id,
  }).select("*").single();
  if (createError) {
    if (createError.code === "23505") throw new HttpError(409, "conversation already exists");
    throw new HttpError(500, "conversation could not be created");
  }
  await emitConversation(db, conv, await peerProfile(db, pair[0]), await peerProfile(db, pair[1]));
  return json({ id: conv.id, status: conv.status }, 201);
}
async function respondRequest(req: Request, db: SupabaseClient, actor: Actor, convId: string) {
  const body = await readJson(req);
  const action = text(body.action, "action", 1, 12);
  const conv = await loadConversation(db, convId, actor.id);
  const incoming = conv.status === "pending" && conv.requested_by !== actor.id;
  let nextStatus: string, blockedBy = conv.blocked_by;
  if (action === "accept" && incoming) nextStatus = "active";
  else if (action === "reject" && incoming) nextStatus = "rejected";
  else if (action === "block" && ["pending", "active"].includes(conv.status)) { nextStatus = "blocked"; blockedBy = actor.id; }
  else throw new HttpError(400, "action not allowed");
  const { data: updated, error } = await db.from("conversations")
    .update({ status: nextStatus, blocked_by: blockedBy }).eq("id", convId).eq("status", conv.status).select("*").maybeSingle();
  if (error || !updated) throw new HttpError(409, "conversation changed; retry");
  await emitConversation(db, updated, await peerProfile(db, updated.user_a), await peerProfile(db, updated.user_b));
  return json({ id: updated.id, status: updated.status });
}
async function sendMessage(req: Request, db: SupabaseClient, actor: Actor) {
  const body = await readJson(req);
  const convId = idValue(body.conv_id, "conv_id");
  const clientId = text(body.client_id, "client_id", 8, 64);
  const content = typeof body.body === "string" ? body.body : "";
  const mediaId = body.media_id ? idValue(body.media_id, "media_id") : null;
  const reply = body.reply_preview == null ? null : text(body.reply_preview, "reply_preview", 0, 200);
  if ((!content.trim() && !mediaId) || content.length > MAX_MESSAGE) throw new HttpError(400, "invalid message");
  const conv = await activeConversation(db, convId, actor.id);
  if (mediaId) {
    const { data: media, error } = await db.from("media_assets").select("id")
      .eq("id", mediaId).eq("owner_id", actor.id).eq("scope_type", "direct").eq("scope_id", convId).maybeSingle();
    if (error || !media) throw new HttpError(403, "media is not available for this chat");
  }
  const { data: existing, error: existingError } = await db.from("messages")
    .select("id,created_at").eq("sender_id", actor.id).eq("client_id", clientId).maybeSingle();
  if (existingError) throw new HttpError(500, "message retry lookup failed");
  if (existing) return json({ id: existing.id, created_at: Date.parse(existing.created_at) });
  const { data: msg, error } = await db.from("messages").insert({
    conv_id: convId, sender_id: actor.id, client_id: clientId, body: content,
    reply_preview: reply, media_id: mediaId,
  }).select("*").single();
  if (error) throw new HttpError(500, "message could not be sent");
  const now = Date.parse(msg.created_at);
  await emitMessage(db, msg, [conv.user_a, conv.user_b], now);
  return json({ id: msg.id, created_at: now }, 201);
}
async function editMessage(req: Request, db: SupabaseClient, actor: Actor, messageId: string) {
  const body = await readJson(req);
  const content = typeof body.body === "string" ? body.body : "";
  if (!content.trim() || content.length > MAX_MESSAGE) throw new HttpError(400, "invalid message");
  const { data: msg, error } = await db.from("messages")
    .select("id,conv_id,sender_id,body,reply_preview,media_id,created_at,edited_at,deleted")
    .eq("id", messageId).maybeSingle();
  if (error || !msg || msg.sender_id !== actor.id) throw new HttpError(404, "message not found");
  const conv = await activeConversation(db, msg.conv_id, actor.id);
  if (Date.now() - Date.parse(msg.created_at) > EDIT_WINDOW_MS) throw new HttpError(403, "edit window has passed");
  const { data: updated, error: updateError } = await db.from("messages")
    .update({ body: content, edited_at: new Date().toISOString() }).eq("id", messageId).select("*").single();
  if (updateError) throw new HttpError(500, "message edit failed");
  await emitMessage(db, { ...updated, edited_at: true }, [conv.user_a, conv.user_b], Date.parse(updated.edited_at));
  return json({ id: updated.id, edited_at: Date.parse(updated.edited_at) });
}
async function deleteMessage(db: SupabaseClient, actor: Actor, messageId: string) {
  const { data: msg, error } = await db.from("messages").select("*").eq("id", messageId).maybeSingle();
  if (error || !msg || msg.sender_id !== actor.id) throw new HttpError(404, "message not found");
  const conv = await activeConversation(db, msg.conv_id, actor.id);
  if (Date.now() - Date.parse(msg.created_at) > EDIT_WINDOW_MS) throw new HttpError(403, "delete window has passed");
  const { data: updated, error: updateError } = await db.from("messages")
    .update({ body: "", reply_preview: null, deleted: true }).eq("id", messageId).select("*").single();
  if (updateError) throw new HttpError(500, "message delete failed");
  await emitMessage(db, { ...updated, body: "", deleted: true }, [conv.user_a, conv.user_b], Date.now());
  return json({ id: msg.id, deleted: true });
}

async function groupList(db: SupabaseClient, actor: Actor) {
  const { data, error } = await db.from("group_members")
    .select("role,joined_at,groups(id,name,description,owner_id,created_at,updated_at)")
    .eq("user_id", actor.id).order("joined_at", { ascending: false });
  if (error) throw new HttpError(500, "group list failed");
  return json({ groups: (data || []).map(row => ({ ...row.groups, member_role: row.role, joined_at: row.joined_at })) });
}
async function groupCreate(req: Request, db: SupabaseClient, actor: Actor) {
  const body = await readJson(req);
  const name = text(body.name, "group name", 1, 80);
  const description = text(body.description, "group description", 0, 1000);
  const { data: group, error } = await db.from("groups").insert({ name, description, owner_id: actor.id }).select("*").single();
  if (error) throw new HttpError(500, "group could not be created");
  const { error: memberError } = await db.from("group_members").insert({
    group_id: group.id, user_id: actor.id, role: "owner", added_by: actor.id,
  });
  if (memberError) {
    await db.from("groups").delete().eq("id", group.id);
    throw new HttpError(500, "group owner membership could not be created");
  }
  await emitEvent(db, actor.id, "group", { id: group.id, action: "created", name: group.name });
  return json({ group }, 201);
}
async function groupMembersList(db: SupabaseClient, actor: Actor, groupId: string) {
  await groupMember(db, groupId, actor.id);
  const { data, error } = await db.from("group_members")
    .select("user_id,role,joined_at,profiles(id,username,display_name)")
    .eq("group_id", groupId).order("joined_at", { ascending: true });
  if (error) throw new HttpError(500, "group members could not be loaded");
  return json({ members: (data || []).map(x => ({ ...x.profiles, role: x.role, joined_at: x.joined_at })) });
}
async function groupMemberAction(req: Request, db: SupabaseClient, actor: Actor, groupId: string) {
  const body = await readJson(req);
  const targetId = idValue(body.user_id, "user_id");
  const action = text(body.action || "add", "action", 1, 10);
  const role = await groupAdmin(db, groupId, actor.id);
  if (action === "add") {
    const { count, error } = await db.from("group_members").select("user_id", { count: "exact", head: true }).eq("group_id", groupId);
    if (error) throw new HttpError(500, "group member count failed");
    if ((count || 0) >= MAX_GROUP_MEMBERS) throw new HttpError(409, "group is full");
    if (role !== "owner" && body.role === "admin") throw new HttpError(403, "only owner can appoint group admins");
    await peerProfile(db, targetId);
    const { error: addError } = await db.from("group_members").insert({
      group_id: groupId, user_id: targetId, role: body.role === "admin" ? "admin" : "member", added_by: actor.id,
    });
    if (addError) throw new HttpError(addError.code === "23505" ? 409 : 500, "member could not be added");
    await emitEvent(db, targetId, "group", { id: groupId, action: "added" });
    return json({ ok: true });
  }
  if (["remove", "promote", "demote"].includes(action)) {
    if (targetId === actor.id && action === "remove") throw new HttpError(400, "use leave group to leave");
    const { data: target, error } = await db.from("group_members").select("role").eq("group_id", groupId).eq("user_id", targetId).maybeSingle();
    if (error || !target) throw new HttpError(404, "member not found");
    if (target.role === "owner") throw new HttpError(403, "group owner cannot be changed here");
    if (role !== "owner" && target.role === "admin") throw new HttpError(403, "only owner can manage group admins");
    if (action === "remove") {
      const { error: removeError } = await db.from("group_members").delete().eq("group_id", groupId).eq("user_id", targetId);
      if (removeError) throw new HttpError(500, "member removal failed");
      await emitEvent(db, targetId, "group", { id: groupId, action: "removed" });
      return json({ ok: true });
    }
    if (role !== "owner") throw new HttpError(403, "only owner can change administrator roles");
    const newRole = action === "promote" ? "admin" : "member";
    const { error: updateError } = await db.from("group_members").update({ role: newRole }).eq("group_id", groupId).eq("user_id", targetId);
    if (updateError) throw new HttpError(500, "member role could not be updated");
    await emitEvent(db, targetId, "group", { id: groupId, action: "role_changed", role: newRole });
    return json({ ok: true, role: newRole });
  }
  throw new HttpError(400, "invalid group member action");
}
async function groupUpdate(req: Request, db: SupabaseClient, actor: Actor, groupId: string) {
  await groupAdmin(db, groupId, actor.id);
  const body = await readJson(req);
  const patch: Record<string, unknown> = { updated_at: new Date().toISOString() };
  if (body.name !== undefined) patch.name = text(body.name, "group name", 1, 80);
  if (body.description !== undefined) patch.description = text(body.description, "group description", 0, 1000);
  const { data, error } = await db.from("groups").update(patch).eq("id", groupId).select("*").single();
  if (error) throw new HttpError(500, "group update failed");
  return json({ group: data });
}
async function groupLeave(db: SupabaseClient, actor: Actor, groupId: string) {
  const role = await groupMember(db, groupId, actor.id);
  if (role === "owner") throw new HttpError(409, "group owner must transfer ownership before leaving");
  const { error } = await db.from("group_members").delete().eq("group_id", groupId).eq("user_id", actor.id);
  if (error) throw new HttpError(500, "could not leave group");
  await emitEvent(db, actor.id, "group", { id: groupId, action: "left" });
  return json({ ok: true });
}
async function groupMessages(db: SupabaseClient, actor: Actor, groupId: string, url: URL) {
  await groupMember(db, groupId, actor.id);
  const limit = numberValue(url.searchParams.get("limit"), 100, 1, 200);
  const before = url.searchParams.get("before");
  let q = db.from("group_messages").select("id,group_id,sender_id,client_id,body,media_id,created_at,deleted,profiles(username,display_name)")
    .eq("group_id", groupId).order("created_at", { ascending: false }).limit(limit);
  if (before && !Number.isNaN(Date.parse(before))) q = q.lt("created_at", new Date(before).toISOString());
  const { data, error } = await q;
  if (error) throw new HttpError(500, "group messages could not be loaded");
  return json({ messages: (data || []).reverse().map(x => ({ ...x, sender: x.profiles })) });
}
async function groupSend(req: Request, db: SupabaseClient, actor: Actor, groupId: string) {
  await groupMember(db, groupId, actor.id);
  const body = await readJson(req);
  const clientId = text(body.client_id, "client_id", 8, 64);
  const content = typeof body.body === "string" ? body.body : "";
  const mediaId = body.media_id ? idValue(body.media_id, "media_id") : null;
  if ((!content.trim() && !mediaId) || content.length > MAX_MESSAGE) throw new HttpError(400, "invalid group message");
  if (mediaId) {
    const { data: media } = await db.from("media_assets").select("id")
      .eq("id", mediaId).eq("owner_id", actor.id).eq("scope_type", "group").eq("scope_id", groupId).maybeSingle();
    if (!media) throw new HttpError(403, "media is not available for this group");
  }
  const { data: existing } = await db.from("group_messages").select("id,created_at")
    .eq("sender_id", actor.id).eq("client_id", clientId).maybeSingle();
  if (existing) return json({ id: existing.id, created_at: Date.parse(existing.created_at) });
  const { data: message, error } = await db.from("group_messages").insert({
    group_id: groupId, sender_id: actor.id, client_id: clientId, body: content, media_id: mediaId,
  }).select("*").single();
  if (error) throw new HttpError(500, "group message could not be sent");
  const { data: members, error: memberError } = await db.from("group_members").select("user_id").eq("group_id", groupId);
  if (memberError) throw new HttpError(500, "group recipients could not be loaded");
  const now = Date.parse(message.created_at);
  await Promise.all((members || []).map(x => emitEvent(db, x.user_id, "group_msg", {
    id: message.id, group_id: groupId, sender_id: actor.id, from_me: x.user_id === actor.id,
    client_id: clientId, body: content, media_id: mediaId, created_at: now, deleted: false,
  })));
  return json({ id: message.id, created_at: now }, 201);
}
async function groupDelete(db: SupabaseClient, actor: Actor, groupId: string) {
  const role = await groupMember(db, groupId, actor.id);
  if (role !== "owner") throw new HttpError(403, "only group owner can delete the group");
  const { data: members } = await db.from("group_members").select("user_id").eq("group_id", groupId);
  const { data: assets, error: assetError } = await db.from("media_assets")
    .select("id,object_key").eq("scope_type", "group").eq("scope_id", groupId);
  if (assetError) throw new HttpError(500, "group media could not be inspected");
  const ids = (assets || []).map(x => x.id);
  let retained = new Set<string>();
  if (ids.length) {
    const { data: evidence, error: evidenceError } = await db.from("reports").select("evidence_media_id").in("evidence_media_id", ids);
    if (evidenceError) throw new HttpError(500, "report evidence could not be inspected");
    retained = new Set((evidence || []).map(x => x.evidence_media_id).filter(Boolean));
    const removable = (assets || []).filter(x => !retained.has(x.id));
    if (removable.length) {
      const { error: storageError } = await db.storage.from("nyx-media").remove(removable.map(x => x.object_key));
      if (storageError) throw new HttpError(500, "group media could not be removed");
      const { error: rowError } = await db.from("media_assets").delete().in("id", removable.map(x => x.id));
      if (rowError) throw new HttpError(500, "group media metadata could not be removed");
    }
  }
  const { error } = await db.from("groups").delete().eq("id", groupId);
  if (error) throw new HttpError(500, "group could not be deleted");
  await Promise.all((members || []).map(x => emitEvent(db, x.user_id, "group", { id: groupId, action: "deleted" })));
  return json({ ok: true, retained_evidence_assets: retained.size });
}

async function listStories(db: SupabaseClient, actor: Actor) {
  const now = new Date().toISOString();
  await db.from("stories").delete().lte("expires_at", now);
  const { data: convs, error: ce } = await db.from("conversations").select("user_a,user_b")
    .eq("status", "active").or("user_a.eq." + actor.id + ",user_b.eq." + actor.id);
  if (ce) throw new HttpError(500, "story contacts could not be loaded");
  const peers = new Set((convs || []).map(c => c.user_a === actor.id ? c.user_b : c.user_a));
  const { data, error } = await db.from("stories")
    .select("id,user_id,body,created_at,expires_at,profiles(username,display_name)")
    .in("user_id", [actor.id, ...peers]).gt("expires_at", now).order("created_at", { ascending: false }).limit(200);
  if (error) throw new HttpError(500, "stories could not be loaded");
  return json({ stories: (data || []).map(x => {
    const profile = Array.isArray(x.profiles) ? x.profiles[0] : x.profiles;
    return {
      ...x, username: profile?.username, display_name: profile?.display_name, is_mine: x.user_id === actor.id,
      created_at: Date.parse(x.created_at), expires_at: Date.parse(x.expires_at),
    };
  }) });
}
async function createStory(req: Request, db: SupabaseClient, actor: Actor) {
  const body = await readJson(req);
  const value = text(body.body, "story", 1, 1000);
  const now = new Date();
  const { count, error } = await db.from("stories").select("id", { count: "exact", head: true })
    .eq("user_id", actor.id).gt("expires_at", now.toISOString());
  if (error) throw new HttpError(500, "story count failed");
  if ((count || 0) >= 10) throw new HttpError(429, "you can have up to 10 active stories");
  const expires = new Date(now.getTime() + 24 * 60 * 60 * 1000).toISOString();
  const { data, error: createError } = await db.from("stories").insert({
    user_id: actor.id, body: value, created_at: now.toISOString(), expires_at: expires,
  }).select("*").single();
  if (createError) throw new HttpError(500, "story could not be created");
  return json({ id: data.id, body: data.body, created_at: now.getTime(), expires_at: Date.parse(data.expires_at), is_mine: 1 }, 201);
}
async function deleteStory(db: SupabaseClient, actor: Actor, storyId: string) {
  const { data, error } = await db.from("stories").delete().eq("id", storyId).eq("user_id", actor.id).select("id").maybeSingle();
  if (error || !data) throw new HttpError(404, "story not found");
  return json({ ok: true });
}

async function nearbyPresence(req: Request, db: SupabaseClient, actor: Actor) {
  const body = await readJson(req);
  const presenceId = text(body.presence_id, "presence_id", 32, 32).toLowerCase();
  const radioId = text(body.radio_id, "radio_id", 16, 16).toLowerCase();
  if (!/^[0-9a-f]{32}$/.test(presenceId) || !/^[0-9a-f]{16}$/.test(radioId)) throw new HttpError(400, "invalid presence id");
  const { data: old } = await db.from("nearby_presence").select("user_id").eq("presence_id", presenceId).maybeSingle();
  if (old && old.user_id !== actor.id) throw new HttpError(409, "presence id already belongs to another account");
  const now = new Date();
  const expires = new Date(now.getTime() + 120000).toISOString();
  const { error } = await db.from("nearby_presence").upsert({
    presence_id: presenceId, radio_id: radioId, user_id: actor.id, created_at: now.toISOString(), expires_at: expires,
  }, { onConflict: "presence_id" });
  if (error) throw new HttpError(500, "nearby presence could not be saved");
  return json({ ok: true, expires_at: now.getTime() + 120000 });
}
async function nearbyResolve(url: URL, db: SupabaseClient, actor: Actor) {
  const radioId = text(url.searchParams.get("radio_id"), "radio_id", 16, 16).toLowerCase();
  if (!/^[0-9a-f]{16}$/.test(radioId)) throw new HttpError(400, "invalid radio id");
  const { data, error } = await db.from("nearby_presence")
    .select("presence_id,user_id,profiles(id,username,display_name,account_status)")
    .eq("radio_id", radioId).gt("expires_at", new Date().toISOString()).maybeSingle();
  if (error) throw new HttpError(500, "nearby lookup failed");
  const user = data?.profiles as any;
  if (!data || data.user_id === actor.id || !user || user.account_status !== "active") {
    throw new HttpError(404, "nearby user is no longer visible");
  }
  return json({ user: { id: user.id, username: user.username, display_name: user.display_name } });
}
async function nearbyStop(db: SupabaseClient, actor: Actor, presenceId: string) {
  const { error } = await db.from("nearby_presence").delete().eq("presence_id", presenceId).eq("user_id", actor.id);
  if (error) throw new HttpError(500, "nearby presence could not be removed");
  return json({ ok: true });
}

async function locationShareCreate(req: Request, db: SupabaseClient, actor: Actor) {
  const body = await readJson(req);
  const scopeType = text(body.scope_type, "scope_type", 1, 10);
  const scopeId = idValue(body.scope_id, "scope_id");
  await validateScope(db, actor, scopeType, scopeId);
  const lat = Number(body.latitude), lon = Number(body.longitude);
  const accuracy = Math.max(0, Math.min(10000, Number(body.accuracy_m) || 0));
  const duration = Math.max(1, Math.min(60, Number(body.duration_minutes) || 15));
  if (!Number.isFinite(lat) || lat < -90 || lat > 90 || !Number.isFinite(lon) || lon < -180 || lon > 180) {
    throw new HttpError(400, "invalid coordinates");
  }
  const now = new Date();
  const expires = new Date(now.getTime() + duration * 60000).toISOString();
  await db.from("location_shares").update({ stopped_at: now.toISOString() })
    .eq("owner_id", actor.id).eq("scope_type", scopeType).eq("scope_id", scopeId).is("stopped_at", null);
  const { data, error } = await db.from("location_shares").insert({
    owner_id: actor.id, scope_type: scopeType, scope_id: scopeId,
    latitude: lat, longitude: lon, accuracy_m: accuracy,
    created_at: now.toISOString(), updated_at: now.toISOString(), expires_at: expires,
  }).select("id").single();
  if (error) throw new HttpError(500, "location share could not be created");
  return json({ id: data.id, expires_at: Date.parse(expires) }, 201);
}
async function locationShareList(url: URL, db: SupabaseClient, actor: Actor) {
  const scopeType = text(url.searchParams.get("scope_type"), "scope_type", 1, 10);
  const scopeId = idValue(url.searchParams.get("scope_id"), "scope_id");
  await validateScope(db, actor, scopeType, scopeId);
  const { data, error } = await db.from("location_shares")
    .select("id,owner_id,latitude,longitude,accuracy_m,created_at,updated_at,expires_at,profiles(username,display_name)")
    .eq("scope_type", scopeType).eq("scope_id", scopeId).is("stopped_at", null)
    .gt("expires_at", new Date().toISOString()).order("created_at", { ascending: false }).limit(20);
  if (error) throw new HttpError(500, "location shares could not be loaded");
  return json({ shares: (data || []).map(x => {
    const profile = Array.isArray(x.profiles) ? x.profiles[0] : x.profiles;
    return {
      ...x, username: profile?.username, display_name: profile?.display_name,
      created_at: Date.parse(x.created_at), updated_at: Date.parse(x.updated_at), expires_at: Date.parse(x.expires_at),
    };
  }) });
}
async function locationShareUpdate(req: Request, db: SupabaseClient, actor: Actor, shareId: string) {
  const body = await readJson(req);
  const lat = Number(body.latitude), lon = Number(body.longitude);
  const accuracy = Math.max(0, Math.min(10000, Number(body.accuracy_m) || 0));
  if (!Number.isFinite(lat) || lat < -90 || lat > 90 || !Number.isFinite(lon) || lon < -180 || lon > 180) {
    throw new HttpError(400, "invalid coordinates");
  }
  const { data: row, error: re } = await db.from("location_shares").select("id,expires_at")
    .eq("id", shareId).eq("owner_id", actor.id).is("stopped_at", null).maybeSingle();
  if (re || !row || Date.parse(row.expires_at) <= Date.now()) throw new HttpError(404, "location share expired");
  const now = new Date().toISOString();
  const { error } = await db.from("location_shares").update({
    latitude: lat, longitude: lon, accuracy_m: accuracy, updated_at: now,
  }).eq("id", shareId).eq("owner_id", actor.id);
  if (error) throw new HttpError(500, "location update failed");
  return json({ ok: true, updated_at: Date.parse(now) });
}
async function locationShareStop(db: SupabaseClient, actor: Actor, shareId: string) {
  const { data, error } = await db.from("location_shares")
    .update({ stopped_at: new Date().toISOString() }).eq("id", shareId).eq("owner_id", actor.id)
    .is("stopped_at", null).select("id").maybeSingle();
  if (error || !data) throw new HttpError(404, "location share not found");
  return json({ ok: true });
}

async function registerDevice(req: Request, db: SupabaseClient, actor: Actor) {
  const body = await readJson(req);
  const token = text(body.token, "device token", 20, 4096);
  const platform = text(body.platform || "android", "platform", 1, 20);
  const now = new Date().toISOString();
  const { error } = await db.from("device_tokens").upsert({
    user_id: actor.id, platform, token, updated_at: now,
  }, { onConflict: "token" });
  if (error) throw new HttpError(500, "device token could not be registered");
  return json({ ok: true });
}
async function unregisterDevice(url: URL, db: SupabaseClient, actor: Actor) {
  const token = text(url.searchParams.get("token"), "device token", 20, 4096);
  const { error } = await db.from("device_tokens").delete().eq("user_id", actor.id).eq("token", token);
  if (error) throw new HttpError(500, "device token could not be removed");
  return json({ ok: true });
}
async function createReport(req: Request, db: SupabaseClient, actor: Actor) {
  const body = await readJson(req);
  const reason = text(body.reason, "report reason", 1, 100);
  const details = text(body.details, "report details", 0, 4000);
  const targetUserId = body.target_user_id ? idValue(body.target_user_id, "target_user_id") : null;
  const conversationId = body.conversation_id ? idValue(body.conversation_id, "conversation_id") : null;
  const messageId = body.message_id ? idValue(body.message_id, "message_id") : null;
  const groupId = body.group_id ? idValue(body.group_id, "group_id") : null;
  const groupMessageId = body.group_message_id ? idValue(body.group_message_id, "group_message_id") : null;
  if (!targetUserId && !conversationId && !messageId && !groupId && !groupMessageId) throw new HttpError(400, "report target is required");
  if (targetUserId === actor.id) throw new HttpError(400, "cannot report your own account");
  const now = new Date();
  const { data: limitRow } = await db.from("report_rate_limits").select("*").eq("user_id", actor.id).maybeSingle();
  const inWindow = limitRow && Date.now() - Date.parse(limitRow.window_started_at) < 60 * 60 * 1000;
  if (inWindow && limitRow.attempt_count >= 5) throw new HttpError(429, "report limit reached; try again later");
  const { error: rateError } = await db.from("report_rate_limits").upsert({
    user_id: actor.id, window_started_at: inWindow ? limitRow.window_started_at : now.toISOString(),
    attempt_count: inWindow ? limitRow.attempt_count + 1 : 1, updated_at: now.toISOString(),
  }, { onConflict: "user_id" });
  if (rateError) throw new HttpError(500, "report rate limit could not be updated");
  let evidence: Record<string, unknown> = {};
  let validConversation = conversationId, validGroup = groupId;
  if (messageId) {
    const { data: m, error } = await db.from("messages").select("id,conv_id,sender_id,body,media_id,created_at").eq("id", messageId).maybeSingle();
    if (error || !m) throw new HttpError(404, "reported message not found");
    const conv = await activeConversation(db, m.conv_id, actor.id);
    validConversation = conv.id;
    const sender = await peerProfile(db, m.sender_id);
    evidence = { evidence_kind: "direct_message", evidence_body: m.body, evidence_sender_username: sender.username,
      evidence_media_id: m.media_id, evidence_captured_at: m.created_at };
  } else if (groupMessageId) {
    const { data: m, error } = await db.from("group_messages").select("id,group_id,sender_id,body,media_id,created_at").eq("id", groupMessageId).maybeSingle();
    if (error || !m) throw new HttpError(404, "reported group message not found");
    await groupMember(db, m.group_id, actor.id);
    validGroup = m.group_id;
    const sender = await peerProfile(db, m.sender_id);
    evidence = { evidence_kind: "group_message", evidence_body: m.body, evidence_sender_username: sender.username,
      evidence_media_id: m.media_id, evidence_captured_at: m.created_at };
  } else if (conversationId) await activeConversation(db, conversationId, actor.id);
  else if (groupId) await groupMember(db, groupId, actor.id);
  const { data, error } = await db.from("reports").insert({
    reporter_id: actor.id, target_user_id: targetUserId, conversation_id: validConversation, message_id: messageId,
    group_id: validGroup, group_message_id: groupMessageId, reason, details, status: "open", ...evidence,
  }).select("id,status,created_at").single();
  if (error) throw new HttpError(500, "report could not be created");
  return json({ id: data.id, status: data.status, created_at: Date.parse(data.created_at) }, 201);
}

function safeFileName(value: string): string {
  const v = value.replace(/[^A-Za-z0-9._-]/g, "_").slice(0, 120);
  return v || "attachment";
}
async function uploadMedia(req: Request, url: URL, db: SupabaseClient, actor: Actor) {
  const scopeType = text(url.searchParams.get("scope_type"), "scope_type", 1, 10);
  const scopeId = idValue(url.searchParams.get("scope_id"), "scope_id");
  await validateScope(db, actor, scopeType, scopeId);
  const contentType = (req.headers.get("content-type") || "application/octet-stream").split(";")[0].toLowerCase();
  if (!MEDIA_TYPES.has(contentType)) throw new HttpError(415, "unsupported media type");
  const declared = Number(req.headers.get("content-length") || 0);
  if (declared > MAX_MEDIA) throw new HttpError(413, "file exceeds 25 MB");
  const bytes = new Uint8Array(await req.arrayBuffer());
  if (!bytes.length || bytes.length > MAX_MEDIA || (declared && declared !== bytes.length)) throw new HttpError(413, "invalid media size");
  const assetId = crypto.randomUUID();
  const fileName = safeFileName(req.headers.get("x-file-name") || "attachment");
  const objectKey = actor.id + "/" + scopeType + "/" + scopeId + "/" + assetId + "-" + fileName;
  const { error: uploadError } = await db.storage.from("nyx-media").upload(objectKey, bytes, {
    contentType, upsert: false, cacheControl: "3600",
  });
  if (uploadError) throw new HttpError(500, "media upload failed");
  const { data, error } = await db.from("media_assets").insert({
    id: assetId, owner_id: actor.id, scope_type: scopeType, scope_id: scopeId,
    object_key: objectKey, mime_type: contentType, size_bytes: bytes.byteLength, original_name: fileName,
  }).select("id,mime_type,size_bytes,created_at").single();
  if (error) {
    await db.storage.from("nyx-media").remove([objectKey]);
    throw new HttpError(500, "media metadata could not be saved");
  }
  return json({ id: data.id, mime_type: data.mime_type, size_bytes: data.size_bytes, created_at: Date.parse(data.created_at) }, 201);
}
async function downloadMedia(db: SupabaseClient, actor: Actor, mediaId: string) {
  const { data: media, error } = await db.from("media_assets").select("*").eq("id", mediaId).maybeSingle();
  if (error || !media) throw new HttpError(404, "media not found");
  if (media.owner_id !== actor.id) await validateScope(db, actor, media.scope_type, media.scope_id);
  const { data, error: downloadError } = await db.storage.from("nyx-media").download(media.object_key);
  if (downloadError || !data) throw new HttpError(404, "media file not found");
  return new Response(data.stream(), {
    status: 200,
    headers: {
      "Content-Type": media.mime_type, "Content-Length": String(media.size_bytes),
      "Cache-Control": "private, no-store", "Content-Disposition": "attachment; filename=\"" + safeFileName(media.original_name) + "\"",
      "X-Content-Type-Options": "nosniff",
    },
  });
}

async function createParentLink(req: Request, db: SupabaseClient, actor: Actor) {
  const body = await readJson(req);
  let childId = "";
  if (typeof body.child_id === "string" && body.child_id.trim()) {
    childId = idValue(body.child_id, "child_id");
  } else {
    const username = text(body.child_username, "child_username", 3, 20);
    if (!USERNAME.test(username)) throw new HttpError(400, "invalid child username");
    const { data: child, error: lookupError } = await db.from("profiles")
      .select("id,account_status").ilike("username", username).maybeSingle();
    if (lookupError) throw new HttpError(503, "child account lookup failed");
    if (!child || child.account_status !== "active") throw new HttpError(404, "child account not found");
    childId = child.id;
  }
  if (childId === actor.id) throw new HttpError(400, "guardian and child must be different accounts");
  await peerProfile(db, childId);
  const { data, error } = await db.from("parent_links").insert({
    guardian_id: actor.id, child_id: childId, status: "pending",
  }).select("id,status,created_at").single();
  if (error) throw new HttpError(error.code === "23505" ? 409 : 500, "parent link could not be created");
  await emitEvent(db, childId, "parent_link", { id: data.id, action: "request", guardian_id: actor.id });
  return json({ id: data.id, status: data.status, created_at: Date.parse(data.created_at) }, 201);
}
async function listParentLinks(db: SupabaseClient, actor: Actor) {
  const { data, error } = await db.from("parent_links").select("*")
    .or("guardian_id.eq." + actor.id + ",child_id.eq." + actor.id).order("created_at", { ascending: false }).limit(100);
  if (error) throw new HttpError(500, "parent links could not be loaded");
  const ids = [...new Set((data || []).flatMap(link => [link.guardian_id, link.child_id]))];
  const { data: profiles, error: profileError } = ids.length
    ? await db.from("profiles").select("id,username,display_name").in("id", ids)
    : { data: [], error: null };
  if (profileError) throw new HttpError(500, "parent link profiles could not be loaded");
  const byId = new Map((profiles || []).map(profile => [profile.id, profile]));
  return json({ links: (data || []).map(link => ({
    ...link,
    guardian_username: byId.get(link.guardian_id)?.username || "",
    guardian_display_name: byId.get(link.guardian_id)?.display_name || "",
    child_username: byId.get(link.child_id)?.username || "",
    child_display_name: byId.get(link.child_id)?.display_name || "",
  })) });
}
async function respondParentLink(req: Request, db: SupabaseClient, actor: Actor, linkId: string) {
  const body = await readJson(req);
  const action = text(body.action, "action", 1, 10);
  if (!["accept", "reject", "revoke"].includes(action)) throw new HttpError(400, "invalid parent link action");
  const { data: link, error } = await db.from("parent_links").select("*").eq("id", linkId).maybeSingle();
  if (error || !link) throw new HttpError(404, "parent link not found");
  if (action === "revoke") {
    if (link.guardian_id !== actor.id && link.child_id !== actor.id) throw new HttpError(403, "parent link participant required");
    const { data, error: ue } = await db.from("parent_links").update({ status: "revoked" }).eq("id", linkId).select("id,status").single();
    if (ue) throw new HttpError(500, "parent link could not be revoked");
    await emitEvent(db, link.guardian_id === actor.id ? link.child_id : link.guardian_id, "parent_link", { id: linkId, action: "revoked" });
    return json({ id: data.id, status: data.status });
  }
  if (link.child_id !== actor.id || link.status !== "pending") throw new HttpError(403, "only the requested child account can answer this link");
  const status = action === "accept" ? "active" : "rejected";
  const { data, error: ue } = await db.from("parent_links")
    .update({ status, accepted_at: action === "accept" ? new Date().toISOString() : null })
    .eq("id", linkId).eq("status", "pending").select("id,status").maybeSingle();
  if (ue || !data) throw new HttpError(409, "parent link request was already answered");
  await emitEvent(db, link.guardian_id, "parent_link", { id: linkId, action: status });
  return json({ id: data.id, status: data.status });
}
async function uploadParentEvidence(req: Request, url: URL, db: SupabaseClient, actor: Actor, linkId: string) {
  const kind = text(url.searchParams.get("document_kind") || "relationship_proof", "document_kind", 1, 32);
  if (!["relationship_proof", "guardian_identity", "other"].includes(kind)) throw new HttpError(400, "invalid document kind");
  const { data: link, error } = await db.from("parent_links").select("id,guardian_id,child_id,status")
    .eq("id", linkId).maybeSingle();
  if (error || !link || link.guardian_id !== actor.id || link.status === "revoked") throw new HttpError(403, "only requesting guardian can upload evidence");
  const contentType = (req.headers.get("content-type") || "").split(";")[0].toLowerCase();
  if (!["image/jpeg", "image/png", "image/webp", "application/pdf"].includes(contentType)) throw new HttpError(415, "unsupported verification document");
  const bytes = new Uint8Array(await req.arrayBuffer());
  if (!bytes.length || bytes.length > 15 * 1024 * 1024) throw new HttpError(413, "verification file exceeds 15 MB");
  const name = safeFileName(req.headers.get("x-file-name") || "verification");
  const evidenceId = crypto.randomUUID();
  const key = linkId + "/" + actor.id + "/" + evidenceId + "-" + name;
  const { error: uploadError } = await db.storage.from("nyx-private-evidence").upload(key, bytes, { contentType, upsert: false });
  if (uploadError) throw new HttpError(500, "verification document upload failed");
  const { data, error: saveError } = await db.from("parent_link_evidence").insert({
    id: evidenceId, parent_link_id: linkId, uploaded_by: actor.id, object_key: key,
    mime_type: contentType, size_bytes: bytes.byteLength, document_kind: kind,
  }).select("id,review_status,created_at").single();
  if (saveError) {
    await db.storage.from("nyx-private-evidence").remove([key]);
    throw new HttpError(500, "verification metadata could not be saved");
  }
  await emitEvent(db, link.child_id, "parent_link", { id: linkId, action: "evidence_submitted" });
  return json({ evidence_id: data.id, review_status: data.review_status, created_at: Date.parse(data.created_at) }, 201);
}
function requireParentalLive() {
  if (Deno.env.get("PARENTAL_FEATURE_ENABLED") !== "true" || Deno.env.get("PARENTAL_LIVE_MEDIA_ENABLED") !== "true") {
    throw new HttpError(503, "parental live audio/video is disabled pending legal approval and explicit deployment enablement");
  }
}
async function createLiveSession(req: Request, db: SupabaseClient, actor: Actor, linkId: string, childId: string) {
  requireParentalLive();
  const body = await readJson(req);
  const mode = text(body.media_mode || "audio_video", "media_mode", 1, 20);
  if (!["audio", "audio_video"].includes(mode)) throw new HttpError(400, "invalid media mode");
  const { data: link, error } = await db.from("parent_links").select("id")
    .eq("id", linkId).eq("guardian_id", actor.id).eq("child_id", childId)
    .eq("status", "active").not("guardian_verified_at", "is", null).maybeSingle();
  if (error || !link) throw new HttpError(403, "active verified guardian link required");
  const { data: open } = await db.from("parental_live_sessions").select("id")
    .eq("child_id", childId).in("status", ["requested", "accepted", "live"]).maybeSingle();
  if (open) throw new HttpError(409, "a live supervision session is already open");
  const now = new Date();
  const { data, error: insertError } = await db.from("parental_live_sessions").insert({
    parent_link_id: linkId, guardian_id: actor.id, child_id: childId,
    media_mode: mode, status: "requested",
    requested_at: now.toISOString(), expires_at: new Date(now.getTime() + 120000).toISOString(),
  }).select("id,status,media_mode,expires_at").single();
  if (insertError) throw new HttpError(500, "live request could not be created");
  await emitEvent(db, childId, "parent_live", { id: data.id, action: "requested", media_mode: mode });
  return json({ id: data.id, status: data.status, media_mode: mode, expires_at: Date.parse(data.expires_at) }, 201);
}
async function parentLiveRespond(req: Request, db: SupabaseClient, actor: Actor, sessionId: string) {
  requireParentalLive();
  const body = await readJson(req);
  const action = text(body.action, "action", 1, 10);
  if (!["accept", "reject"].includes(action)) throw new HttpError(400, "invalid live response");
  const { data: session, error } = await db.from("parental_live_sessions").select("*")
    .eq("id", sessionId).eq("child_id", actor.id).eq("status", "requested").maybeSingle();
  if (error || !session || Date.parse(session.expires_at) <= Date.now()) throw new HttpError(404, "live request not found or expired");
  const status = action === "accept" ? "accepted" : "rejected";
  const now = new Date();
  const { data, error: updateError } = await db.from("parental_live_sessions").update({
    status, accepted_at: action === "accept" ? now.toISOString() : null,
    expires_at: action === "accept" ? new Date(now.getTime() + 300000).toISOString() : now.toISOString(),
  }).eq("id", sessionId).eq("status", "requested").select("id,status").maybeSingle();
  if (updateError || !data) throw new HttpError(409, "live request was already answered");
  await emitEvent(db, session.guardian_id, "parent_live", { id: sessionId, action: status });
  return json({ ok: true, status });
}
async function parentLiveStart(req: Request, db: SupabaseClient, actor: Actor, sessionId: string) {
  requireParentalLive();
  const body = await readJson(req);
  const { data: session, error } = await db.from("parental_live_sessions").select("*")
    .eq("id", sessionId).eq("child_id", actor.id).eq("status", "accepted").maybeSingle();
  if (error || !session || Date.parse(session.expires_at) <= Date.now()) throw new HttpError(404, "accepted live session not found or expired");
  if (body.microphone_permission_granted !== true) throw new HttpError(403, "microphone permission must be granted on child device");
  if (session.media_mode === "audio_video" && body.camera_permission_granted !== true) throw new HttpError(403, "camera permission must be granted on child device");
  const now = new Date().toISOString();
  const { error: updateError } = await db.from("parental_live_sessions").update({
    status: "live", child_started_at: now, expires_at: now,
    guardian_last_seen_at: now, child_last_seen_at: now,
  }).eq("id", sessionId).eq("status", "accepted");
  if (updateError) throw new HttpError(500, "live session could not be started");
  await emitEvent(db, session.guardian_id, "parent_live", { id: sessionId, action: "live" });
  return json({ ok: true, status: "live" });
}
async function parentLiveSignal(req: Request, db: SupabaseClient, actor: Actor, sessionId: string) {
  requireParentalLive();
  const body = await readJson(req, 60000);
  const type = text(body.signal_type, "signal_type", 1, 20);
  const payload = body.payload;
  if (!["offer", "answer", "candidate"].includes(type) || payload === undefined) throw new HttpError(400, "invalid WebRTC signal");
  const jsonPayload = typeof payload === "string" ? (() => { try { return JSON.parse(payload); } catch { return null; } })() : payload;
  if (!jsonPayload || typeof jsonPayload !== "object" || Array.isArray(jsonPayload)) throw new HttpError(400, "invalid WebRTC signal payload");
  const { data: session, error } = await db.from("parental_live_sessions").select("*")
    .eq("id", sessionId).eq("status", "live").or("guardian_id.eq." + actor.id + ",child_id.eq." + actor.id).maybeSingle();
  if (error || !session) throw new HttpError(404, "live session not found");
  if (type === "offer" && actor.id !== session.child_id) throw new HttpError(403, "only child device can send initial offer");
  if (type === "answer" && actor.id !== session.guardian_id) throw new HttpError(403, "only verified guardian can answer");
  const peerId = actor.id === session.child_id ? session.guardian_id : session.child_id;
  const { error: insertError } = await db.from("parental_live_signals").insert({
    session_id: sessionId, from_user_id: actor.id, to_user_id: peerId,
    signal_type: type, payload: jsonPayload,
  });
  if (insertError) throw new HttpError(500, "live signal could not be stored");
  const lastSeen = actor.id === session.child_id ? { child_last_seen_at: new Date().toISOString() } : { guardian_last_seen_at: new Date().toISOString() };
  await db.from("parental_live_sessions").update(lastSeen).eq("id", sessionId);
  return json({ ok: true });
}
async function parentLiveGetSignals(url: URL, db: SupabaseClient, actor: Actor, sessionId: string) {
  requireParentalLive();
  const { data: session, error } = await db.from("parental_live_sessions").select("id,guardian_id,child_id")
    .eq("id", sessionId).eq("status", "live").or("guardian_id.eq." + actor.id + ",child_id.eq." + actor.id).maybeSingle();
  if (error || !session) throw new HttpError(404, "live session not found");
  const after = Math.max(0, Number(url.searchParams.get("after_id") || 0));
  const { data, error: queryError } = await db.from("parental_live_signals")
    .select("id,from_user_id,signal_type,payload,created_at").eq("session_id", sessionId)
    .eq("to_user_id", actor.id).gt("id", after).order("id", { ascending: true }).limit(50);
  if (queryError) throw new HttpError(500, "live signals could not be loaded");
  await db.from("parental_live_sessions").update(
    actor.id === session.child_id ? { child_last_seen_at: new Date().toISOString() } : { guardian_last_seen_at: new Date().toISOString() },
  ).eq("id", sessionId);
  return json({ signals: data || [] });
}
async function parentLiveEnd(db: SupabaseClient, actor: Actor, sessionId: string) {
  requireParentalLive();
  const { data: session, error } = await db.from("parental_live_sessions").select("id,guardian_id,child_id")
    .eq("id", sessionId).or("guardian_id.eq." + actor.id + ",child_id.eq." + actor.id)
    .in("status", ["requested", "accepted", "live"]).maybeSingle();
  if (error || !session) throw new HttpError(404, "open live session not found");
  const { error: updateError } = await db.from("parental_live_sessions").update({
    status: "ended", ended_at: new Date().toISOString(), ended_by: actor.id, end_reason: "participant_ended",
  }).eq("id", sessionId);
  if (updateError) throw new HttpError(500, "live session could not be ended");
  await db.from("parental_live_signals").delete().eq("session_id", sessionId);
  await emitEvent(db, actor.id === session.child_id ? session.guardian_id : session.child_id, "parent_live", { id: sessionId, action: "ended" });
  return json({ ok: true, status: "ended" });
}

async function main(req: Request): Promise<Response> {
  if (req.method === "OPTIONS") return new Response("ok", { headers: CORS });
  const url = new URL(req.url);
  if ((url.pathname === "/" || url.pathname === "/health") && req.method === "GET") return json({ ok: true, name: "nyx-api", version: 1 });
  if (isAuthRoute(url.pathname)) {
    try { return await forwardAuth(req, url); }
    catch (e) { return json({ error: e instanceof HttpError ? e.message : "authentication service unavailable" }, e instanceof HttpError ? e.status : 503); }
  }
  if (isAdminRoute(req.method, url.pathname, url)) {
    try { return await forwardAdmin(req, url); }
    catch (e) { return json({ error: e instanceof HttpError ? e.message : "admin service unavailable" }, e instanceof HttpError ? e.status : 503); }
  }
  let db: SupabaseClient;
  try { db = dbClient(); }
  catch (e) { return json({ error: e instanceof HttpError ? e.message : "server configuration error" }, e instanceof HttpError ? e.status : 503); }
  let actor: Actor;
  try { actor = await getActor(req, db); }
  catch (e) { return json({ error: e instanceof HttpError ? e.message : "authentication failed" }, e instanceof HttpError ? e.status : 401); }
  try {
    const path = url.pathname;
    const direct = /^\/v1\/requests\/([0-9a-f-]{36})\/respond$/.exec(path);
    const edit = /^\/v1\/messages\/([0-9a-f-]{36})\/edit$/.exec(path);
    const delMsg = /^\/v1\/messages\/([0-9a-f-]{36})\/delete$/.exec(path);
    const grpMembers = /^\/v1\/groups\/([0-9a-f-]{36})\/members$/.exec(path);
    const grpMessages = /^\/v1\/groups\/([0-9a-f-]{36})\/messages$/.exec(path);
    const grpMembership = /^\/v1\/groups\/([0-9a-f-]{36})\/membership$/.exec(path);
    const grp = /^\/v1\/groups\/([0-9a-f-]{36})$/.exec(path);
    const story = /^\/v1\/stories\/([0-9a-f-]{36})$/.exec(path);
    const nearbyDel = /^\/v1\/nearby\/presence\/([0-9a-f]{32})$/.exec(path);
    const location = /^\/v1\/location-shares\/([0-9a-f-]{36})$/.exec(path);
    const media = /^\/v1\/media\/([0-9a-f-]{36})$/.exec(path);
    const parentRespond = /^\/v1\/parent-links\/([0-9a-f-]{36})\/respond$/.exec(path);
    const parentEvidence = /^\/v1\/parent-links\/([0-9a-f-]{36})\/evidence$/.exec(path);
    const liveCreate = /^\/v1\/parent-links\/([0-9a-f-]{36})\/children\/([0-9a-f-]{36})\/live-sessions$/.exec(path);
    const liveAction = /^\/v1\/parent-live\/([0-9a-f-]{36})\/(respond|start|signals|end)$/.exec(path);
    const liveSignals = /^\/v1\/parent-live\/([0-9a-f-]{36})\/signals$/.exec(path);

    if (req.method === "GET" && path === "/v1/users/lookup") return await userLookup(url, db);
    if (req.method === "GET" && path === "/v1/sync") return await syncEvents(url, db, actor);
    if (req.method === "POST" && path === "/v1/requests") return await createRequest(req, db, actor);
    if (req.method === "POST" && path === "/v1/messages") return await sendMessage(req, db, actor);
    if (req.method === "POST" && direct) return await respondRequest(req, db, actor, direct[1]);
    if (req.method === "POST" && edit) return await editMessage(req, db, actor, edit[1]);
    if (req.method === "POST" && delMsg) return await deleteMessage(db, actor, delMsg[1]);

    if (req.method === "GET" && path === "/v1/groups") return await groupList(db, actor);
    if (req.method === "POST" && path === "/v1/groups") return await groupCreate(req, db, actor);
    if (req.method === "GET" && grpMembers) return await groupMembersList(db, actor, grpMembers[1]);
    if (req.method === "POST" && grpMembers) return await groupMemberAction(req, db, actor, grpMembers[1]);
    if (req.method === "GET" && grpMessages) return await groupMessages(db, actor, grpMessages[1], url);
    if (req.method === "POST" && grpMessages) return await groupSend(req, db, actor, grpMessages[1]);
    if (req.method === "PUT" && grp) return await groupUpdate(req, db, actor, grp[1]);
    if (req.method === "DELETE" && grp) return await groupDelete(db, actor, grp[1]);
    if (req.method === "DELETE" && grpMembership) return await groupLeave(db, actor, grpMembership[1]);

    if (req.method === "GET" && path === "/v1/stories") return await listStories(db, actor);
    if (req.method === "POST" && path === "/v1/stories") return await createStory(req, db, actor);
    if (req.method === "DELETE" && story) return await deleteStory(db, actor, story[1]);

    if (req.method === "POST" && path === "/v1/nearby/presence") return await nearbyPresence(req, db, actor);
    if (req.method === "GET" && path === "/v1/nearby/resolve") return await nearbyResolve(url, db, actor);
    if (req.method === "DELETE" && nearbyDel) return await nearbyStop(db, actor, nearbyDel[1]);

    if (req.method === "POST" && path === "/v1/location-shares") return await locationShareCreate(req, db, actor);
    if (req.method === "GET" && path === "/v1/location-shares") return await locationShareList(url, db, actor);
    if (req.method === "PUT" && location) return await locationShareUpdate(req, db, actor, location[1]);
    if (req.method === "DELETE" && location) return await locationShareStop(db, actor, location[1]);

    if (req.method === "POST" && path === "/v1/media/upload") return await uploadMedia(req, url, db, actor);
    if (req.method === "GET" && media) return await downloadMedia(db, actor, media[1]);

    if (req.method === "POST" && path === "/v1/reports") return await createReport(req, db, actor);

    if (req.method === "POST" && path === "/v1/parent-links") return await createParentLink(req, db, actor);
    // These high-sensitivity routes stay explicitly unavailable until the consent, TURN
    // provider, and guardian-access audit implementation is deployed and configured.
    if (req.method === "GET" && (
      path === "/v1/parent-live/requests" ||
      path === "/v1/parent-live/sessions" ||
      path === "/v1/parent-live/ice-config"
    )) {
      return json({ error: "parental live media is not configured; no camera or microphone session can start" }, 503);
    }
    if (req.method === "GET" && /^\/v1\/parent-links\/[0-9a-f-]{36}\/children\/[0-9a-f-]{36}\/(conversations|groups)(?:\/[0-9a-f-]{36}\/messages)?$/.test(path)) {
      return json({ error: "guardian access to child conversations is disabled until audited consent views are enabled" }, 503);
    }
    if (req.method === "GET" && path === "/v1/parent-links") return await listParentLinks(db, actor);
    if (req.method === "POST" && parentRespond) return await respondParentLink(req, db, actor, parentRespond[1]);
    if (req.method === "POST" && parentEvidence) return await uploadParentEvidence(req, url, db, actor, parentEvidence[1]);
    if (req.method === "POST" && liveCreate) return await createLiveSession(req, db, actor, liveCreate[1], liveCreate[2]);
    if (req.method === "POST" && liveAction && liveAction[2] === "respond") return await parentLiveRespond(req, db, actor, liveAction[1]);
    if (req.method === "POST" && liveAction && liveAction[2] === "start") return await parentLiveStart(req, db, actor, liveAction[1]);
    if (req.method === "POST" && liveAction && liveAction[2] === "signals") return await parentLiveSignal(req, db, actor, liveAction[1]);
    if (req.method === "GET" && liveSignals) return await parentLiveGetSignals(url, db, actor, liveSignals[1]);
    if (req.method === "POST" && liveAction && liveAction[2] === "end") return await parentLiveEnd(db, actor, liveAction[1]);

    if (req.method === "POST" && path === "/v1/devices/register") return await registerDevice(req, db, actor);
    if (req.method === "DELETE" && path === "/v1/devices") return await unregisterDevice(url, db, actor);
    return json({ error: "not found" }, 404);
  } catch (e) {
    if (e instanceof HttpError) return json({ error: e.message }, e.status);
    return json({ error: "unexpected server error" }, 500);
  }
}
Deno.serve(main);
