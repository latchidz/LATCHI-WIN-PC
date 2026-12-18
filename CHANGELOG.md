# Changelog — LATCHI WIN PC (Next Generation)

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
