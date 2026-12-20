import test from "node:test";
import assert from "node:assert/strict";
import { pbkdf2Sync } from "node:crypto";
import { ADMIN_REAUTH_WINDOW_MS, isAdminReauthFresh, verifyPassword } from "../src/security.js";

test("administrative reauthentication timestamp is valid only within its ten-minute window", () => {
  const now = 2_000_000_000_000;
  assert.equal(isAdminReauthFresh(now, now), true);
  assert.equal(isAdminReauthFresh(now - ADMIN_REAUTH_WINDOW_MS, now), true);
  assert.equal(isAdminReauthFresh(now - ADMIN_REAUTH_WINDOW_MS - 1, now), false);
  assert.equal(isAdminReauthFresh(now + 1, now), false);
  assert.equal(isAdminReauthFresh(0, now), false);
  assert.equal(isAdminReauthFresh("2000000000000", now), false);
  assert.equal(isAdminReauthFresh(null, now), false);
});

test("password verification accepts the matching password and rejects invalid credentials", async () => {
  const password = "Nyx-admin-test-password-2026";
  const salt = "00112233445566778899aabbccddeeff";
  const expected = pbkdf2Sync(password, Buffer.from(salt, "hex"), 100000, 32, "sha256").toString("hex");

  assert.equal(await verifyPassword(password, salt, expected), true);
  assert.equal(await verifyPassword("wrong-password", salt, expected), false);
  assert.equal(await verifyPassword(password, "invalid-salt", expected), false);
  assert.equal(await verifyPassword(password, salt, "invalid-hash"), false);
  assert.equal(await verifyPassword("", salt, expected), false);
});
