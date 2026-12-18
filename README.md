# LATCHI WIN PC — Next Generation

تطبيق Android مستقل يشغّل نظام Windows الجاهز (qcow2) على هاتفك بضغطة واحدة — بدون
Termux، بدون RealVNC Viewer، بدون أوامر، بدون root.

An independent Android app that runs your ready Windows qcow2 disk on your phone with
one button — no Termux, no external VNC viewer, no commands, no root.

## لماذا مشروع جديد؟

المشروع القديم (0.4.x، الحزمة `com.latchi.winpc`) **حُذف نهائيًا** بقرار من المالك — بدون
أرشفة. هذا المشروع يُبنى من الصفر بمعمارية جديدة وواجهة جديدة ودورة حياة جديدة، مع
إعادة استخدام وحدات مستقلة مُراجعة فقط (نواة RFB/VNC، فاحص qcow2، عميل QMP، مرجع
المحرك المثبّت، إصلاح خريطة المفاتيح) — كما تنص مواصفة الجيل الجديد.

The retired 0.4.x app was permanently deleted by owner decision (no archive). This is a
fresh project; only reviewed, self-contained units were carried over, as the spec allows.

## الحالة الحالية (1.0.0-alpha1-test — المرحلة A)

| المكوّن | الحالة |
|---|---|
| المشروع المستقل `com.latchi.winpc.next` | ✅ يُبنى |
| المحرك المدمج QEMU 7.2.22 (مرجع مثبّت SHA-256) | ✅ يُغلَّف ويُتحقق منه |
| فاحص qcow2 (التعرف بالمحتوى لا بالامتداد) | ✅ مختبَر على المضيف |
| نواة RFB/VNC + عميل QMP | ✅ مختبَرة على المضيف |
| شاشة أولى: اختيار القرص + التعرف عليه | ✅ مبدئية |
| تشغيل QEMU / شاشة VNC / جلسات | ⛔ لم يُنفَّذ بعد (المرحلة B+) |
| الإقلاع الفعلي على الهاتف | ⛔ NOT TESTED |

كل ما لم يُختبَر على جهاز حقيقي يُوصَف بصراحة `NOT TESTED`.

## البناء

يُبنى APK حصريًا على Codemagic (انظر BUILD.md). لا بُنى محلية.

## الترخيص

GPL-3.0-only (انظر COPYING). الالتزامات الخاصة بـ QEMU والمكوّنات الخارجية في
THIRD_PARTY_LICENSES.md، والمصدر المقابل يُنشر مع كل بناء كأثر CI.
