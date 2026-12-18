# ARCHITECTURE — LATCHI WIN PC (Next Generation)

## مبادئ غير قابلة للتفاوض

1. **APK واحد مستقل** — كل شيء داخل التطبيق؛ لا Termux، لا تطبيقات عرض خارجية، لا أوامر.
2. **قرص المستخدم مقدس** — لا حذف، لا استبدال، لا تجاوز أقفال، لا إصلاح دون نسخة وموافقة.
3. **صدق الحالة** — ما لم يُختبر على جهاز يُوسم NOT TESTED؛ لا ادعاء أداء بلا قياس.
4. **هوية مستقلة** — `applicationId: com.latchi.winpc.next`؛ بيانات التطبيق القديم لا تُمسّ.

## نموذج العمليات

```
[Main UI process: com.latchi.winpc.next]
        │  (QMP over app-private unix socket, RFB over unix socket)
        ▼
[VM process: com.latchi.winpc.next:vm]  ← Foreground Service يملك عمر المحرك
        │  JNI
        ▼
[QEMU 7.2.22 embedded engine]
   -display none -vnc unix:<run>/vnc.sock
   -qmp unix:<run>/qmp.sock,server=on,wait=off
```

- دورة حياة Windows مستقلة عن دورة حياة الشاشة (لا Activity تملك المحرك).
- انهيار المحرك لا يُسقط الواجهة: التشخيص يبقى متاحًا.
- VNC على unix socket داخل مساحة التطبيق الخاصة — أبدًا لا `-vnc :1` المفتوح.

## خريطة الحزم (app/src/main/java/com/latchi/winpc/next/)

| الحزمة | المسؤولية | الحالة |
|---|---|---|
| `core.rfb` | عميل RFB/VNC: مصافحة، ترميز Raw/CopyRect، DesktopSize، أحداث إدخال | ✅ (مُنقذة ومُراجعة) |
| `core.qcow2` | فاحص/منشئ qcow2: بنية، بِتات توافق، لقطات، فحص عميق | ✅ (مُنقذة ومُراجعة) |
| `core.qmp` | بروتوكول QMP + قائمة أوامر مسموحة (حدّ أمني صارم) | ✅ جديدة نقية |
| `ui` | الواجهة (شاشة أولى الآن؛ شاشة كاملة VNC لاحقًا) | 🚧 alpha1 |
| `engine` | جسر JNI + إطلاق QEMU في :vm | المرحلة B |
| `runtime` | Foreground Service + RuntimeController | المرحلة B |
| `session` | إدارة الجلسات (stop/cont, savevm/loadvm, استرداد) | المرحلة C |
| `storage` | مدير الأقراص C:/D: + حارس المساحة | المرحلة E |
| `performance` | أوضاع الأداء + قياسات + حراري | المرحلة D |
| `sharing` | المجلد المشترك (WebDAV/HTTP عبر شبكة QEMU) | المرحلة E |
| `remote` | PC CONNECT (USB/Wi-Fi) — بعد استقرار المحلي | المرحلة F |
| `diagnostics` | مركز التشخيص + رموز أخطاء عربية | تدريجي |

## المحرك

QEMU 7.2.22 arm64 من حزمة QubeVM مثبّتة البصمة (engine.lock.json) — تحقق CI يؤكد
البصمات و16KiB alignment وعدم وجود stack تنفيذي. دعم VNC/QMP مؤكد داخل المكتبة
(سلاسل RFB 003.008 + أوامر QMP)، **والتأكيد الوظيفي يكون بالتشغيل على الجهاز في المرحلة B**.

خريطة المفاتيح `latchi-ar-en` مسطّحة (بدون include) — إصلاح مؤكد لكراش سابق:
QEMU ≥7.1 يخرج exit(1) على سطور include القديمة. لا يُسمح بإعادة keymaps بصيغة include.

## سلامة القرص

- قفل حصري على مستوى التطبيق + ملكية عملية VM + يوميات حالة الجلسة + علامة إغلاق نظيف.
- ممنوع روتينيًا: SIGKILL، `file.locking=off`، `cache=unsafe`.
- الإطفاء: `system_powerdown` عبر QMP ← انتظار إغلاق Windows ← خروج QEMU.
- بعد انقطاع غير نظيف: فحص qcow2 كامل قبل أي إقلاع جديد.
