# Changelog — LATCHI WIN PC (Next Generation)

## 1.0.0-alpha3-test (versionCode 3) — المرحلة B: مسار النسخ الآمن وتشغيل محرك QEMU وعرض VNC المدمج

**العربية**

- تنفيذ مسار النسخ الآمن المستقل من SAF إلى مساحة التطبيق الخاصة مع شريط تقدم حقيقي وحساب السرعة والبيانات المنقولة.
- حماية القرص الأصلي في Download للقراءة فقط بشكل دائم وتجهيز نسخة العمل `win10.qcow2` بالتحقق الذري.
- بناء وتضمين جسر JNI للمحرك واستخراج ملفات البيوس تلقائياً (`bios-256k.bin`, `vgabios-stdvga.bin`, `kvmvapic.bin`).
- تشغيل محرك QEMU في مسار خلفي مخصص بنفس إعدادات Termux المرجعية المؤكدة (`-m 2048 -smp 2 -drive file=...,format=qcow2,if=ide -vga std -net nic -net user`).
- عميل عرض VNC مدمج عبر `SurfaceView` باستخدام بروتوكول RFB المُنقذ، يعرض ويندوز داخل التطبيق مباشرة دون الحاجة لأي تطبيق خارجي مثل RealVNC أو Termux.
- دعم إدخال اللمس ونقرات الماوس ولوحة المفاتيح الافتراضية مع زر لإيقاف التشغيل الآمن عبر بروتوكول QMP.

**English**

- Phase B milestone: App-private safe disk copy with real progress, transfer speed, and atomic rename.
- Original file in Download strictly preserved read-only; working copy prepared in isolated app storage.
- Pinned JNI engine bridge (`VMExecutor`) and automated BIOS rom extraction (`bios-256k.bin`, `vgabios-stdvga.bin`, `kvmvapic.bin`).
- QEMU execution on dedicated background thread matching proven reference Termux parameters (`-m 2048 -smp 2 -drive file=...,format=qcow2,if=ide -vga std -net nic -net user`).
- Embedded in-app VNC display via `SurfaceView` using verified `RfbProtocol` core (no external RealVNC / Termux required).
- Integrated touch/mouse translation, soft keyboard support, and safe ACPI shutdown dialog.

## 1.0.0-alpha2-test (versionCode 2) — إصلاح فاحص QCOW2 وتشخيص الأقراص

**العربية**

- إصلاح شرط رفض الأقراص الحقيقي: دعم ترويسات QCOW2 v3 الحديثة (`header_length >= 104` بما فيها 112 بايت الناتجة عن QEMU 4.2+ و7.x).
- دعم أقراص QCOW2 الإصدار 2 (`compat=0.10`، ترويسة 72 بايت) بالكامل.
- توسيع الحد الأقصى للسعة الافتراضية المقبولة إلى 512 غيغابايت (`MediaSpec.DISK_BYTES = 512 GiB`).
- قبول جداول L1 الموسعة (`l1Size >= expectedL1`).
- تجاهل بِتات التوافق الآمنة غير المعروفة بأمان وفق مواصفة QCOW2 القياسية بدلاً من الرفض العشوائي.
- إظهار علامة الإغلاق غير النظيف (`dirty bit`) بصدق مع السماح بفتح القرص (يقوم QEMU بفحصها تلقائيًا).
- تسجيل تفاصيل تقنية دقيقة ومحددة عند الرفض بدلاً من رسالة عامة غامضة.
- إضافة زر «تصدير تقرير التشخيص» في الواجهة لنسخ التقرير الشامل للحافظة ومشاركته بضغطة واحدة.
- إظهار حالة «جاري فحص قرص ويندوز…» فور اختيار الملف.
- التأكيد المطلق على حماية الملف الأصلي في مجلد Download للقراءة فقط دون أي تعديل أو إصلاح تلقائي.

**English**

- Fix QCOW2 rejection root cause: support modern QCOW2 v3 headers (`header_length >= 104`, including 112 bytes written by QEMU 4.2+ / 7.x).
- Full support for QCOW2 Version 2 images (`compat=0.10`, 72-byte headers).
- Raised maximum virtual capacity limit to 512 GiB (`MediaSpec.DISK_BYTES = 512 GiB`).
- Allow expanded L1 tables (`l1Size >= expectedL1`).
- Safe compatible feature bits safely ignored per standard QCOW2 specification.
- Honest dirty bit reporting (unclean shutdown) without rejecting valid images.
- Specific, detailed technical error messages instead of generic rejection codes.
- Added "Export Diagnostic Report" button in UI (copies to clipboard and triggers share sheet).
- Immediate "Inspecting Windows disk…" feedback upon SAF file pick.
- Explicit read-only protection of original file in Download directory.

## 1.0.0-alpha1-test (versionCode 1) — المرحلة A: الأساس

**العربية**

- مشروع Android جديد كليًا ومستقل (`com.latchi.winpc.next`) بقرار مالك: المشروع القديم
  (0.4.x) حُذف نهائيًا بدون أرشفة، ولم يُنقل منه إلا وحدات مستقلة مُراجعة.
- نوى مُنقذة ومُراجعة مع اختبارات مضيف: عميل RFB/VNC (Raw/CopyRect/DesktopSize)،
  فاحص qcow2 (التعرف بالمحتوى، قبول lazy_refcounts، رفض backing/تشفير/بِتات مجهولة)،
  وبروتوكول QMP جديد نقي بقائمة أوامر مسموحة صارمة.
- شاشة أولى حقيقية: اختيار قرص Windows الجاهز عبر SAF وفحص ترويسته وعرض النتيجة
  (الحجم الافتراضي، علامة الإغلاق النظيف، lazy_refcounts، اللقطات) — بلا ادعاء تشغيل.
- المحرك QEMU 7.2.22 نفسه (مرجع مثبّت البصمة) يُغلَّف ويُتحقق منه في CI.
- خريطة مفاتيح latchi-ar-en المسطّحة منقولة (إصلاح كراش include المؤكد سابقًا).
- CI جديد كامل على المستودع الجديد: بناء + اختبارات + تحقق APK + مصدر مقابل.
- لم يُنفَّذ بعد: إطلاق QEMU، شاشة VNC ملء الشاشة، الجلسات، الأداء — المراحل B+.

**English**

- Brand-new independent Android project (`com.latchi.winpc.next`) by owner decision:
  the retired 0.4.x project was permanently deleted (no archive); only reviewed,
  self-contained units were carried over.
- Salvaged, reviewed cores with host tests: RFB/VNC client (Raw/CopyRect/DesktopSize),
  qcow2 validator (content-based, lazy_refcounts accepted, backing/encryption/unknown
  bits rejected), and a clean QMP protocol core with a strict command allowlist.
- Real first-run screen: pick the ready Windows disk via SAF, parse its header, show
  facts (virtual capacity, clean-shutdown flag, lazy_refcounts, snapshots) — no boot claims.
- Same pinned QEMU 7.2.22 engine, packaged and verified in CI; flat latchi-ar-en
  keymap carried over (confirmed fix for the include-line crash).
- New CI on the fresh repository: build + tests + APK verification + corresponding source.
- Not implemented yet: QEMU launch, fullscreen VNC display, sessions, performance — Phase B+.
