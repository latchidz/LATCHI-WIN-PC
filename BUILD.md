# BUILD — LATCHI WIN PC (Next Generation)

## مكان البناء الوحيد: Codemagic

لا بُنى محلية ولا توقيع محلي. سير العمل `winpc-owner-test` في codemagic.yaml:

1. تثبيت Android SDK الدقيق (platforms;android-36 + build-tools;36.0.0).
2. تجهيز الموقّع التجريبي المحفوظ (يُرفض توليد بديل عند غياب السر).
3. التحقق من المحرك المثبّت (engine.lock.json: بصمات SHA-256 + فحص ELF) وجلب المصدر المقابل.
4. فحوص حدود المصدر (validate_project.py) واختبارات المضيف للنوى (test_core.py).
5. اختبارات Android/JVM + lint (يفشل البناء عند أي فشل).
6. تجميع APK موقّع بالموقّع التجريبي + تحقق مستقل (verify_apk.py).
7. أدلة: APK + المصدر المقابل + حزمة تحقق + إيصال الموقّع المشفّر.

## التحقق من المضيف محليًا (بدون Android SDK)

```
python3 tools/test_core.py        # compiles the real cores + runs host self-test
python3 tools/validate_project.py # source-boundary checks
```

## التوقيع

موقّع تجريبي محفوظ (انظر ci/test-signer-certificate.json) — نفس شهادة المشروع السابق
المحذوف، لكن applicationId الجديد `com.latchi.winpc.next` يعني أنه تطبيق مستقل:
لا يحدّث التطبيق القديم ولا يمسّ بياناته. التحديثات المستقبلية لهذا التطبيق تتطلب
استمرارية الشهادة.

## ملاحظة حول قفل الاعتمادات

مشروع alpha1 لا يفرض gradle.lockfile بعد (حزمة اعتماداته الدنيا: junit + robolectric +
androidx.test:core للاختبارات فقط، ولا implementation خارجية). يُعاد تفعيل قفل
الاعتمادات وverification-metadata عند استقرار شجرة الاعتمادات (المرحلة B).
