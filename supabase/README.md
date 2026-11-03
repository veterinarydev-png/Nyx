# Nyx on Supabase — hosted backend preparation

**آخر تحديث: 3 نوفمبر 2026**

## الحالة الفعلية للمشروع المستضاف

- Project ref: `ojvqriovedmweitvooxz`
- Region: `eu-west-1` (Ireland), PostgreSQL 17.11
- Dashboard: https://supabase.com/dashboard/project/ojvqriovedmweitvooxz
- API: `https://ojvqriovedmweitvooxz.supabase.co`
- 28 public tables, all 28 protected by RLS.
- 92 RLS policies; no public app table is missing RLS.
- 9 tables in Realtime.
- 2 private Storage buckets: `nyx-media` and `nyx-private-evidence`.
- 12 migrations applied. Security Advisor currently returns no findings.
- Edge Functions: `nyx-auth` ACTIVE v5; `nyx-api` ACTIVE v6; `nyx-admin` ACTIVE v6.
- Generated database types refreshed in `database.types.ts`.

**No production data has been moved.** Auth users, profiles, legacy ID map and import run rows are all still zero. Android still uses Cloudflare as its default and Cloudflare D1/Worker have not been changed. The Android client now has an optional build-time `NYX_SUPABASE_API_BASE_URL` (full function base `https://ojvqriovedmweitvooxz.supabase.co/functions/v1/nyx-api`) and sends the Supabase publishable key only to that project's host. Leave this variable unset until cutover is approved.

## What is implemented

- Supabase Auth wrapper for sign-up/sign-in, refresh, Google ID-token flow, password recovery, email verification, session listing/revocation and account recovery.
- Nyx API Edge Function for chats, sync, requests, groups, messages, stories, Nearby, location shares, media, reports, guardian links, live signalling and device registration.
- Nyx Admin Edge Function with server-side RBAC, MFA AAL2 check, sensitive-read reason logging, append-only audit, user status, roles, reports, group moderation, session revocation, guardian verification and email invitations for ordinary Admins.
- Legacy Android `/v1/admin/*` routes are bridged through `nyx-api` to the new `nyx-admin` function; detailed reads require an explicit reason.
- Super Admin has full application/admin access. Ordinary Admins remain restricted to explicitly granted capabilities.
- Import control: `nyx_legacy_id_map` and `nyx_import_runs`, server-only with RLS.

## External configuration still required

These are hard blockers before claiming production readiness:

1. Configure Auth SMTP and a verified sender domain. Without it, registration/verification, password recovery and Admin invitation delivery cannot be accepted as live.
2. Configure Google OAuth Client ID/Secret, Android package and signing fingerprints before Google sign-in can be tested.
3. Configure an SMS provider and verify Egyptian/international phone OTP delivery if phone login is required.
4. Create the owner Auth account with a verified email/phone, enrol MFA, and only then provision the first `super_admin`. The admin function requires AAL2 and deliberately rejects the old Cloudflare bootstrap secret.
5. Configure Firebase Android credentials and the FCM server secret before push notifications can be tested.
6. Keep live parental camera/microphone disabled until legal approval, TURN, usage guard and consent/device tests are complete.

## Verified Cloudflare source inventory

Read-only review of D1 `nyx-db` found:
- 2 accounts: one `super_admin`, one ordinary user.
- 1 direct conversation, 4 direct messages, 12 sync events.
- 3 legacy token/session rows and 1 registered push token.
- No groups, stories, reports, media assets, parent links, live sessions, Nearby presence or location shares.
- Both D1 accounts have no email, no verified email, no phone, no verified phone and no Google identity.

D1 password hashes and token hashes are not imported into Auth. Old sessions will be revoked/expire and users must re-claim their accounts with a verified contact method and set a new password. See [the detailed Arabic migration plan](../docs/16-supabase-data-migration-plan-ar.md).

## Cutover safety

- Do not change Android's default server URL yet.
- Do not disable Cloudflare Worker/D1.
- Do not import user/message data until the two legacy accounts have been safely linked to verified Supabase Auth identities and the source snapshot is backed up.
- Run row-count, reference, cursor, RLS and device-to-device acceptance tests first.
- Keep D1 intact until the cutover has passed and rollback is no longer needed.

# Nyx on Supabase — hosted backend preparation

**آخر تحديث: 3 نوفمبر 2026**

## الحالة الفعلية للمشروع المستضاف

- Supabase project: `broklin619@gmail.com's Project`
- Project ref: `ojvqriovedmweitvooxz`
- Region: `eu-west-1` (Ireland)
- PostgreSQL: 17.11
- Dashboard: https://supabase.com/dashboard/project/ojvqriovedmweitvooxz
- API base URL: `https://ojvqriovedmweitvooxz.supabase.co`
- Hosted project status: `ACTIVE_HEALTHY`

**الأساس المطبق في قاعدة البيانات:**
- 26 جدولًا في `public`.
- RLS مفعّل على الجداول الـ26 كلها.
- 90 سياسة RLS.
- 9 جداول مشتركة في Realtime.
- Storage buckets عدد 2، والاثنان private: `nyx-media` و`nyx-private-evidence`.
- 8 migrations مطبقة ومسجلة في Supabase.
- Security Advisor: لا توجد تحذيرات حالية.
- لا يوجد مستخدم Auth أو ملف Nyx أو بيانات تطبيق منقولة حتى الآن.

**Edge Functions المنشورة وحالتها ACTIVE:**

| Function | المسؤولية |
| --- | --- |
| `nyx-auth` | التسجيل بالبريد، الدخول باسم المستخدم/البريد، تجديد الجلسة، Google ID-token flow عند إعداد المزود، استعادة كلمة المرور والحساب، تأكيد البريد، إدارة جلسات الأجهزة |
| `nyx-api` | الشات والمزامنة، طلبات المحادثة، المجموعات، الرسائل، Stories، Nearby، مشاركة الموقع، الوسائط، البلاغات، روابط ولي الأمر، إشارات جلسات الإشراف والأجهزة |
| `nyx-admin` | لوحة الإدارة الخلفية: حسابات المستخدمين، الأدوار، المجموعات، البلاغات، سجل التدقيق، جلسات الأجهزة، مراجعة مستندات ولي الأمر وإعدادات النظام |

جميع الوظائف تستخدم تحققًا داخليًا من هوية المستخدم وصلاحياته؛ تم ضبط `verify_jwt = false` على مستوى Gateway لأن الوظائف تستقبل publishable key غير JWT وتتحقق بنفسها من JWT الخاص بجلسة Auth. المفتاح السري/Service Role يظل داخل Edge Functions فقط ولا يوضع في Android.

## ترتيب صلاحيات الإدارة

- `super_admin` هو أعلى دور داخل Nyx وله Full Access من خلال `nyx-admin`.
- `admin` لا يتجاوز القدرات التي يمنحها له Super Admin: `review_reports`, `manage_users`, `manage_groups`.
- لا يمكن للمستخدم العادي تعديل الدور أو حالة الحساب من تطبيق العميل.
- قراءات الإدارة الحساسة تتطلب سببًا وتُسجل في `admin_access_log`، وسجل الإجراءات `admin_audit` append-only.
- `nyx-admin` يشترط مستوى مصادقة MFA من نوع AAL2؛ لا تمنح صلاحية الإدارة لمجرد امتلاك كلمة مرور الحساب.
- لا يوجد Super Admin مهيأ بعد في هذا المشروع؛ قاعدة البيانات لا تحتوي حتى الآن على أي مستخدم Auth. لا تنشئ حسابًا إداريًا افتراضيًا أو bootstrap مفتوحًا. بعد إنشاء حساب المالك وتأكيده، يجب ترقيته بإجراء إداري مضبوط وتفعيل MFA أولًا.

## إعدادات خارجية ما زالت مطلوبة

هذه الإعدادات لا يمكن اعتبارها جاهزة لمجرد نشر Edge Functions:

1. **Email SMTP / Auth templates:** يلزم اعتماد نطاق مرسل وإعداد SMTP موثوق وقوالب رسائل/OTP، ثم اختبار وصول رسالة التسجيل والاسترداد فعليًا.
2. **Google OAuth:** يلزم تفعيل Google provider وإدخال Client ID/Secret الصحيحين في Supabase Auth، وضبط Android package وSHA fingerprints. كود Google ID-token flow موجود، لكن تسجيل الدخول غير معتمد قبل اختبار المزود.
3. **Phone OTP:** رقم الهاتف حاليًا بيانات ملف شخصي بصيغة E.164؛ لم يتم توصيل SMS provider أو اختبار رسالة OTP مصرية، لذلك لا تعتبر مصادقة الهاتف جاهزة.
4. **Admin MFA:** يجب تفعيل TOTP/MFA للحساب الإداري وتسجيل عامل مصادقة ثم اختبار AAL2. الوظيفة الإدارية ترفض AAL1.
5. **FCM:** يتطلب Firebase service account وAndroid Firebase configuration لتشغيل Push حقيقي.
6. **Live parental media:** يظل بث الكاميرا/الميكروفون مغلقًا حتى اعتماد السياسة القانونية وإعداد TURN واختبار جهازين. ربط الإشراف لا يعني تشغيل الاستشعار.
7. **Release secrets:** لا يتم وضع مفاتيح توقيع Android أو أي مفاتيح سرية في Git.

## خريطة الانتقال من Cloudflare

| Cloudflare / D1 / R2 | Supabase |
| --- | --- |
| D1 `users` | `auth.users` + `public.profiles` |
| D1 `tokens` | Supabase Auth sessions + `public.user_sessions` للأجهزة والإلغاء |
| D1 `conversations`, `messages` | PostgreSQL + RLS + Realtime |
| D1 `groups`, `group_members`, `group_messages` | PostgreSQL + RLS |
| D1 `events` | `public.events` |
| D1 `media_assets` + R2 | `public.media_assets` + private Storage |
| Reports / Admin / Audit | PostgreSQL + `nyx-admin` Edge Function |
| Parent links / live signaling | PostgreSQL + Realtime + `nyx-api` |
| Stories / Nearby / location | PostgreSQL + `nyx-api` |
| D1 password/reset/recovery tables | Supabase Auth + private recovery metadata |

## قواعد تشغيل وأمان لا تتغير

1. لا تضع `service_role` أو `sb_secret_...` داخل تطبيق Android أو Git.
2. لا تثق في `user_metadata` لمنح الأدوار؛ الدور يُقرأ من `profiles.role` فقط.
3. لا تنقل البيانات قبل أخذ backup متسق من D1/R2 والتحقق من جميع الجداول والعلاقات والمرفقات.
4. حوّل timestamps من milliseconds في D1 إلى UTC `timestamptz`.
5. احتفظ بمعرفات UUID الأصلية للمستخدمين والمحادثات والمجموعات والرسائل حيث يمكن ذلك؛ إنشاء Auth users يحتاج خطة ربط UUID مدروسة، ولا تُجرِ import عشوائيًا.
6. نفّذ cutover تجريبيًا مع إمكانية rollback؛ لا توقف Worker أو D1 قبل نجاح اختبارات جهازين على الأقل.
7. لا تنقل recovery codes أو password hashes القديمة إلى جداول عامة؛ اربط المستخدمين عبر تدفق Auth مع إعادة تعيين كلمة المرور عند الحاجة.

## ملفات التشغيل

- `config.toml`: project ref وإعدادات نشر الوظائف الثلاث.
- `migrations/`: مخطط PostgreSQL والسياسات والجلسات وحدود محاولات الدخول والتدقيق.
- `functions/nyx-auth/`: طبقة المصادقة.
- `functions/nyx-api/`: وظائف التطبيق.
- `functions/nyx-admin/`: الإدارة والتدقيق الحساس.

## ما لم يحدث حتى الآن

- لم يتم تغيير عنوان الخادم الافتراضي داخل Android.
- لم يتم استيراد مستخدمي D1 أو رسائلهم أو ملفات R2.
- لم يتم تعطيل Cloudflare Worker أو D1.
- لا توجد بيانات مستخدمين حقيقية في Supabase بعد.
- وظائف Supabase الثلاث منشورة، لكن لا نعلن الجاهزية الإنتاجية قبل إعداد SMTP/Google/SMS/MFA/FCM واختبارات end-to-end على أجهزة حقيقية.

