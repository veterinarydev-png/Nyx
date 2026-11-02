# Nyx — Parental Live Camera & Microphone Sessions

## Status

The family-linking and consent workflow is enabled on the current Worker. Live camera/microphone sessions remain **disabled** until Cloudflare Realtime TURN credentials and the usage monitor are configured and verified.

Current Worker flags:
- `PARENTAL_FEATURE_ENABLED=true`
- `PARENTAL_LIVE_MEDIA_ENABLED=false`

Do not set the live-media flag to true until the TURN secrets, monthly analytics guard, two-device consent tests and applicable legal approvals have all been verified.

## Non-negotiable consent model

1. A previously accepted and Super-Admin-verified guardian link is required.
2. The guardian can send a time-limited request for `audio` or `audio_video`.
3. The child's own Nyx installation receives the request. The child can reject it.
4. If accepted, Android shows its native microphone/camera permission dialogs. The stream does not start if a permission is denied.
5. Capture begins only on the child's device after that permission result and while Nyx is in the foreground.
6. Nyx does not draw a second in-app live indicator. The child relies on Android's native camera/microphone privacy indicators (Android 12+). The child can end the session from Family session controls or leave Nyx; either action ends capture.
7. There is no fixed maximum live duration. Each participant heartbeats the signaling endpoint; the server ends the session if either participant stops checking in for 90 seconds. Leaving Nyx or explicitly ending the session stops local capture immediately. Pending and accepted-but-not-started requests still expire.
8. Either participant can end the session. There is no silent auto-answer, hidden/background capture, remote sensor activation, or admin override of the child's consent.
9. No audio/video recording or cloud storage is implemented. The server stores only session metadata and short-lived WebRTC signaling data; signaling data is deleted when a session ends or expires.

## Transport and privacy

- Media uses WebRTC DTLS-SRTP between the two endpoints.
- ICE transport is forced to `RELAY`; direct host/server-reflexive peer connectivity is not allowed, to avoid revealing the child's public IP to the guardian.
- Media uses Cloudflare Realtime TURN. The long-lived TURN key and API token stay in Worker secrets; they are never placed in Android or Git.
- The Worker issues 15-minute credentials with a single product-level `customIdentifier=nyx`. Both devices refresh the ICE configuration every 5 minutes with WebRTC `PeerConnection.setConfiguration`; this allows a session to continue without a fixed maximum duration while renewing authorization.
- The Worker checks this product's current-month TURN egress through Cloudflare GraphQL Analytics. All Nyx TURN credentials use the same custom identifier so the query returns one product-level aggregate, rather than a single user's randomly selected group.
- The default stop point is 850,000,000,000 bytes (850 decimal GB), below Cloudflare Realtime's 1,000 GB monthly free allowance. The environment override may lower this threshold but cannot raise it above 850 GB. The allowance is shared between TURN and SFU; Nyx currently uses TURN, not SFU.
- Analytics are refreshed at most every two minutes. If the monitor cannot verify usage, the Worker refuses new credentials. If an active device cannot refresh credentials or the usage guard stops issuance, that device ends the live session immediately. This is a conservative stop mechanism, not an absolute billing guarantee; analytics sampling/latency and any other Realtime usage on the same account remain relevant.
- Without the TURN credentials and analytics secret, `/v1/parent-live/ice-config` intentionally returns 503 and no media session can start.

Required Worker secrets:
- `NYX_CLOUDFLARE_ACCOUNT_ID`
- `PARENTAL_TURN_KEY_ID`
- `PARENTAL_TURN_API_TOKEN`
- `PARENTAL_TURN_ANALYTICS_TOKEN` (Account Analytics read permission)

After these secrets are configured, deploy the Worker while `PARENTAL_LIVE_MEDIA_ENABLED=false`, test the usage query and two-device credential refresh, and only then consider an explicit, reviewed feature-flag change.

## API flow

- `POST /v1/parent-links/:linkId/children/:childId/live-sessions` — guardian requests audio/video or audio-only session.
- `GET /v1/parent-live/requests` — child retrieves pending requests.
- `POST /v1/parent-live/:sessionId/respond` — child accepts or rejects.
- `POST /v1/parent-live/:sessionId/start` — child confirms Android permissions were granted and starts the live state.
- `GET /v1/parent-live/ice-config` — authenticated participant receives temporary TURN credentials.
- `POST /v1/parent-live/:sessionId/signals` and `GET .../signals` — authenticated WebRTC offer/answer/ICE exchange.
- `POST /v1/parent-live/:sessionId/end` — either participant terminates the session.
- `GET /v1/parent-live/sessions` — participant lists pending/active sessions.

Server-side checks bind every operation to the guardian/child IDs in the verified parent link. Super Admin and Admin accounts cannot bypass child-side acceptance or Android runtime permissions. Sensitive session lifecycle operations are audit logged without storing SDP/candidate bodies in the audit trail.

## Build and test gates still required

- The Android Debug build, unit tests and Worker/migration checks run in GitHub Actions. They do not replace device acceptance tests.
- The D1 migration chain through `0009_stories` is applied on the current Nyx database.
- Provision and test Cloudflare Realtime TURN over mobile UDP/TLS networks only after the three TURN secrets are configured.
- Confirm the usage analytics query returns the single `nyx` product group and that new credentials stop at 850 GB; simulate an analytics failure and confirm it blocks both new sessions and refreshes.
- Test credential rotation on at least two real Android devices: run longer than 15 minutes, verify each client renews every 5 minutes, verify a denied renewal stops local capture, and verify neither participant can continue after the other side ends or disconnects.
- Test accept, reject, deny camera, deny microphone, rotate app, switch app/background, lock screen, end from either side, request expiry, long-running session stability and loss of network.
- Confirm Android 12+ native privacy indicators appear without an in-app duplicate; verify capture stops when the child ends the session, leaves Nyx, or loses signaling for 75 seconds, and the server expires the session after 90 seconds without either participant heartbeat.
- Live media remains disabled until the legal/consent requirements, TURN credentials, usage guard and two-device tests have been verified.

## Session duration and system indicators (updated 2 Nov 2026)

- There is no 10-minute (or other fixed) maximum for an active session.
- The child and guardian each refresh their own `*_last_seen_at` timestamp through the authenticated signaling poll. The server expires a live session if either side is silent for 90 seconds. The Android client stops local capture if signaling has been unavailable for 75 seconds; an ICE disconnection also ends capture.
- `expires_at=0` means no absolute expiry for a live session; request and pre-start acceptance windows continue to use normal finite expiry values.
- Nyx does not show a separate in-app live banner. Android 12+ system privacy indicators are the only live sensor indicator. The live-media flow is unavailable on Android versions below 12.
- The remote camera preview shown to the guardian is the live content itself, not an additional recording indicator.
- A stop action remains available in Family session controls. Explicit stop, leaving Nyx, or loss of connection ends the session.


## System privacy indicators are intentionally retained

- Android's native camera/microphone privacy indicator must remain visible whenever capture is active. This project does not attempt to suppress, cover, spoof, or bypass Android System UI, AppOps, runtime permissions, Privacy Dashboard, or the device-wide camera/microphone Quick Settings controls.
- A child/device user must be able to see which app is using the sensors and must retain the operating-system ability to revoke access or end the session. This is a hard safety requirement, not a configurable product preference.
- Do not add hidden capture, persistent background capture, Accessibility-based permission interference, device-owner tricks to conceal capture, overlays over system indicators, or any workaround intended to prevent the device user from noticing or stopping sensor access.
- There is no fixed duration cap for a live session, but it is still foreground- and connectivity-bound: leaving Nyx ends local capture; a lost participant heartbeat expires the server session. The 90-second heartbeat grace is an inactivity/disconnection timeout, not a scheduled session duration.
- Android's documented privacy indicators are part of the platform transparency model. Android 12+ displays an indicator and lets the user inspect recent camera/microphone use; Quick Settings also provides device-wide camera/microphone controls. See: https://source.android.com/docs/core/permissions/privacy-indicators and https://support.google.com/android/answer/13532937.
