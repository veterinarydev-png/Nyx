# Nyx — account, nearby, location and sticker feature notes

Updated: 2026-11-02

## User-facing features in this change

- Account registration accepts the local profile display name and username plus email, an international E.164 phone number, date of birth, and password. Age is calculated from date of birth and is not stored as a second mutable field. Existing accounts can edit email, phone and birth date from Settings; a changed email must be verified again.
- Password login and account creation remain accessible from Settings → Account. Forgot-password sends a six-digit email code, expires after 15 minutes, and permits up to five attempts. Completing a reset revokes every active login session.
- A separate one-time recovery code is generated only after confirming the current password. It is 128 bits / 32 hexadecimal characters; only a SHA-256 hash is stored. Successful recovery resets the password and revokes every active session. The owner must save the code outside the phone.
- Google Sign-In uses Android Credential Manager to obtain a Google ID token. The Worker verifies its RS256 signature, key ID, issuer, audience, expiry, and verified-email claim before looking up or creating the Nyx account.
- Device management lists active sessions with a random session ID, device label, platform, sign-in time, last activity and expiry. An account owner may end one other session or all other sessions. The session ID is not the bearer token.
- Super Admin has a separate server-authorized panel for platform metrics, searching active sessions, revoking a selected session, revoking every session for an account, and invalidating that account's recovery key. Sensitive operations are audit logged and checked with `requireSuper` in the Worker.
- Stickers: 15 expanded local packs, 87 OpenMoji 17.0 image stickers across five categories, and a separate Unicode emoji catalog. Arabic/English search, locally stored favorites and recent items are supported. Sticker messages synchronize a compact catalog marker; OpenMoji art is loaded lazily, cached, and falls back to Unicode when offline.
- Nearby: the device explicitly opts in to BLE scanning and advertising. Bluetooth carries only a random 64-bit rotating radio ID under a Nyx-specific 128-bit service UUID, not the username or GPS position. A separate random 128-bit presence ID remains server-side. The short-lived presence row is refreshed every 30 seconds and expires after two minutes without refresh. The ID is resolved through an authenticated Worker request. Discovery stops when the Nearby screen closes or the app is backgrounded.
- Location: a user may send a one-time location point or share live location to the open direct chat/group. Live updates refresh while the app remains in the foreground, have a 15-minute duration in this UI, and stop on screen exit or when the app is backgrounded. The Worker verifies conversation/group membership before returning or changing shares.

## Required service configuration

### Google Sign-In
Set these GitHub Actions secrets to the same Web OAuth Client ID from Google Cloud:
- `NYX_GOOGLE_SERVER_CLIENT_ID` — injected into Android as `BuildConfig.GOOGLE_SERVER_CLIENT_ID`.
- `NYX_GOOGLE_CLIENT_ID` — stored by the server deployment as Worker secret `GOOGLE_CLIENT_ID`.

Configure the Android OAuth client for the app's package and signing certificate SHA fingerprints in Google Cloud. Until both values are configured, the Google button remains disabled.

### Email verification and password reset
The Worker has a `send_email` binding named `EMAIL` and expects the GitHub Actions secret `NYX_EMAIL_FROM` to be a sender address on a domain onboarded to Cloudflare Email Service. The destination must be permitted by the Email Service account. Until domain onboarding, destination verification/policy and the sender secret are complete, email verification and email password reset return a service-unavailable response. The offline/manual recovery code can still be created and used.

### Phone verification
The phone number is validated and stored in E.164 format. SMS/voice OTP verification is not included because no SMS provider account or credentials have been supplied.

## Privacy and safety constraints

- No location collection begins until the user presses the location action and grants Android location permission.
- Nearby is not GPS and does not broadcast a stable device ID, account name, phone number, or location coordinates.
- Live location is scoped to a chat or group the sender belongs to. A share expires server-side even if the client disappears.
- Birth date and phone are not included in the Super Admin overview or ordinary user lists. The self-profile API returns them only to the authenticated owner.

## Known limitations before a public release

- The Google and email features require external service configuration and physical-device tests.
- Nearby BLE behavior must be tested across multiple Android manufacturers and Bluetooth chipsets.
- Location map opening uses the installed maps app/browser. There is no embedded map renderer or live-route trail yet.
- GIF search and user-uploaded/custom image sticker packs are not included yet. OpenMoji artwork uses the pinned 17.0.0 asset set; attribution and CC BY-SA 4.0 license are documented in `docs/15-openmoji-sticker-library.md`.
- The phone field has syntax validation only; no carrier/OTP proof of ownership.
- Pixel-perfect Compose parity with every Figma frame remains unverified in this change: Figma's Starter-plan MCP call allowance was exhausted before the detailed device, account, and screen design contexts/screenshots could be retrieved. The app uses the existing Nyx visual system and the Figma screen inventory as a structural reference; do not mark pixel-perfect parity as passed until those screens can be re-opened and visually compared.

## Verification
The migration validation script now checks the new profile columns, device/session columns, recovery/verification/reset tables, Nearby presence, location shares, and uniqueness of stored recovery hashes. CI runs the Android debug build, Android unit tests, Worker JS syntax checks, and the complete D1 migration smoke test.
