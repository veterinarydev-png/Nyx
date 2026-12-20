const encoder = new TextEncoder();

export const ADMIN_REAUTH_WINDOW_MS = 10 * 60 * 1000;

export function isAdminReauthFresh(value, now = Date.now()) {
  return Number.isSafeInteger(value) &&
    value > 0 &&
    value <= now &&
    now - value <= ADMIN_REAUTH_WINDOW_MS;
}

export async function verifyPassword(password, saltHex, expectedHash) {
  if (
    typeof password !== "string" ||
    password.length < 1 ||
    password.length > 128 ||
    typeof saltHex !== "string" ||
    !/^[0-9a-f]{32}$/i.test(saltHex) ||
    typeof expectedHash !== "string" ||
    !/^[0-9a-f]{64}$/i.test(expectedHash)
  ) {
    return false;
  }

  const key = await crypto.subtle.importKey(
    "raw",
    encoder.encode(password),
    "PBKDF2",
    false,
    ["deriveBits"],
  );
  const salt = new Uint8Array(saltHex.match(/../g).map((part) => Number.parseInt(part, 16)));
  const bits = await crypto.subtle.deriveBits(
    { name: "PBKDF2", hash: "SHA-256", salt, iterations: 100000 },
    key,
    256,
  );
  const calculated = Array.from(new Uint8Array(bits))
    .map((value) => value.toString(16).padStart(2, "0"))
    .join("");

  let difference = 0;
  for (let index = 0; index < calculated.length; index += 1) {
    difference |= calculated.charCodeAt(index) ^ expectedHash.toLowerCase().charCodeAt(index);
  }
  return difference === 0;
}
