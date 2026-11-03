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

