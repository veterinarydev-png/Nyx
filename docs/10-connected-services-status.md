# Nyx — حالة ربط الخدمات الخارجية

**آخر مراجعة:** 3 نوفمبر 2026
**المستودع:** veterinarydev-png/Nyx  
**الحالة الحالية:** تم دمج PR #1 إلى main في 2 نوفمبر 2026.  
**Merge commit:** 27360f920bd9b92b2c91784b28f03e1c4b042315  
**طلب الدمج:** https://github.com/veterinarydev-png/Nyx/pull/1

> هذه الصفحة هي الحالة الحالية. أي ملاحظة قديمة في سجلات التحضير أو الرفع الأولي تفيد أن GitHub غير متصل أو أن Worker/D1 غير منشورين أصبحت تاريخية ولا تصف الوضع الحالي.

## Cloudflare Worker وD1

- الحساب المتصل: Nyx Cloudflare account.
- Worker: nyx-server، منشور على https://nyx-server.nyxapp.workers.dev.
- D1: nyx-db، binding اسمه DB، قاعدة مستقلة عن أي مشروع آخر.
- migrations المطبقة: 0001 حتى 0010، وتم التحقق من سجل الترحيلات باستعلام SQL مباشر.
- PARENTAL_FEATURE_ENABLED=true على Worker الحالي.
- PARENTAL_LIVE_MEDIA_ENABLED=false على Worker الحالي؛ بث الكاميرا/الميكروفون يظل مغلقًا.

## TURN — قاطع الاستخدام المجاني

المصادر الرسمية:
- Cloudflare Realtime pricing: https://developers.cloudflare.com/realtime/sfu/platform/pricing/ — أول 1,000 GB شهريًا مجانية، والرصيد مشترك بين TURN وSFU.
- TURN credential generation: https://developers.cloudflare.com/realtime/turn/generate-credentials/ — بيانات اعتماد قصيرة العمر قابلة للتجديد أثناء جلسة WebRTC.
- TURN FAQ: https://developers.cloudflare.com/realtime/turn/faq/ — أقصى مدة بيانات اعتماد TURN هي 48 ساعة.

التنفيذ المدمج في main والمنشور ضمن Worker v9:
- حد إيقاف Nyx الافتراضي 850,000,000,000 bytes (850 GB)، أي هامش 150 GB قبل حد Realtime المجاني.
- لا يمكن لمتغير بيئة رفع الحد فوق 850 GB؛ يمكنه خفض الحد فقط.
- جميع أجهزة Nyx تستخدم customIdentifier=nyx حتى يجمع الاستعلام استهلاك المنتج في مجموعة واحدة بدل قراءة مجموعة مستخدم واحدة فقط.
- فحص الاستهلاك كل دقيقتين. إذا تعذر التحقق، يمنع Worker إصدار أو تجديد بيانات اتصال جديدة.
- بيانات TURN صالحة 15 دقيقة، ويجددها كل جهاز نشط كل 5 دقائق عبر PeerConnection.setConfiguration.
- إذا بلغ الاستهلاك الحد أو فشل التجديد، يغلق تطبيق Android جلسة البث محليًا ويوقف الكاميرا/الميكروفون.
- هذه حماية تحفظية وليست ضمانًا محاسبيًا مطلقًا؛ تحليلات Cloudflare قد تتأخر أو تكون sampled، كما أن أي استعمال آخر لـ Realtime SFU/TURN في الحساب يستهلك الرصيد المشترك أيضًا.

**حالة النشر:** قاطع TURN وتجديد بيانات الاعتماد منشوران ضمن Worker v9. بث الكاميرا/الميكروفون يظل معطلًا؛ مفاتيح TURN وAnalytics غير موجودة في الحساب، ولن يتم تفعيل البث حتى إعدادها واختبار الاستهلاك والتجديد من جهازين ومراجعة الموافقة.

الأسرار المطلوبة للـ Worker بعد إنشاء TURN key:
- PARENTAL_TURN_KEY_ID
- PARENTAL_TURN_API_TOKEN
- PARENTAL_TURN_ANALYTICS_TOKEN
- NYX_CLOUDFLARE_ACCOUNT_ID (يتم تمريره تلقائيًا من deploy workflow إذا كانت صلاحية الحساب متاحة)

لا تضع هذه القيم في Git أو Android أو المحادثة.

## R2 — تخزين المرفقات والوسائط

- R2 غير مفعّل حاليًا على الحساب.
- طلب قائمة R2 من Cloudflare رجع "Please enable R2 through the Cloudflare Dashboard".
- لا يوجد binding باسم MEDIA_BUCKET على Worker الحالي.
- لذلك رفع وتنزيل الوسائط غير جاهز في الإنتاج، ونقاط API الخاصة بالوسائط يجب أن تبقى مغلقة/ترد بعدم الإتاحة حتى تفعيل R2.

خطوة مطلوبة من مالك الحساب: تفعيل R2 من Cloudflare Dashboard. بعدها استخدم GitHub Actions Variable باسم NYX_ENABLE_R2=true وصلاحية R2 Storage Edit في API Token، ثم شغّل Workflow النشر ليُنشئ bucket باسم nyx-media ويربط MEDIA_BUCKET.

## Firebase / FCM

- إعداد Firebase Android وWorker service account لم يتم بعد.
- قنوات VIP المحلية والكتم حسب المحادثة/المجموعة موجودة في Android.
- توصيل Push الحقيقي لا يزال معتمدًا على إعداد Firebase وFCM:
  - NYX_FIREBASE_API_KEY
  - NYX_FIREBASE_APP_ID
  - NYX_FIREBASE_PROJECT_ID
  - NYX_FIREBASE_SENDER_ID
  - NYX_FCM_SERVICE_ACCOUNT_JSON
- بدون هذه الأسرار لن تكون إشعارات Push الفعلية مضمونة؛ المزامنة الحالية تعتمد على polling.
- لا يرسل Nyx نص الرسالة في Push payload؛ يستخدم payload للتوجيه ثم يجلب محتوى المحادثة بعد فتح التطبيق.

راجع docs/12-firebase-setup-ar.md لإعداد Firebase من الهاتف.

## GitHub

- GitHub connection يعمل، والمستودع الخاص متاح عبر الموصل.
- PR #1 مغلق ومُدمج في main؛ تغييرات الواجهة، Stories، إجراءات المجموعات، إخفاء التفاصيل التقنية، مدد الكتم، قاطع TURN وتجديد بيانات الاعتماد أصبحت في الفرع الأساسي.
- تحقق CI على PR #1 نجح في بناء APK واختبارات الوحدة وفحص السيرفر. تشغيل ما بعد الدمج على main مسجل في https://github.com/veterinarydev-png/Nyx/actions/runs/41508618566.

## Supabase — Nyx backend preparation (3 November 2026)

- تم استخدام المشروع المتاح في الاتصال الحالي فقط: `broklin619@gmail.com's Project`.
- Project ref: `ojvqriovedmweitvooxz`; organization: `llbtfjontmndiooelyhq`; region: `eu-west-1`.
- الحالة: `ACTIVE_HEALTHY`; PostgreSQL 17.11.
- قاعدة Nyx: 26 جدولًا، RLS على كل الجداول، 90 policy، و9 جداول في Realtime.
- Storage: bucket `nyx-media` وbucket `nyx-private-evidence`، والاثنان private.
- Migrations: 8 مطبقة ومسجلة.
- Edge Functions: `nyx-auth`, `nyx-api`, `nyx-admin` — الثلاثة ACTIVE.
- Security Advisor: لا توجد تحذيرات حالية. Performance Advisor يعرض unused-index informational findings؛ لا توجد مؤشرات Foreign Keys غير مفهرسة بعد إضافة الفهارس.
- لم يتم إنشاء أي Auth user أو ترقية Super Admin؛ حسابات Nyx في المشروع الجديد ما زالت صفرًا.
- إعداد SMTP/Email templates وGoogle OAuth وSMS provider وAdmin MFA وFCM ما زال مطلوبًا/غير مثبت باختبارات حقيقية.
- لم يتم تغيير Android أو استيراد بيانات Cloudflare أو تعطيل Worker/D1. Cloudflare ما زال إنتاج Nyx الحالي إلى أن يتم اختبار cutover والرجوع.

روابط:
- Dashboard: https://supabase.com/dashboard/project/ojvqriovedmweitvooxz
- API: `https://ojvqriovedmweitvooxz.supabase.co`
- الوظائف: `/functions/v1/nyx-auth`, `/functions/v1/nyx-api`, `/functions/v1/nyx-admin`
- تفاصيل التنفيذ: [supabase/README.md](../supabase/README.md)

## حزمة استقرار الحسابات المحلية

- كل محادثات الحساب البعيدة أصبحت مرتبطة بنطاق محلي مشتق من عنوان الخادم واسم الحساب؛ بيانات الحسابات الأخرى لا تظهر في المساحة النشطة.
- تمت ترقية SQLite إلى version 4 مع عمود `owner_scope`، وحماية عمليات القراءة والكتابة وOutbox بهذا النطاق.
- تبديل الجلسة وتسجيل الخروج والمسح الطارئ يتزامنون مع قفل Sync، والمسح الطارئ يحاول إلغاء جلسة الخادم وحذف FCM token قبل مسح البيانات المحلية.
- لم يتم التحقق من هذه التغييرات على هاتف حقيقي بعد؛ البناء والاختبارات الأحدث بانتظار نتيجة CI.

## ما هو جاهز وما يحتاج إجراءً خارجيًا

| البند | الحالة |
|---|---|
| Worker v9 + D1 + 10 migrations | منشور ومتحقق من بيانات النشر وسجل D1 |
| حساب Super Admin الحالي | موجود بالفعل، ولم نغير بيانات دخوله |
| واجهة Chats / Groups / Settings وStories | مدمجة في main، CI على PR ناجح |
| Pin / Favorite / VIP / Mute / Group report | موجود في كود Android |
| حد TURN 850GB + التجديد 15/5 دقائق | منشور في Worker v9؛ مفاتيح TURN غير مهيأة |
| R2 media storage | يحتاج تفعيل R2 من Dashboard |
| Firebase/FCM | يحتاج Firebase project وأسرار |
| Live camera/microphone | معطل حتى TURN secrets والاختبارات |
| اختبار قبول على هاتفين حقيقيين | مطلوب |
| Release APK موقّع | يحتاج مفاتيح توقيع محفوظة بأمان |

## الخطوات المتبقية بعد الدمج

1. لا يلزم إعادة نشر قاطع TURN؛ Worker v9 يتضمنه بالفعل. شغّل Workflow النشر مجددًا بعد تفعيل R2 أو إضافة أسرار خدمة معتمدة، مع إبقاء البث الحي مغلقًا.
2. إبقاء PARENTAL_LIVE_MEDIA_ENABLED=false حتى إضافة أسرار TURN الثلاثة والتحقق من استعلام الاستخدام والتجديد وإيقاف الجلسة على جهازين.
3. تفعيل R2 من Cloudflare Dashboard ثم ربط MEDIA_BUCKET وإعادة نشر Worker.
4. إعداد Firebase Android وWorker service-account secrets، ثم اختبار Push على جهازين.
5. لا تفتح البث المباشر أو المرفقات أو Push لمجرد ظهور عناصرها في التصميم؛ يلزم إعداد الخدمة واختبارها أولًا.
