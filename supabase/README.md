# Nyx on Supabase — migration foundation

This folder is the foundation for moving Nyx from the current Cloudflare Worker + D1 + R2 backend to a dedicated Supabase project.

## Current status

- The existing Cloudflare backend remains the production backend until the replacement is implemented and verified.
- The initial PostgreSQL migration defines the account/profile, conversation, message, group, event, media, moderation, parental-supervision, story, nearby-presence, live-location, and push-device data model.
- Supabase Auth is intended to own credentials, phone/email OTP verification, refresh tokens, and user sessions.
- PostgreSQL RLS is enabled for every public application table. Role fields are deliberately not writable by app clients.
- The `nyx-media` Storage bucket is private and limits files to 25 MiB and the current Nyx media MIME allow-list.
- This migration has **not** been applied to a hosted project yet. A dedicated `nyx-platform` project could not be created because the connected Supabase integration returned a permission error for the required project-cost check.
- Neither of the two existing Supabase projects was modified; they are used by other apps.

## Migration map

| Current Cloudflare/D1 concern | Supabase destination |
| --- | --- |
| D1 `users` | `auth.users` + `public.profiles` |
| D1 `tokens` | Supabase Auth sessions + `public.user_sessions` device metadata |
| D1 `conversations`, `messages` | PostgreSQL tables + Realtime |
| D1 `groups`, `group_members`, `group_messages` | PostgreSQL tables + RLS |
| D1 `events` | `public.events` sync feed |
| D1 `media_assets` + R2 | `public.media_assets` + private Storage bucket |
| Reports/admin/audit | PostgreSQL tables + privileged Edge Function workflows |
| Parent links/live signals | PostgreSQL tables + RLS + Realtime |
| Stories/Nearby/location sharing | PostgreSQL tables + RLS + Realtime |
| D1 email/reset code tables | Supabase Auth verification and recovery flows |

## Important implementation rules

1. **Do not expose the service-role/secret key in Android.** The Android app may use only the Supabase publishable key.
2. **Do not trust user metadata for authorization.** User metadata supplies optional profile fields only. Roles are database-controlled.
3. **Do not port the old API by blindly replacing D1 calls.** Several old routes perform multi-step authorization, event creation, push delivery, moderation audit, and retention work. Port them to Edge Functions / Postgres transactions and test each operation.
4. **Never cut over before data migration and end-to-end QA.** Existing UUID identifiers are portable, but D1 millisecond timestamps need conversion to PostgreSQL timestamps. Migrate in a consistent snapshot and verify row counts, foreign keys, membership, media references, and sync cursors.
5. **SMS delivery still requires an SMS provider** configured in Supabase Auth. Phone OTP cannot be considered live until a real Egyptian/international number has received and verified a message.
6. The private bucket expects object keys to begin with the owner's UUID, e.g. `<user-uuid>/<asset-uuid>`. A matching `media_assets` row is required before a download is authorized.

## Next implementation phases

- Provision the dedicated hosted project and apply migrations.
- Configure Auth providers, SMS delivery, email SMTP, redirect/deep links, OTP expiry and rate limits.
- Implement and test Edge Functions for registration/phone OTP, login, profile, conversations, groups, messages, sync, media, push, moderation/admin, parental controls/live signaling, Nearby and live location.
- Add a secure Android Supabase client and replace the current Worker API client incrementally.
- Build a one-time D1-to-Postgres/R2 data migration with backup, consistency checks and rollback.
- Run RLS/security advisors and end-to-end tests before switching production traffic.
