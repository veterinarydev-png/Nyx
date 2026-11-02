# إنشاء مستودع Nyx على GitHub من الصفر

## الحالة الحالية

حساب GitHub الذي يظهر في اتصال ChatGPT هو `veterinarydev-png`. أداة GitHub في الجلسة الحالية تعرض بيانات الحساب، لكن لا تعرض GitHub App installation أو مستودعات مصرحًا بها، كما لا توفر إجراء إنشاء مستودع جديد. لذلك لم أُنشئ مستودعًا وهميًا ولم أرفع المشروع إلى مشروع آخر. هذه الحزمة نظيفة وجاهزة للرفع إلى مستودع جديد.

## 1) أنشئ المستودع

1. افتح [github.com/new](https://github.com/new) وسجّل الدخول إلى الحساب `veterinarydev-png` (أو الحساب الذي تريد امتلاك Nyx عليه).
2. في **Repository name** اكتب `Nyx`.
3. اختر **Private**. لا تختَر Public لأن المشروع يحتوي قرارات ومنطق إدارة ومراقبة أسرية.
4. فعّل **Add a README file** حتى يُنشأ فرع `main` ويمكن فتح Codespaces.
5. لا تضف License أو `.gitignore` من GitHub؛ الحزمة تحتوي ملف `.gitignore` خاصًا بها.
6. اضغط **Create repository**.

## 2) ارفع ملفات المشروع من الهاتف باستخدام Codespaces

1. افتح المستودع الجديد. اختر **Code → Codespaces → Create codespace on main**.
2. في Codespaces افتح Explorer. استخدم **Upload Files** أو اسحب ملف `Nyx_GitHub_Starter.zip` من الهاتف إلى مساحة العمل. اجعل الملف في جذر المستودع، بجانب README الأولي.
3. افتح Terminal في Codespaces ونفّذ:

```bash
mkdir -p /tmp/nyx-source
unzip -q Nyx_GitHub_Starter.zip -d /tmp/nyx-source
cp -a /tmp/nyx-source/. .
rm -f Nyx_GitHub_Starter.zip
git add -A
git status --short
git commit -m "Initial Nyx Android and Cloudflare project"
git push origin main
```

4. تأكد أن جذر المستودع يحتوي `app/`, `server/`, `docs/`, `.github/`, `README.md`, `settings.gradle.kts`، وليس مجلدًا زائدًا اسمه `nyx_cloudcheck` أو `nyx_audit`.
5. افتح تبويب **Actions**. ستجد `Android build`؛ أول Push إلى `main` يشغّل البناء والاختبارات تلقائيًا.
6. بعد نجاح البناء، افتح Workflow run ثم **Artifacts → nyx-debug-apk** لتنزيل نسخة الاختبار.

**ملاحظة Codespaces:** حساب GitHub الشخصي Free يتضمن حصة شهرية مجانية حاليًا قدرها 120 core-hours و15 GB-month؛ عند استهلاك الحصة تتوقف الجلسات القابلة للفوترة ما لم تضف وسيلة دفع وميزانية. لا تضف بطاقة لمجرد إنشاء المستودع. راجع الحصة قبل تشغيل Codespace طويلًا. [التوثيق الرسمي](https://docs.github.com/en/billing/concepts/product-billing/github-codespaces).

## 3) بعد أول Push: أضف أسرار Cloudflare

من المستودع: **Settings → Secrets and variables → Actions → New repository secret**. أضف:

- `CLOUDFLARE_API_TOKEN` — API Token محدود للصلاحيات المطلوبة.
- `CLOUDFLARE_ACCOUNT_ID` — معرّف حساب Cloudflare، وليس كلمة مرور. قيمة الحساب المتصلة حاليًا موجودة في `docs/10-connected-services-status.md`.
- `NYX_SUPER_ADMIN_BOOTSTRAP_SECRET` — قيمة عشوائية طويلة لإنشاء أول Super Admin؛ احذفها بعد نجاح Bootstrap.

لا تضع D1 UUID كسرّ؛ هو موجود في `server/wrangler.toml`. ولا تضف `NYX_ENABLE_R2=true` الآن؛ اترك R2 معطلًا حتى تفعّله يدويًا.

### صلاحيات Cloudflare API Token

أنشئ Token مخصصًا لـ Nyx من **My Profile → API Tokens → Create Token → Custom token**، مع Scope لحساب Nyx فقط. يحتاج النشر صلاحيات Workers Scripts/Workers Admin اللازمة لإنشاء Worker، وD1 Edit. لا تضف R2 Edit إلا عندما تفعّل R2 وتريد أن ينشئ Workflow الـ bucket. لا تستخدم Global API Key. راجع صلاحيات Cloudflare الحالية قبل إنشاء Token لأن أسماء الأدوار تتغير.

بعد إضافة الأسرار، افتح **Actions → Deploy server (Cloudflare) → Run workflow**. يطبق Wrangler المهاجرات وينشر Worker ثم يحاول اختبار `/health`.

## 4) إتاحة مستودع Nyx لتكامل GitHub في ChatGPT

بعد إنشاء المستودع، افتح إعدادات تطبيق GitHub المرتبط من إعدادات ChatGPT وأعد تفويض الحساب الصحيح واختر المستودع `Nyx` ضمن المستودعات المسموح بها. الاتصال الذي ظهر في هذه الجلسة لم يكن لديه GitHub App installations متاحة، ولذلك لم أستطع تنفيذ إنشاء المستودع أو Push نيابةً عنك.

## 5) الأمان

- لا ترفع ملفات JSON لحساب خدمة Firebase، أو مفاتيح JKS، أو `.env`, أو `.dev.vars`, أو Cloudflare API Token.
- لا تجعل المستودع Public.
- لا تمنح GitHub Actions صلاحيات كتابة غير لازمة؛ Workflows الحالية لديها `contents: read` للبناء والنشر.
- لا تشغّل Release APK الموقّع قبل إضافة أسرار التوقيع ومراجعة إعداداتها.
