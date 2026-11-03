> **الحالة الحالية — 3 نوفمبر 2026:** المشروع الحالي `ojvqriovedmweitvooxz` أصبح جاهزًا من ناحية بنية PostgreSQL وRLS وStorage وRealtime والوظائف الخلفية. يوجد 28 جدولًا، و92 سياسة RLS، و9 جداول Realtime، و2 private buckets، و12 migration مطبقة، و11 migrations. الوظائف الثلاث ACTIVE: `nyx-auth` v5 و`nyx-api` v5 و`nyx-admin` v5. تم ربط مسارات إدارة Android القديمة بالوظيفة الجديدة، وإضافة دعوات Admin بالبريد وسبب إلزامي للقراءات الحساسة. **لم يتم نقل بيانات D1 أو تحويل Android أو إيقاف Cloudflare. تم تجهيز Android لإرسال الـ publishable key فقط إلى نطاق Supabase الصحيح، ويمكن بناءه بعنوان Supabase اختياري؛ عنوان Cloudflare يظل الافتراضي.** راجع [README](../supabase/README.md) و[خطة الترحيل العربية](./16-supabase-data-migration-plan-ar.md) للأرقام الفعلية ومتطلبات SMTP/MFA/OAuth/SMS/FCM.
>
> **تحديث الحالة — 3 نوفمبر 2026:** تم لاحقًا توصيل المشروع الحالي `ojvqriovedmweitvooxz` (منظمة `llbtfjontmndiooelyhq`، `eu-west-1`) وتطبيق 8 migrations. قاعدة البيانات الآن بها 26 جدولًا، وRLS على جميعها، و90 policy، و9 جداول Realtime، و2 private Storage buckets. تم نشر Edge Functions الثلاث `nyx-auth`, `nyx-api`, `nyx-admin` وحالتها ACTIVE. أصبحت فقرات هذا المستند التي تقول إن المشروع لم يُنشأ أو إن migrations لم تُطبق ملاحظات تاريخية من مرحلة سابقة وليست الحالة الفعلية الحالية. Android ما زال يستخدم Cloudflare، ولم يتم نقل بيانات D1/R2 أو تحويل الإنتاج بعد. راجع [supabase/README.md](../supabase/README.md) للحالة الدقيقة والمتطلبات الخارجية المتبقية.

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
