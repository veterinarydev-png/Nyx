# Nyx — Supabase backend

آخر تحديث: 4 نوفمبر 2026

## حالة المشروع المستضاف

- Supabase project ref: `ojvqriovedmweitvooxz`
- Dashboard: https://supabase.com/dashboard/project/ojvqriovedmweitvooxz
- Project URL: https://ojvqriovedmweitvooxz.supabase.co
- Region: `eu-west-1` (Ireland)
- Status: `ACTIVE_HEALTHY`
- PostgreSQL: 17.11
- Applied migrations: 12
- Public tables: 28 — RLS enabled on all 28
- RLS policies: 92
- Private Storage buckets: 2 (`nyx-media`, `nyx-private-evidence`)
- Realtime tables: 9
- Auth users / Nyx profiles imported: 0 / 0

Security Advisor: no current findings. Performance Advisor currently reports unused-index informational notices; this is expected before app traffic and is not treated as a security issue.

## Deployed Edge Functions

| Function | Status | Version | Purpose |
| --- | --- | ---: | --- |
| `nyx-auth` | ACTIVE | 6 | Registration, login, refresh, Google ID-token flow, email verification, password/account recovery, session revocation |
| `nyx-api` | ACTIVE | 7 | Sync, direct chat, requests, groups, group messages, stories, Nearby, location shares, media, reports, guardian links, live signalling, device registration |
| `nyx-admin` | ACTIVE | 7 | Admin dashboard API, role/capability checks, user status/profile actions, report moderation, group moderation, audit and sensitive reads |

All three functions are deployed from the repository sources. Gateway JWT verification is disabled because these functions implement their own authentication; `nyx-api` and `nyx-admin` validate the bearer session themselves, and public auth routes apply their own validation/rate limits. Keep Supabase secret/service-role credentials server-side only.

## Admin access model

- `super_admin`: full Nyx administration, including sensitive user/account and conversation review, role assignment, system flags, audit, and guardian-evidence review.
- `admin`: only explicitly granted capabilities: `review_reports`, `manage_users`, `manage_groups`.
- Admin endpoints require MFA AAL2. A password-only/AAL1 session is not enough.
- Sensitive reads require a reason and are written to `admin_access_log`; administrative changes are written to append-only `admin_audit`.
- No Super Admin has been provisioned yet. The project has zero Auth users, so owner account creation, MFA enrolment, and secure Super Admin provisioning remain a required first-run operation. No default admin password or open bootstrap route is created.

## Android integration — deliberately not cut over

Android is still configured to use Cloudflare by default:

`https://nyx-server.nyxapp.workers.dev`

The app already supports the build-time override `NYX_SUPABASE_API_BASE_URL`. For a Supabase test/release build, set it to:

`https://ojvqriovedmweitvooxz.supabase.co/functions/v1/nyx-api`

The manual GitHub Actions workflow `.github/workflows/supabase-staging.yml` builds a separate debug APK pointed at this Supabase project; it does not change the production default. The Android app sends the public publishable key only when the request host matches this Supabase project. The publishable key is not a service secret. Do not put any Supabase secret/service-role key in Android or Git.

**Do not set the override for the production release until the cutover checklist passes.** Cloudflare Worker, D1 and R2 remain intact and are the rollback source.

## External setup still required

These are real blockers; deployment alone does not configure third-party providers:

1. Auth SMTP, verified sender domain and working email templates/OTP.
2. Google OAuth provider, Client ID/Secret, Android package and signing SHA fingerprints.
3. SMS provider and tested phone OTP delivery if phone-based verification/login is required.
4. First owner Auth account, verified contact method, MFA/TOTP enrolment and controlled `super_admin` provisioning.
5. Firebase Android configuration and server-side FCM credentials for push notifications.
6. TURN infrastructure and explicit policy/consent review before enabling parental live camera/microphone.
7. Production Android signing secrets in GitHub Actions if a signed release APK/AAB is required.

The available Supabase connector does not expose secret-management or Auth-provider configuration controls in this session. Do not assume these settings are configured until tested in the dashboard/provider.

## Cloudflare migration policy

- No D1 users, messages, tokens, R2 objects or other production data have been imported.
- Old Cloudflare password hashes and bearer tokens are not copied into Supabase Auth.
- Legacy users must reclaim/link their accounts through a verified contact method and establish new credentials.
- Keep the D1/R2 source snapshot and rollback path until a full device-to-device acceptance test passes.
- Preserve IDs where safe, convert D1 millisecond timestamps to UTC `timestamptz`, and verify all foreign keys, media references, sync cursors and counts.
- Never disable Cloudflare or change the Android default server URL as part of preparation.

See [the cutover checklist](./CUTOVER_CHECKLIST.md) before switching traffic.


## Gateway-only Data API and current feature gates

The Android client talks to Nyx Edge Functions; it does not use public PostgREST tables
directly. The `nyx_gateway_access_lockdown` migration revokes `anon` and `authenticated`
table/sequence access in `public`. Keep client data access behind `nyx-api`,
`nyx-auth`, and `nyx-admin`; use the service role only inside Edge Functions.

The app's current parental live-media and guardian child-message routes fail closed with
HTTP 503 until the consent flow, audited read endpoints, TURN relay, and service configuration
are complete. Do not set `PARENTAL_FEATURE_ENABLED` or
`PARENTAL_LIVE_MEDIA_ENABLED` to `true` yet.

FCM tokens can be registered, but this backend version does not send Firebase HTTP v1
notifications yet. Push delivery remains incomplete. Keep Firebase service-account
credentials server-side only; never add them to Android BuildConfig, GitHub Actions artifacts,
or the repository.

The schema now includes append-only `parent_data_access_log` for any future verified
guardian reads. The table has no direct `anon` or `authenticated` grants.
