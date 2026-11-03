# Nyx Supabase cutover checklist

This checklist is intentionally separate from backend preparation. Do not switch production traffic until every required item is checked.

## 1. Account and authentication
- [ ] Confirm the intended Supabase project and billing/ownership.
- [ ] Configure SMTP and verify real registration, email OTP, password reset and invitation delivery.
- [ ] Configure Google OAuth and test on a signed Android build.
- [ ] Configure SMS only if phone OTP is a product requirement; test Egyptian carrier delivery.
- [ ] Create the owner account, verify its contact method, enrol TOTP MFA and securely provision the first `super_admin`.
- [ ] Verify an AAL1 admin request is denied and an AAL2 request is accepted.

## 2. Backend acceptance
- [ ] Test `nyx-auth`: register, verify, login, refresh, reset, recovery, logout and revoke-other-sessions.
- [ ] Test `nyx-api`: direct chat, request accept/reject/block, message edit/delete, sync cursor, groups, stories, Nearby, location sharing, media, reports, guardian links and device registration.
- [ ] Test `nyx-admin`: capability restrictions, role changes, suspended-account rejection, report moderation, sensitive-read reason and immutable audit.
- [ ] Verify RLS with two unrelated users and a suspended user; no cross-account reads/writes.
- [ ] Verify private media cannot be read without an authorized signed URL.
- [ ] Run two-device acceptance tests and inspect Edge Function/Postgres/Auth/Storage logs.

## 3. External services
- [ ] Configure and test Firebase/FCM.
- [ ] Configure TURN and obtain explicit legal/product approval before enabling live parental media.
- [ ] Verify monitoring, backups, retention and incident/rollback procedures.

## 4. Data migration
- [ ] Take consistent D1 and R2 backups; record checksums and source row counts.
- [ ] Map legacy account IDs to verified Auth identities without importing old password hashes or bearer tokens.
- [ ] Import users/profiles, conversations, messages, events, groups, reports and media metadata in dependency order.
- [ ] Transfer R2 media to private Storage and verify object hashes/references.
- [ ] Compare source/destination counts, IDs, foreign keys, timestamps, sync cursors and unread state.
- [ ] Revoke legacy sessions and require account re-claim/password reset where appropriate.

## 5. Controlled cutover
- [ ] Build a non-production Android variant with `NYX_SUPABASE_API_BASE_URL=https://ojvqriovedmweitvooxz.supabase.co/functions/v1/nyx-api`.
- [ ] Test upgrade/install, login, offline queue, sync, media, push and account switching.
- [ ] Prepare rollback build/config that points to Cloudflare.
- [ ] Freeze writes briefly, perform final delta import, verify counts, then switch a small test cohort.
- [ ] Monitor errors and data consistency before increasing traffic.
- [ ] Keep Cloudflare Worker, D1 and R2 available until the rollback window closes.

## Current status (4 November 2026)

Backend schema and three Edge Functions are deployed. The app still defaults to Cloudflare. No production data has been imported. SMTP/OAuth/SMS/MFA/FCM setup and end-to-end acceptance tests remain outstanding. Therefore the project is **prepared, not production-cut-over**.
