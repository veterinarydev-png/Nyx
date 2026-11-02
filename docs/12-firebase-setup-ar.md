# إعداد Firebase Cloud Messaging (FCM) لـ Nyx — خطوة بخطوة من الهاتف

## قبل البدء

- استخدم حساب Google تملكه وتستطيع الوصول إليه لاحقًا.
- لا تحتاج بطاقة بنكية لتفعيل Firebase Cloud Messaging؛ خدمة FCM نفسها مدرجة ضمن منتجات Firebase المجانية (Spark/no-cost). لا تفعّل Blaze ولا تضف بطاقة لمجرد الإشعارات. [Firebase pricing](https://firebase.google.com/pricing).
- اسم الحزمة ثابت وحساس لحالة الأحرف: **`com.nyx.app`**. لا تسجّل `com.Nyx.app` أو اسمًا مختلفًا.
- في نسخة Nyx الحالية، Firebase يُهيّأ من أربعة قيم BuildConfig عبر GitHub Actions؛ **لا نستخدم Google Services Gradle plugin ولا نحتاج وضع `google-services.json` داخل Git**. حمّل ملف الإعداد فقط لاستخراج القيم منه، ثم احفظه خارج المستودع واحذفه بعد ذلك أو احتفظ به في مكان آمن.

## A) إنشاء مشروع Firebase

1. افتح [Firebase Console](https://console.firebase.google.com/).
2. سجّل الدخول بحساب Google.
3. اضغط **Create a project / إنشاء مشروع**.
4. اكتب اسمًا مثل `Nyx` أو `Nyx-Production`.
5. Google Analytics اختياري بالنسبة إلى إرسال إشعارات FCM؛ يمكنك إيقافه الآن لتقليل خطوات الإعداد، أو تفعيله إن أردت تقارير Analytics.
6. اضغط **Create project** وانتظر انتهاء التجهيز.

## B) تسجيل تطبيق Android

1. من Overview اضغط أيقونة Android أو **Add app**.
2. في **Android package name** اكتب بالضبط: `com.nyx.app`.
3. App nickname: `Nyx Android` (اختياري).
4. SHA-1 غير مطلوب لإرسال FCM الأساسي؛ نضيفه لاحقًا عند الحاجة لميزات Google تعتمد على توقيع التطبيق.
5. اضغط **Register app**.
6. اضغط **Download google-services.json** واحفظه في الهاتف. لا ترفعه على GitHub ولا ترسله في المحادثة.

## C) استخراج أربعة إعدادات Android من الملف

افتح `google-services.json` بمحرر نصوص أو عارض JSON على الهاتف. لا تشارك محتواه. استخرج القيم التالية من المسارات المذكورة:

| GitHub Actions Secret | حقل JSON |
|---|---|
| `NYX_FIREBASE_API_KEY` | `client[0].api_key[0].current_key` |
| `NYX_FIREBASE_APP_ID` | `client[0].client_info.mobilesdk_app_id` |
| `NYX_FIREBASE_PROJECT_ID` | `project_info.project_id` |
| `NYX_FIREBASE_SENDER_ID` | `project_info.project_number` |

إذا كان الملف يحتوي أكثر من عنصر داخل `client[]`، اختر العنصر الذي يحمل `client_info.android_client_info.package_name` بالقيمة `com.nyx.app`. لا تستخدم قيمة project number بدل project ID: الأول هو Sender ID والثاني هو Project ID.

## D) تفعيل FCM HTTP v1

1. في Firebase Console افتح ⚙ **Project settings → Cloud Messaging**.
2. راجع قسم **Firebase Cloud Messaging API (V1)**. إذا ظهر زر Enable ففعّله.
3. لو طلب منك Google Cloud Console، افتح APIs & Services → Library وتأكد من تفعيل **Firebase Cloud Messaging API** للمشروع نفسه.

## E) إنشاء مفتاح خدمة الإرسال للسيرفر

Nyx Worker يرسل الإشعارات من Cloudflare، لذلك يحتاج Service Account JSON على الخادم فقط.

1. في Firebase Console افتح ⚙ **Project settings → Service accounts**.
2. اترك اختيار Firebase Admin SDK، ثم اضغط **Generate new private key**.
3. أكد الإنشاء، وسيُنزل ملف JSON. هذا الملف يحتوي `private_key`؛ اعتبره سرًا شديد الحساسية. لا تضعه في Android ولا Git ولا ترسله في ChatGPT.
4. احتفظ بنسخة مؤقتة على جهاز آمن.
5. افتح [Google Cloud IAM](https://console.cloud.google.com/iam-admin/iam) بنفس المشروع. ابحث عن service account الموجود في JSON داخل `client_email`.
6. تأكد أن لديه دور **Firebase Cloud Messaging API Admin** (`roles/firebasecloudmessaging.admin`) على مشروع Nyx. لا تمنح Owner أو Editor على مستوى المشروع إذا كان دور FCM المخصص كافيًا. قد يكون الدور متاحًا بالفعل؛ لا تضف دورًا مكررًا. [FCM IAM roles](https://cloud.google.com/iam/docs/roles-permissions/firebasecloudmessaging).

## F) أضف القيم إلى GitHub

بعد إنشاء مستودع Nyx ورفع الملفات:

1. افتح مستودع `Nyx` على GitHub.
2. Settings → Secrets and variables → Actions → **New repository secret**.
3. أضف أربعة أسرار Android كل واحد على حدة:
   - `NYX_FIREBASE_API_KEY`
   - `NYX_FIREBASE_APP_ID`
   - `NYX_FIREBASE_PROJECT_ID`
   - `NYX_FIREBASE_SENDER_ID`
4. أنشئ Secret خامسًا باسم `NYX_FCM_SERVICE_ACCOUNT_JSON`.
5. افتح ملف Service Account JSON على الهاتف، انسخ **محتوى الملف كاملًا** من أول `{` إلى آخر `}`، والصقه في قيمة السر. لا تضف علامات اقتباس حول JSON ولا تضعه في README أو Variables العامة. احفظ السر.
6. بعد الحفظ، احذف نسخة JSON من مجلد Downloads أو انقلها لخزنة كلمات مرور/ملفات مشفرة. لا تحذفها قبل التأكد أن GitHub secret حُفظ.

## G) إعادة بناء التطبيق ونشر Worker

1. GitHub → Actions → **Android build** → Run workflow، أو اعمل commit صغيرًا إلى `main`.
2. بعد نجاح البناء، نزّل Artifact `nyx-debug-apk` وثبّته.
3. GitHub → Actions → **Deploy server (Cloudflare)** → Run workflow. سيقرأ `NYX_FCM_SERVICE_ACCOUNT_JSON` كـ GitHub secret ثم يمرره إلى Cloudflare Worker Secret باسم `FCM_SERVICE_ACCOUNT_JSON`.
4. عند إضافة أي نسخة جديدة من Service Account، استبدل GitHub secret ثم أعد تشغيل Deploy workflow.

## H) اختبار الإشعارات

1. ثبّت APK على هاتف Android يحتوي Google Play Services. FCM clients تتطلب جهاز Android 7+ مع Google Play Store أو emulator فيه Google APIs.
2. افتح Nyx واسمح بإذن الإشعارات عند الطلب (Android 13+). عند الرفض، المزامنة داخل التطبيق تظل تعمل لكن إشعارات النظام لن تظهر.
3. أنشئ حسابين على جهازين، سجل الدخول في كل جهاز، ثم نفّذ حدثًا يرسل إشعارًا (رسالة أو دعوة مجموعة) واترك الجهاز المستقبِل في الخلفية.
4. افحص Cloudflare Worker logs وFirebase Cloud Messaging reports عند عدم وصول الإشعار.

## أكثر المشاكل شيوعًا

- **Missing registration / package mismatch:** راجع أن Android package هو `com.nyx.app` وأن APK مبني بنفس إعداد Firebase.
- **Sender ID غير صحيح:** استخدم `project_info.project_number` لا `project_id`.
- **401/403 من FCM:** تأكد من تفعيل FCM HTTP v1، وأن `client_email` لديه دور FCM API Admin على المشروع الصحيح، وأن JSON كامل وصالح.
- **الإشعار لا يظهر لكن لا يوجد خطأ:** افحص إذن `POST_NOTIFICATIONS` على Android 13+ وقناة الإشعارات في إعدادات الهاتف.
- **لا يوجد Token:** افتح التطبيق بعد البناء مع قيم Firebase الأربع مضبوطة في GitHub Secrets؛ Firebase اختياري في الكود وإذا غابت القيم لن يهيئ SDK.

## ملاحظات أمان

- `google-services.json` يحتوي معرفات Firebase للتطبيق، لكنه غير مطلوب في Git لهذا المشروع؛ ملفات `.gitignore` تمنع رفعه بالخطأ.
- **Service Account JSON هو السر الحقيقي**؛ لا تضعه في APK أو BuildConfig أو مستودع Git. لا تشاركه في المحادثة.
- FCM لا ينقل محتوى الرسالة في payload داخل Nyx؛ الخادم يرسل بيانات توجيه فقط.
- FCM نفسه مجاني حسب Firebase pricing؛ خدمات Google Cloud أخرى أو تخزين الملفات أو استخدامات مدفوعة خارج FCM قد تتطلب Billing.
