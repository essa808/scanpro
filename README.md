# ScanPro

ماسح مستندات مجاني لأندرويد — مسح، قص، فلاتر، PDF، OCR عربي/إنجليزي أوفلاين، توقيع، مشاركة.

## البناء
- JDK 17 و Android SDK 36 (`compileSdk = 36`, `targetSdk = 35`, `minSdk = 24` أي أندرويد 7 أو أحدث).
- `./gradlew :app:assembleRelease`

## التثبيت
- ثبّت `ScanPro-<date>.apk` على أندرويد 7 أو أحدث.

## التوقيع
- بصمة SHA-1 لمفتاح الإصدار (لازمة لعميل OAuth في Google Cloud): انظر `docs/signing-sha1.txt`.

## ملاحظات
- لا يحتوي التطبيق على إذن إنترنت ولا يجمع أي بيانات.
- Google Drive قادم في الإصدار 1.1 عبر تسجيل الدخول الرسمي (بدون كلمات مرور)، ويحتاج OAuth Client من Google Cloud (انظر `docs/signing-sha1.txt`).
