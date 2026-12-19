# TEST REPORT — LATCHI WIN PC (Next Generation)

قاعدة التقرير: نفرّق بدقة بين UNIT TEST PASSED / BUILD PASSED / DEVICE TEST PASSED /
WINDOWS DESKTOP VERIFIED / NOT TESTED. لا يُوصَف أي شيء لم يُختبر على جهاز حقيقي بأنه مؤكد.

## 1.0.0-alpha3-test (المرحلة B: النسخ وتشغيل المحرك وعرض VNC المدمج)

| البند | الحالة |
|---|---|
| التعرف على قرص المستخدم win10.qcow2 على الجهاز | DEVICE TEST PASSED (تم التأكيد بنجاح على جهاز المستخدم في alpha2: 30 GiB, v3, clean, lazy_refcounts) |
| اختبارات المضيف لنوى البروتوكول (RFB/QCOW2 v2+v3/QMP) | UNIT TEST PASSED (40 assertion، انظر verification/core-tests.json) |
| استخراج ملفات البيوس والتحقق منها | CODE VERIFIED |
| بناء جسر JNI وإعداد معاملات الإقلاع المطابقة لـ Termux | CODE VERIFIED |
| واجهة النسخ الذري مع عداد السرعة والنسبة الحقيقية | CODE VERIFIED |
| نافذة VncView المدمجة مع تصيير RFB واللمس | CODE VERIFIED |
| إقلاع Windows / الوصول لسطح المكتب داخل التطبيق | AWAITING DEVICE TEST |
| الجلسات/الأداء المتقدم/التخزين/المشاركة/PC CONNECT | NOT TESTED — لم تُنفَّذ بعد |

## 1.0.0-alpha2-test (فاحص QCOW2 الموسع + تقارير التشخيص)

| البند | الحالة |
|---|---|
| اختبارات المضيف لنوى البروتوكول (RFB/QCOW2 v2+v3/QMP) | UNIT TEST PASSED (40 assertion، انظر verification/core-tests.json) |
| اختبار صور QCOW2 حقيقية منشأة بـ QEMU (v2, v3 header=112, lazy_refcounts, dirty) | UNIT TEST PASSED |
| اختبار Robolectric لشاشة البداية وزر الاختيار | يُسجَّل في نتائج CI |
| بناء APK arm64-v8a + تحقق التوقيع والمكتبات والبصمات | BUILD gate في CI (verify_apk.py) |
| التعرف على قرص المستخدم win10.qcow2 على الجهاز | AWAITING DEVICE TEST |
| حماية ملف Download الأصلي للقراءة فقط | CODE VERIFIED |
| تشغيل المحرك فعليًا على جهاز | NOT TESTED |
| إقلاع Windows / الوصول لسطح المكتب | NOT TESTED |
| VNC/QMP وظيفيًا على الجهاز | NOT TESTED |
| الجلسات/الأداء/التخزين/المشاركة/PC CONNECT | NOT TESTED — لم تُنفَّذ بعد |

## 1.0.0-alpha1-test (المرحلة A)

| البند | الحالة |
|---|---|
| اختبارات المضيف لنوى البروتوكول (RFB/QCOW2/QMP) | UNIT TEST PASSED (انظر verification/core-tests.json) |
| اختبار Robolectric لشاشة البداية | يُسجَّل في نتائج CI |
| بناء APK arm64-v8a + تحقق التوقيع والمكتبات والبصمات | BUILD gate في CI (verify_apk.py) |
| تشغيل المحرك فعليًا على جهاز | NOT TESTED |
| إقلاع Windows / الوصول لسطح المكتب | NOT TESTED |
| VNC/QMP وظيفيًا على الجهاز | NOT TESTED |
| الجلسات/الأداء/التخزين/المشاركة/PC CONNECT | NOT TESTED — لم تُنفَّذ بعد |

تُلحق نتائج بناء CI لهذا الملف تلقائيًا (tools/package_legal.py).
