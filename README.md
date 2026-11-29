# Ossi Launcher

لانشر خفيف وسريع للفاير ستيك (Fire OS 8): صور من عندك كخلفية، ساعة وتاريخ، وتطبيقاتك المفضّلة بس.

## التنزيل
آخر نسخة دايماً على هالرابط (بينفع بتطبيق Downloader):

```
https://github.com/azadiapk-tech/ossi-launcher/releases/latest/download/OssiLauncher.apk
```

## أول تشغيل (مرة وحدة بس، عن طريق ADB)
فعّل ADB-Debugging بالفاير ستيك، وبعدين ابعت هالأوامر (من Squiffix ADB أو من اللابتوب):

```
adb shell appops set com.ossi.launcher SYSTEM_ALERT_WINDOW allow
adb shell settings put secure enabled_accessibility_services com.ossi.launcher/com.ossi.launcher.HomeWatchService
adb shell settings put secure accessibility_enabled 1
```

- الأمر الأول: بيسمح للانشر يشتغل لحالو بعد تشغيل الجهاز.
- الأمرين التانيين: بيخلّو زر Home يفتح Ossi Launcher بدل شاشة أمازون.

للرجوع لشاشة أمازون:
```
adb shell settings put secure enabled_accessibility_services ""
```

## التحديث
اللانشر بيشيّك لحالو على GitHub كل كم ساعة. إذا في نسخة جديدة، بيطلع زر **تحديث جديد** بالشريط اللي فوق: بتضغطو، بينزل التحديث وبيفتح شاشة التثبيت.

## الاستعمال
- **OK** على تطبيق: بيفتحو. الزر الكبير **افتح Ossi TV** بيفتح Ossi TV مباشرة.
- **ضغطة طويلة على OK** أو زر **☰** على تطبيق بالرئيسية: تقديم / تأخير / إزالة.
- **تطبيقاتي** أو **+**: ضغطة طويلة على أي تطبيق لتضيفو للرئيسية أو تشيلو.
- **صوري**: بيطلعلك عنوان، افتحو بمتصفح الموبايل (نفس الواي فاي) وارفع صور، احذف، أو غيّر وقت التبديل.
- زر **⏩** بالريموت: الصورة اللي بعدها.

## البناء
كل `push` على `main` بيبني APK موقّع عن طريق GitHub Actions وبينزّلو كـ Release.
