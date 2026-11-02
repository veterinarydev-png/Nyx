# Nyx — حالة ربط الخدمات الخارجية

**آخر مراجعة:** 2 نوفمبر 2026

## Cloudflare

- الاتصال بالحساب نجح.
- تم إنشاء D1 database مستقلة باسم `nyx-db`.
- Database ID: `095c7a1f-90f3-408c-a1c2-807b07f95a1f`.
- Region الذي اختاره Cloudflare: `EEUR`.
- لا توجد Workers scripts منشورة في الحساب وقت الفحص.
- R2 غير مفعّل على الحساب؛ محاولة قراءة قائمة R2 رجعت `Please enable R2 through the Cloudflare Dashboard`.
- لم تُطبق migrations على D1 بعد، ولم يُنشر Worker؛ لذلك لا يوجد عنوان API نهائي يمكن إدخاله في Android الآن.

## Supabase

- اتصال Supabase نجح، والـ organization المتاحة على Free plan.
- المشروع `aleef-platform` يحتوي schema خاصًا بإدارة عيادات بيطرية وملاك حيوانات ومواعيد وزيارات ورسائل عيادة؛ ليس Nyx.
- المشروع `fanni-car` يحتوي schema خاصًا بحجوزات/خدمات سيارات؛ ليس Nyx.
- لم يتم تعديل أي من المشروعين أو قراءة صفوف بيانات المستخدمين.
- قرار Nyx الحالي هو Cloudflare Worker + D1 + R2، لذلك لا نستخدم Supabase كقاعدة ثانية لنفس البيانات. إنشاء مشروع Supabase جديد لـ Nyx سيعني تغييرًا معماريًا غير مطلوب حاليًا.

## GitHub وFirebase

- GitHub connector لم يُرجع حسابًا مؤهلًا في آخر محاولة (`link_id must identify an eligible linked account`). لا يمكننا حتى الآن الوصول إلى repository Nyx أو تشغيل Actions من خلال الاتصال الحالي.
- لا توجد أداة Firebase متصلة في الجلسة. يلزم إعداد Firebase project وAndroid app package `com.nyx.app` قبل تفعيل FCM.

## الخطوات المتبقية

1. إعادة ربط GitHub بالحساب الذي يحتوي مستودع Nyx، ومنحه وصولًا للمستودع الصحيح.
2. إضافة GitHub Actions Secrets: `CLOUDFLARE_API_TOKEN`, `CLOUDFLARE_ACCOUNT_ID`. صلاحيات التوكن: Workers Scripts Edit وD1 Edit.
3. تشغيل `Deploy server (Cloudflare)` لتطبيق migrations على D1 ونشر Worker.
4. لتفعيل المرفقات: تفعيل R2 من Cloudflare Dashboard، ثم إضافة `R2 Storage Edit` للتوكن وGitHub Actions Variable `NYX_ENABLE_R2=true`.
5. إنشاء Firebase project وتسجيل Android app ثم إضافة FCM secrets قبل بناء APK مع الإشعارات.
6. بعد النشر، نسخ Worker URL إلى إعدادات الخادم في Nyx أو ضبطه كقيمة افتراضية بعد تأكيد العنوان.

**مهم:** إنشاء D1 تم بنجاح، لكنه فارغ حتى تشغيل migrations. لا توجد بيانات مستخدمين أو رسائل، ولم يتم نشر Worker أو APK.


## حالة الاتصالات والتحضير للمستودع الجديد — 2 نوفمبر 2026

- GitHub identity الظاهر في جلسة الربط: `veterinarydev-png`. بيانات GitHub المتاحة تسمح بمعرفة الحساب، لكن لا توجد GitHub App installations/مستودعات مُصرح بها حاليًا من خلال الموصل؛ لذلك لم يُنشأ مستودع أو يُرفع كود من خلال الموصل. يلزم إنشاء مستودع Private يدويًا أولًا ثم منح تكامل GitHub حق الوصول إليه.
- Cloudflare account المتصل يملك حسابًا واحدًا، ومعرّفه `f50008a95f4a8c20baf8d9d62179b6f2`. قاعدة D1 المخصصة لـ Nyx منشأة بالفعل باسم `nyx-db` ومعرّف `095c7a1f-90f3-408c-a1c2-807b07f95a1f` في المنطقة `EEUR`. القاعدة تم التحقق من وجودها لكنها لا تحتوي جداول التطبيق بعد؛ المهاجرات ستُطبق من GitHub Actions.
- R2 غير مُفعّل على الحساب حاليًا؛ لا تُنشئ أو تُربط Bucket قبل تفعيل R2 من لوحة Cloudflare. اترك `NYX_ENABLE_R2` غير مضبوط أو `false` حتى يفعّله المستخدم.
- Supabase متصل لكن المشروعات المتاحة (`aleef-platform` و`fanni-car`) ليست Nyx. لا تستخدمها ولا تنشئ مشروع Supabase لـ Nyx في هذه المرحلة؛ المكدس المعتمد هو Cloudflare Worker + D1، وR2 اختياري للوسائط.
- Firebase غير مربوط بعد. خدمة FCM اختيارية وبلا تكلفة على خطة Firebase Spark حسب صفحة التسعير الرسمية؛ يلزم إنشاء Firebase Project وتسجيل Android package `com.nyx.app` ثم إضافة أسرار GitHub وCloudflare الموضحة في `docs/12-firebase-setup-ar.md`.
