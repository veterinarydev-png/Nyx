# Nyx Supabase backend migration — status and rollout

## Decision

Move toward one Supabase backend for Nyx rather than maintaining duplicate auth/data paths across Supabase and Cloudflare. Supabase Auth owns identity and OTPs; PostgreSQL + RLS owns application data; Edge Functions own workflows that need transaction boundaries, service credentials, rate limiting, push integration or privileged moderation; Supabase Storage owns private media.

## Repository audit

The current app is not a small CRUD client. The Cloudflare Worker/D1 service includes account registration/login and recovery, Google auth, sessions/devices, direct conversations and requests, messages and sync events, groups and group membership, stories, media upload/download, reports, admin RBAC/audit, parental links and live supervision signaling, Nearby presence and location shares, plus Firebase push integration. These behaviors must be migrated, not silently dropped.

## Work completed in this foundation commit

- Added a Supabase PostgreSQL schema covering all current D1 domain areas.
- Enabled RLS on all public app tables with owner/member-oriented policies.
- Restricted profile updates to display fields; app clients cannot alter roles or account status.
- Added private helpers whose authorization subject is always `auth.uid()`.
- Added an auth.users trigger to mirror Auth email/phone verification state into profiles while never reading role from user metadata.
- Created a private Storage bucket and path/member-based access policies.
- Added core chat tables to Supabase Realtime where the hosted publication exists.

## Not yet complete

This commit does **not** claim the app has been moved or that the Android build can use Supabase yet. The hosted project could not be provisioned because the connected Supabase integration denied the project-cost permission check. No existing Supabase project was modified. Edge Function business logic, Android SDK wiring, provider configuration, and D1 data import remain necessary.

## Cutover safety

Keep the current Cloudflare backend active until all replacement routes pass tests. Do not remove D1 data, disable the Worker, or update the Android production endpoint until a verified backup, data import, RLS tests, media validation, push tests, and rollback plan are complete.
