# Nyx — التحقق والتشغيل قبل الاختبار على الهاتف

**التاريخ:** 2 نوفمبر 2026  
**النطاق:** حزمة الميزات الكبرى فوق Android + Cloudflare Worker + D1 + R2 + FCM.

## نتائج تحقق محلية تمت

- `node --check server/src/index.js` — ناجح.
- `node --check server/src/extended.js` — ناجح.
- `node --check server/src/fcm.js` — ناجح.
- تطبيق كل ملفات `server/migrations/*.sql` بالترتيب على SQLite فارغة مع تفعيل Foreign Keys — ناجح.
- XML parse لجميع موارد Android — ناجح.
- مراجعة ثابتة لعدد 147 مقطع SQL مباشر داخل `prepare()` باستخدام SQLite EXPLAIN — المقاطع المباشرة الصالحة التي تمكّن المحلل من التقاطها نجحت؛ بعض عبارات SQL المركبة من strings متعددة لا يغطيها الاختبار الآلي.

## ما لم يتم اختباره هنا

- لم يتم تشغيل `gradle :app:assembleDebug` أو `:app:testDebugUnitTest`؛ لا يوجد Gradle distribution أو Android SDK في بيئة الفحص.
- تم إنشاء قاعدة D1 مستقلة باسم `nyx-db` على حساب Cloudflare المتصل بتاريخ 2 نوفمبر 2026 (Database ID: `095c7a1f-90f3-408c-a1c2-807b07f95a1f`, Region: `EEUR`). لم تُطبّق عليها migrations بعد، ولم يُنشر Worker.
- R2 غير مفعّل على الحساب حتى وقت الفحص؛ يمكن نشر Worker بدون MEDIA_BUCKET، لكن مرفقات الوسائط ستظل معطلة حتى تفعيل R2.
- لم يتم ربط Firebase حقيقي أو إرسال FCM فعلي.
- لم يتم تنفيذ E2E على جهازين، ولا اختبار Screenshot/Screen Recording/Split Screen فعليًا على جهاز Android.

## إعداد البيئة

### Cloudflare

1. أضف GitHub Actions Secrets: `CLOUDFLARE_API_TOKEN` و`CLOUDFLARE_ACCOUNT_ID`. الـ D1 `nyx-db` تم إنشاؤه مسبقًا في الحساب المتصل، والـ workflow سيكتشفه ويطبق migrations.
2. تأكد أن صلاحيات API Token تشمل Workers Scripts Edit وD1 Edit. أضف R2 Storage Edit فقط عند تفعيل R2.
3. شغّل workflow `Deploy server (Cloudflare)` يدويًا. يطبق migrations على `nyx-db` وينشر Worker. افتراضيًا يتخطى R2؛ بعد تفعيل R2 على Cloudflare أضف GitHub Actions Variable باسم `NYX_ENABLE_R2=true` ليُنشئ bucket `nyx-media` ويربطه.
4. تحقق من `/health` ومن وجود D1 binding باسم `DB`. يظهر R2 binding باسم `MEDIA_BUCKET` فقط عندما تكون قيمة `NYX_ENABLE_R2=true`.

### Firebase / Push

1. أنشئ Android app في Firebase بالـ package `com.nyx.app`.
2. ضع `NYX_FIREBASE_API_KEY`, `NYX_FIREBASE_APP_ID`, `NYX_FIREBASE_PROJECT_ID`, `NYX_FIREBASE_SENDER_ID` في GitHub Secrets.
3. ضع service account JSON في `NYX_FCM_SERVICE_ACCOUNT_JSON`؛ الـ deploy workflow يحوله إلى Worker secret باسم `FCM_SERVICE_ACCOUNT_JSON`.
4. أعد بناء Debug APK. وافق على إذن Notifications في Android 13+.
5. سجل حسابين من جهازين، وأرسل رسالة ثم مجموعة؛ تأكد أن الإشعار لا يحتوي نص الرسالة ويفتح المحادثة أو المجموعة الصحيحة.

### أول Super Admin

1. أضف `NYX_SUPER_ADMIN_BOOTSTRAP_SECRET` مؤقتًا في GitHub Actions Secrets ثم أعد نشر Worker.
2. أنشئ حسابًا عاديًا من التطبيق وسجّل الدخول به.
3. افتح ميزات Nyx ← الإدارة، واستخدم سر التهيئة لمرة واحدة.
4. بعد نجاح التهيئة، احذف Secret من GitHub وأعد نشر Worker. لا تحتفظ به داخل التطبيق أو المستودع.
5. أنشئ Admin عاديًا من لوحة Super Admin وحدد صلاحياته، ثم اختبر أن أي محاولة للوصول إلى `/v1/admin/conversations/*` أو `/v1/admin/users/:id` بحساب Admin عادي تُرفض.

## اختبارات قبول مقترحة

- تسجيل حسابين، قبول طلب محادثة، تبادل رسائل نصية ومرفق أقل من 25MB.
- محاولة رفع MIME غير مسموح أو ملف أكبر من 25MB؛ يجب رفضه من الخادم حتى لو تم تجاوز فحص الهاتف.
- إنشاء مجموعة من 3 حسابات، إضافة عضو، ترقية Admin مجموعة، خفضه، نقل الملكية، مغادرة عضو، وحذف المجموعة.
- التأكد أن المستخدم غير العضو لا يستطيع قراءة رسائل المجموعة أو تنزيل مرفقاتها.
- الإبلاغ عن محادثة، وعن رسالة مباشرة محددة، وعن رسالة مجموعة؛ Admin ذو `review_reports` يرى الدليل المحدد فقط وليس سجل المحادثة الكامل.
- التأكد أن Super Admin وحده يقرأ المحادثات كاملة وبيانات المستخدمين الحساسة وسجل الإدارة، وأن كل عملية قراءة حساسة تظهر في `admin_audit`.
- اختبار تعليق جلسة مستخدم؛ يجب إبطال كل Tokens وحذف FCM device tokens.
- اختبار 5 محاولات فاشلة خلال 15 دقيقة للحساب+IP، ثم حد IP الإضافي 20؛ نجاح تسجيل الدخول لحساب آخر لا يصفر حد IP العام.
- اختبار FLAG_SECURE من Screenshot وScreen Recording والتطبيقات الأخيرة وSplit Screen على أجهزة فعلية.
- اختبار بث الإشراف على Android 12+: رفض/قبول الطلب، رفض أذونات النظام، غياب مؤشر Nyx الإضافي، ظهور مؤشرات Android الأصلية وإمكانية فتح لوحة الخصوصية ومعرفة التطبيق المستخدم، اختبار تعطيل Camera/Microphone من Quick Settings، استمرار جلسة لأكثر من 30 دقيقة دون حد زمني ثابت، إنهاء يدوي، مغادرة التطبيق، قطع اتصال أحد الطرفين، انتهاء heartbeat خلال 90 ثانية.
- التأكد أن الإشراف الأبوي يظل مرفوضًا من الخادم طالما `PARENTAL_FEATURE_ENABLED=false`، حتى لو ظهرت أي روابط قديمة.

## بوابة الإصدار

لا تُعتبر هذه الحزمة إصدارًا إنتاجيًا قبل نجاح بناء APK وE2E على جهازين، وربط Cloudflare وFirebase، ومراجعة الصلاحيات من مختبر مستقل، واعتماد الفريق القانوني لميزات القاصرين وشروط الاستخدام والخصوصية. لا يوجد تشفير طرف-لطرف في هذه النسخة، وفق قرار المشروع الحالي.
