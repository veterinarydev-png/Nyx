import test from "node:test";
import assert from "node:assert/strict";
import { createHash, pbkdf2Sync } from "node:crypto";
import { extendedRoute } from "../src/extended.js";

const ADMIN_ID = "admin-user-001";
const TOKEN_HASH = "a".repeat(64);
const RAW_IP = "203.0.113.77";
const PASSWORD = "Nyx-route-test-password";
const SALT = "00112233445566778899aabbccddeeff";
const PASSWORD_HASH = pbkdf2Sync(PASSWORD, Buffer.from(SALT, "hex"), 100000, 32, "sha256").toString("hex");

function makeDatabase(options = {}) {
  const calls = [];
  const db = {
    prepare(sql) {
      let values = [];
      return {
        bind(...args) {
          values = args;
          return this;
        },
        async first() {
          calls.push({ method: "first", sql, values });
          if (sql.includes("SELECT attempt_count,window_started_at,blocked_until FROM admin_reauth_attempts")) {
            return options.attempts ?? null;
          }
          if (sql.includes("SELECT pass_salt,pass_hash FROM users")) {
            return options.user === undefined
              ? { pass_salt: SALT, pass_hash: PASSWORD_HASH }
              : options.user;
          }
          if (sql.includes("SELECT capabilities_json, active FROM admin_profiles")) {
            return { capabilities_json: '["review_reports"]', active: 1 };
          }
          if (sql.includes("COUNT(*) AS n")) return { n: 1 };
          return null;
        },
        async run() {
          calls.push({ method: "run", sql, values });
          if (sql.startsWith("UPDATE tokens SET admin_reauth_at")) {
            return { meta: { changes: options.tokenChanges ?? 1 } };
          }
          return { meta: { changes: 1 } };
        },
        async all() {
          calls.push({ method: "all", sql, values });
          return { results: [] };
        },
      };
    },
    async batch(statements) {
      calls.push({ method: "batch", statements: statements.length });
      return [];
    },
  };
  return { DB: db, calls };
}

function makeRequest(password = PASSWORD) {
  return new Request("https://nyx.test/v1/admin/reauth", {
    method: "POST",
    headers: {
      "content-type": "application/json",
      "cf-connecting-ip": RAW_IP,
    },
    body: JSON.stringify({ password }),
  });
}

function makeAdmin(overrides = {}) {
  return {
    id: ADMIN_ID,
    username: "nyxadmin",
    role: "admin",
    token_hash: TOKEN_HASH,
    session_id: "session-001",
    admin_reauth_at: null,
    ...overrides,
  };
}

test("reauth route accepts the current password and binds the step-up to the active session", async () => {
  const env = makeDatabase();
  const response = await extendedRoute(makeRequest(), env, makeAdmin());
  const body = await response.json();

  assert.equal(response.status, 200);
  assert.equal(body.ok, true);
  assert.ok(body.reauth_expires_at > Date.now());
  assert.ok(body.reauth_expires_at <= Date.now() + 10 * 60 * 1000 + 1000);

  const tokenUpdate = env.calls.find((call) => call.sql?.startsWith("UPDATE tokens SET admin_reauth_at"));
  assert.ok(tokenUpdate, "current session token must be updated");
  assert.equal(tokenUpdate.values[1], TOKEN_HASH);

  const auditInsert = env.calls.find((call) => call.sql?.startsWith("INSERT INTO admin_audit"));
  assert.ok(auditInsert, "successful reauthentication must be audit logged");
  assert.equal(auditInsert.values[1], "admin_reauthentication");
  assert.equal(auditInsert.values[3], "session-001");
  assert.equal(auditInsert.values[5], createHash("sha256").update("nyx:admin-reauth-ip:" + RAW_IP).digest("hex"));

  assert.ok(env.calls.some((call) => call.sql?.startsWith("DELETE FROM admin_reauth_attempts WHERE user_id=?")));
  assert.ok(env.calls.some((call) => call.sql?.startsWith("DELETE FROM admin_reauth_attempts WHERE updated_at < ?")));
  const persistedValues = JSON.stringify(env.calls);
  assert.equal(persistedValues.includes(PASSWORD), false, "password must never be persisted");
  assert.equal(persistedValues.includes(RAW_IP), false, "raw IP must never be persisted");
});

test("reauth route records failed passwords using a pseudonymous IP key", async () => {
  const env = makeDatabase();
  const response = await extendedRoute(makeRequest("incorrect-password"), env, makeAdmin());
  const body = await response.json();

  assert.equal(response.status, 401);
  assert.match(body.error, /password verification failed/);
  const insert = env.calls.find((call) => call.sql?.startsWith("INSERT INTO admin_reauth_attempts"));
  assert.ok(insert, "failed password must increment the attempt counter");
  assert.equal(insert.values[0], ADMIN_ID);
  assert.equal(insert.values[1], createHash("sha256").update("nyx:admin-reauth-ip:" + RAW_IP).digest("hex"));
  assert.equal(JSON.stringify(env.calls).includes(RAW_IP), false);
});

test("reauth route enforces an active lockout before reading the password hash", async () => {
  const env = makeDatabase({ attempts: { attempt_count: 5, window_started_at: Date.now() - 60_000, blocked_until: Date.now() + 30_000 } });
  const response = await extendedRoute(makeRequest(), env, makeAdmin());
  const body = await response.json();

  assert.equal(response.status, 429);
  assert.match(body.error, /too many reauthentication attempts/);
  assert.ok(Number(response.headers.get("retry-after")) >= 1);
  assert.equal(env.calls.some((call) => call.sql?.includes("SELECT pass_salt,pass_hash FROM users")), false);
  assert.equal(env.calls.some((call) => call.sql?.startsWith("UPDATE tokens SET admin_reauth_at")), false);
});

test("reauth route rejects non-administrative accounts without querying the database", async () => {
  const env = makeDatabase();
  const response = await extendedRoute(makeRequest(), env, makeAdmin({ role: "user" }));

  assert.equal(response.status, 403);
  assert.equal(env.calls.length, 0);
});

test("administrative endpoints reject stale step-up authentication", async () => {
  const env = makeDatabase();
  const staleAdmin = makeAdmin({ admin_reauth_at: Date.now() - 10 * 60 * 1000 - 1 });
  const request = new Request("https://nyx.test/v1/admin/stats", { method: "GET" });
  const response = await extendedRoute(request, env, staleAdmin);
  const body = await response.json();

  assert.equal(response.status, 428);
  assert.match(body.error, /reauthentication required/);
  assert.equal(env.calls.some((call) => call.sql?.includes("COUNT(*) AS n")), false);
});
