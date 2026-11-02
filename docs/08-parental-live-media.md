# Nyx — Parental Live Camera & Microphone Sessions

## Status

The consent-based live-session workflow is implemented in the Android client and Cloudflare Worker signaling API. It is **disabled by default** and must not be enabled until the legal team has approved the disclosure, consent language, age/guardian verification policy, and operating jurisdictions.

Both flags must be set explicitly after sign-off:

- `PARENTAL_FEATURE_ENABLED=true`
- `PARENTAL_LIVE_MEDIA_ENABLED=true`

Both remain `false` in `server/wrangler.toml` in this handoff.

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
- The Worker generates short-lived coturn REST credentials using `PARENTAL_TURN_HOST` and `PARENTAL_TURN_SHARED_SECRET` (HMAC-SHA1, 12-minute credential lifetime).
- Configure a production TURN service with UDP 3478 and TLS/TCP 5349 reachable from mobile networks. Store the shared secret as a Cloudflare Worker secret; never put it in Android code or Git.
- Without TURN configuration, `/v1/parent-live/ice-config` intentionally returns 503 and no media session can start.

Suggested setup after TURN infrastructure is provisioned:

```sh
npx wrangler secret put PARENTAL_TURN_HOST
npx wrangler secret put PARENTAL_TURN_SHARED_SECRET
```

Then deploy the Worker with both feature flags still `false`. Confirm the legal approval and guardian-verification process before enabling either flag.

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

- Build Android in GitHub Actions; this workspace did not have Gradle or the project wrapper, so the Android compilation has not been verified here.
- Deploy and test the D1 migration `0007_parental_live_supervision.sql`.
- Provision and test TURN over UDP and TCP/TLS from at least two mobile networks.
- Test on at least two real Android devices: accept, reject, deny camera, deny microphone, rotate app, switch app/background, lock screen, end from either side, request expiry, long-running session stability and disconnect/heartbeat expiry, and loss of network.
- Confirm Android 12+ native privacy indicators appear without an in-app duplicate; verify capture stops when the child ends the session, leaves Nyx, or loses signaling for 75 seconds, and the server expires the session after 90 seconds without either participant heartbeat.
- Legal team must explicitly approve child/guardian disclosure and the live-media consent copy before either feature flag is switched on.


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
