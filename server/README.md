# Nyx server (Cloudflare Worker + D1)

> **الحالة الحالية (2 نوفمبر 2026):** Worker `nyx-server` منشور على `https://nyx-server.nyxapp.workers.dev` ومربوط بقاعدة `nyx-db`، وتم تطبيق migrations من `0001` إلى `0008`. Android يستخدم هذا العنوان افتراضيًا. R2 وFirebase/FCM مؤجلان عمدًا؛ لذلك مسارات رفع الوسائط ترجع 503 والإشعارات الفورية غير مفعّلة، بينما بقية واجهات D1 الأساسية متاحة. الإشراف الأبوي يظل مغلقًا حتى الاعتماد القانوني.

سيرفر مجاني بيتنشر من GitHub Actions، من غير ما تشغّل أي حاجة على جهازك.
الكود كله في `src/index.js` (من غير مكتبات) وقاعدة البيانات في `migrations/`.

## النشر (مرة واحدة)

1. اعمل حساب مجاني على Cloudflare.
2. من لوحة Cloudflare افتح **Workers & Pages** مرة واحدة، واختار اسم الـ `workers.dev` لو طلبه منك (لازم قبل أول نشر).
3. انسخ **Account ID** (بيظهر في لوحة Workers & Pages).
4. اعمل **API Token** مخصص (Custom Token) بصلاحيات `Workers Admin` و`D1: Edit` على حساب Cloudflare الخاص بـ Nyx. إنشاء Worker جديد قد يتطلب `Workers Admin`؛ لا تستخدم Global API Key. أضف `R2 Storage: Edit` فقط عند تفعيل R2.
5. في الـ repo على GitHub: Settings ← Secrets and variables ← Actions، وأضف سرّين:
   `CLOUDFLARE_API_TOKEN` و `CLOUDFLARE_ACCOUNT_ID`.
6. Actions ← **Deploy server (Cloudflare)** ← Run workflow.
7. افتح ملخص الـ run: هتلاقي عنوان السيرفر (`https://nyx-server....workers.dev`).
8. في التطبيق: الإعدادات ← السيرفر ← الصق العنوان ← **إنشاء حساب**.

الـ workflow يلاقي قاعدة `nyx-db` المخصصة لـ Nyx أو ينشئها، يطبّق كل الـ migrations، ويضبط الأسرار الاختيارية الموجودة في GitHub Secrets ثم ينشر. قاعدة Nyx المستقلة تم إنشاؤها بالفعل على Cloudflare D1؛ لا تستخدم أي قاعدة تخص مشروعًا آخر.

### تخزين الوسائط والإشعارات

- الوسائط تحتاج Cloudflare R2 مفعّلًا على الحساب، ثم GitHub Actions Variable باسم `NYX_ENABLE_R2=true` وAPI Token بصلاحية `R2 Storage: Edit`. عندها ينشئ الـ workflow bucket باسم `nyx-media` ويضيف binding باسم `MEDIA_BUCKET`. قبل التفعيل يظل Worker قادرًا على تشغيل بقية API، بينما ترد نقاط الوسائط بـ HTTP 503. الحد الحالي 25 MB للملف، والأنواع المسموحة مضبوطة في `src/extended.js`.
- لتشغيل الإشعارات الفورية: أضف GitHub Actions secret باسم `NYX_FCM_SERVICE_ACCOUNT_JSON` يحتوي JSON لحساب خدمة Firebase مع صلاحية Firebase Cloud Messaging. سيحفظه الـ workflow كـ Worker secret `FCM_SERVICE_ACCOUNT_JSON`. وعلى Android أضف `NYX_FIREBASE_API_KEY`, `NYX_FIREBASE_APP_ID`, `NYX_FIREBASE_PROJECT_ID`, `NYX_FIREBASE_SENDER_ID` كـ GitHub Secrets.
- لو مفاتيح Firebase غير موجودة، التطبيق يظل يعمل لكن FCM غير مفعّل؛ المزامنة الحالية تظل متاحة.

### تهيئة أول Super Admin

1. أضف GitHub Actions secret باسم `NYX_SUPER_ADMIN_BOOTSTRAP_SECRET` بطول 32 حرفًا عشوائيًا على الأقل، ثم أعد نشر Worker.
2. أنشئ حساب Nyx عاديًا وسجّل الدخول به من الهاتف.
3. افتح ميزات Nyx ← الإدارة ← تهيئة أول Super Admin، وأدخل السر مرة واحدة. الـ Worker يسمح بعملية تهيئة واحدة فقط.
4. بعد نجاحها، احذف السر من GitHub Secrets وأعد نشر Worker. لا تشارك هذا السر ولا تحفظه داخل التطبيق.

ميزة الإشراف الأبوي تظل مغلقة (`PARENTAL_FEATURE_ENABLED=false`) حتى يعتمد الفريق القانوني النصوص والإجراءات المطلوبة. قبول الربط وحده لا يكفي؛ يلزم تحقق Super Admin من صفة ولي الأمر قبل عرض بيانات القاصر.

## الواجهات (v1)

| الطلب | الوظيفة |
| --- | --- |
| `POST /v1/register` | إنشاء حساب `{username, password, display_name}` |
| `POST /v1/login` | دخول `{username, password}`؛ 5 محاولات فاشلة لكل حساب/IP خلال 15 دقيقة، مع حد IP إضافي |
| `POST /v1/logout` | إلغاء الجلسة الحالية فورًا من الخادم |
| `POST /v1/logout-all` | إلغاء كل جلسات الحساب من كل الأجهزة |
| `GET /v1/users/lookup?username=` | هل المستخدم موجود |
| `POST /v1/requests` | طلب محادثة `{username}` (لازم الطرف التاني يقبل) |
| `POST /v1/requests/:id/respond` | `{action: accept / reject / block}` |
| `POST /v1/messages` | إرسال رسالة (آمن لإعادة المحاولة بـ `client_id`) |
| `POST /v1/messages/:id/edit` | تعديل خلال 15 دقيقة |
| `POST /v1/messages/:id/delete` | حذف للجميع خلال 2 يوم و12 ساعة |
| `GET /v1/sync?cursor=N` | كل الأحداث الجديدة بعد المؤشر |

## حدود لازم تعرفها

- **الخطة المجانية:** حدود الطلبات اليومية والـ CPU لكل طلب حسب صفحة أسعار Cloudflare (راجعها قبل الاعتماد عليها). التطبيق بيسأل السيرفر كل 4 ثواني وهو مفتوح، يعني حوالي 21 ألف طلب في اليوم للجهاز المفتوح باستمرار، فالسيرفر ده مناسب لتجربة عدد صغير من الأجهزة. الحل لاحقًا: Durable Objects (WebSocket) أو إشعارات FCM.
- **تشفير كلمة المرور:** PBKDF2 بـ 100 ألف دورة. لازم اختبار زمن الدخول واستهلاك CPU على Cloudflare قبل فتح التسجيل العام.
- **Rate Limiting لتسجيل الدخول:** مفعّل في Worker باستخدام D1. الحد 5 محاولات فاشلة لكل username+IP خلال 15 دقيقة، وبعدها حظر 15 دقيقة؛ ويوجد حد إضافي 20 محاولة فاشلة لكل IP لحماية عدة حسابات. القيم قابلة للمراجعة مع الاختبار الفعلي.
- **مفيش تشفير طرف-لطرف:** الرسائل مقروءة على السيرفر (ده قرارك في المرجع). مالك السيرفر يشوفها من قاعدة البيانات.
- جدول `events` بيكبر ولا بيتنضف. مناسب للتجربة، ويحتاج تنظيف دوري لاحقًا.
- الجلسات تنتهي بعد 30 يومًا، ويمكن إلغاء جلسة واحدة أو كل جلسات الحساب. التوكن على Android مشفّر بمفتاح Android Keystore.
- توجد endpoints وواجهات أولية للجروبات والوسائط والبلاغات وAdmin/Super Admin وFCM. تشغيل الوسائط يتطلب R2، وتشغيل الإشعارات يتطلب مفاتيح Firebase. يلزم اختبار تكامل فعلي قبل الاعتماد الإنتاجي.
- **تجربة مغلقة بس** لحد قرار الفريق القانوني في الحد الأدنى للسن وسياسة القاصرين.
- الإشراف الأبوي متوقف عمدًا في جميع مساراته طالما `PARENTAL_FEATURE_ENABLED=false`؛ يمكن لـ Super Admin مراجعة محادثات Nyx من مسارات الإدارة العامة دون تشغيل ميزة الإشراف الأبوي.


## تفاصيل حزمة الميزات الكبرى

راجع `../docs/06-major-features-implementation.md` لتفاصيل المجموعات والوسائط والبلاغات والإدارة والإشعارات، وإعداد الأسرار الخارجية وحدود النسخة الحالية.

## مسارات الميزات الكبرى

| المسار | الوظيفة | الصلاحية الأساسية |
|---|---|---|
| `GET/POST /v1/groups` | قائمة المجموعات وإنشاء مجموعة | مستخدم مسجل |
| `/v1/groups/:id/members` | عرض وإدارة الأعضاء والأدوار | عضو/مشرف مجموعة |
| `/v1/groups/:id/messages` | قراءة وإرسال رسائل المجموعة | عضو مجموعة |
| `POST /v1/media/upload` و`GET /v1/media/:id` | رفع وتنزيل ملف عبر R2 | عضو المحادثة/المجموعة |
| `POST /v1/reports` | إنشاء بلاغ | مستخدم مسجل مع تحقق العضوية |
| `GET /v1/admin/reports` | قائمة البلاغات | Admin بصلاحية `review_reports` أو Super Admin |
| `GET /v1/admin/reports/:id/context` | معاينة الدليل المحدد في البلاغ فقط | Admin بصلاحية `review_reports` أو Super Admin |
| `/v1/admin/*` | إدارة ومراجعة حسب الدور والصلاحيات | حسب RBAC؛ قراءة المحادثات الكاملة Super Admin فقط |
| `/v1/parent-links/*` | ربط ولي الأمر ومراجعة القاصر | مغلق حتى اعتماد قانوني وتشغيل flag |

عند الإبلاغ عن رسالة، يحفظ Nyx لقطة دليل أصلية داخل سجل البلاغ حتى لا تضيع إذا حذف المستخدم الرسالة أو حُذفت المجموعة. هذه اللقطة لا تفتح سجل المحادثة كاملًا للأدمن العادي.
