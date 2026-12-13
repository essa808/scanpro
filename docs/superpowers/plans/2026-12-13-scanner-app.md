# ScanPro MVP (v1) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build a signed Android APK of ScanPro v1: camera scanning, perspective crop, filters, multi-page PDF with optional password, offline Arabic/English OCR, finger signature overlay, library, and sharing — fully offline with no ads and no Google password collection.

**Architecture:** Single-module Kotlin Android app (XML Views, Material 3), plain Activities, Room for the document index, files in app-private storage, CameraX for capture, PDFBox-Android for PDF, Tesseract4Android for OCR, FileProvider for sharing. All image processing happens in a small set of pure/IO-focused helpers (`QuadGeometry`, `PageCodecs`, `ImageOps`, `Filters`, `PageRenderer`, `PdfPageLayout`) that stay testable and independent of UI.

**Tech Stack:** Kotlin 2.0.21, AGP 8.11.1, Gradle 8.14.3 (cached), JDK 17 (`~/.qoder/tools/jdk17/jdk-17.0.21+9`), compileSdk 36, targetSdk 35, minSdk 24, CameraX 1.4.1, Room 2.7.1 (kapt), PDFBox-Android 2.0.27.0, Tesseract4Android 4.7.0 (via JitPack), coroutines 1.9.0.

**Spec:** `docs/superpowers/specs/2026-12-13-scanner-app-design.md`

## Global Constraints

- Package/applicationId: `com.essa.scanpro`; app name `ScanPro`.
- minSdk 24, targetSdk 35, compileSdk 36, Java/Kotlin target 17.
- v1 has **no INTERNET permission**, no ads, no analytics, no Google password fields.
- Default UI language Arabic (RTL); English via `values-en`; all user-visible text in `strings.xml`.
- Only app-private storage is written; sharing only through FileProvider authority `${applicationId}.fileprovider`.
- Max 100 pages per document (`DocumentRepository.MAX_PAGES`).
- Deletion always asks for confirmation and deletes files plus DB rows.
- Not a git repository yet; Task 0 initializes a **local-only** repo for checkpoint commits (no remote).
- Every build/test command runs in Git Bash with:
  `export JAVA_HOME="$HOME/.qoder/tools/jdk17/jdk-17.0.21+9"; export PATH="$JAVA_HOME/bin:$PATH"; export ANDROID_HOME="$LOCALAPPDATA/Android/Sdk"`

---

### Task 0: Project scaffold and first build

**Files:**
- Create: `.gitignore`, `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `local.properties`
- Create: `app/build.gradle.kts`, `app/proguard-rules.pro`
- Create: `app/src/main/AndroidManifest.xml`
- Create: `app/src/main/res/values/strings.xml`, `colors.xml`, `themes.xml`, `app/src/main/res/xml/file_paths.xml`, `app/src/main/res/layout/activity_main.xml`
- Create: `app/src/main/java/com/essa/scanpro/ScanProApp.kt`, `app/src/main/java/com/essa/scanpro/ui/main/MainActivity.kt`

**Interfaces:**
- Consumes: nothing.
- Produces: buildable app skeleton, `ScanProApp` (Application), FileProvider with `file_paths.xml` covering `exports/`, `documents/`, `signatures/`, and the full Arabic `strings.xml` key set used by later tasks.

- [ ] **Step 1: Write Gradle and project files**

`.gitignore`
```gitignore
.gradle/
build/
app/build/
local.properties
keystore.properties
*.jks
*.iml
.idea/
```

`settings.gradle.kts`
```kotlin
pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral(); maven("https://jitpack.io") }
}
rootProject.name = "ScanPro"
include(":app")
```

`build.gradle.kts`
```kotlin
plugins {
    id("com.android.application") version "8.11.1" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
    id("org.jetbrains.kotlin.kapt") version "2.0.21" apply false
}
```

`gradle.properties`
```properties
org.gradle.jvmargs=-Xmx3g -Dfile.encoding=UTF-8
android.useAndroidX=true
android.nonTransitiveRClass=true
kotlin.code.style=official
```

`local.properties` (path must use escaped backslashes)
```properties
sdk.dir=C\:\\Users\\Admin\\AppData\\Local\\Android\\Sdk
```

`app/build.gradle.kts`
```kotlin
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.kapt")
}

android {
    namespace = "com.essa.scanpro"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.essa.scanpro"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
    }

    buildFeatures { viewBinding = true; buildConfig = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    testOptions { unitTests.isReturnDefaultValues = true }

    packaging {
        resources.excludes += setOf(
            "META-INF/DEPENDENCIES",
            "META-INF/LICENSE",
            "META-INF/LICENSE.txt",
            "META-INF/NOTICE",
            "META-INF/NOTICE.txt"
        )
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
}

val cameraxVersion = "1.4.1"

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.constraintlayout:constraintlayout:2.2.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.viewpager2:viewpager2:1.1.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    implementation("androidx.room:room-runtime:2.7.1")
    implementation("androidx.room:room-ktx:2.7.1")
    kapt("androidx.room:room-compiler:2.7.1")

    implementation("androidx.camera:camera-core:$cameraxVersion")
    implementation("androidx.camera:camera-camera2:$cameraxVersion")
    implementation("androidx.camera:camera-lifecycle:$cameraxVersion")
    implementation("androidx.camera:camera-view:$cameraxVersion")

    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    implementation("cz.adaptech.tesseract4android:tesseract4android:4.7.0")

    testImplementation("junit:junit:4.13.2")
}
```

`app/proguard-rules.pro`
```proguard
# Keep defaults; release build is not minified in v1.
```

- [ ] **Step 2: Write manifest, resources, Application, and placeholder MainActivity**

`app/src/main/AndroidManifest.xml`
```xml
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">

    <uses-permission android:name="android.permission.CAMERA" />
    <uses-feature android:name="android.hardware.camera" android:required="false" />

    <application
        android:name=".ScanProApp"
        android:allowBackup="false"
        android:label="@string/app_name"
        android:supportsRtl="true"
        android:theme="@style/Theme.ScanPro">

        <activity
            android:name=".ui.main.MainActivity"
            android:exported="true">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>

        <provider
            android:name="androidx.core.content.FileProvider"
            android:authorities="${applicationId}.fileprovider"
            android:exported="false"
            android:grantUriPermissions="true">
            <meta-data
                android:name="android.support.FILE_PROVIDER_PATHS"
                android:resource="@xml/file_paths" />
        </provider>
    </application>
</manifest>
```

`app/src/main/res/xml/file_paths.xml`
```xml
<?xml version="1.0" encoding="utf-8"?>
<paths>
    <files-path name="documents" path="documents/" />
    <files-path name="exports" path="exports/" />
    <files-path name="signatures" path="signatures/" />
</paths>
```

`app/src/main/res/values/colors.xml`
```xml
<?xml version="1.0" encoding="utf-8"?>
<resources>
    <color name="brand_blue">#1A73E8</color>
    <color name="brand_blue_dark">#1557B0</color>
    <color name="brand_teal">#00897B</color>
    <color name="white">#FFFFFFFF</color>
    <color name="black">#FF000000</color>
    <color name="scrim">#99000000</color>
    <color name="page_background">#FFF5F6F8</color>
</resources>
```

`app/src/main/res/values/themes.xml`
```xml
<?xml version="1.0" encoding="utf-8"?>
<resources xmlns:tools="http://schemas.android.com/tools">
    <style name="Theme.ScanPro" parent="Theme.Material3.DayNight.NoActionBar">
        <item name="colorPrimary">@color/brand_blue</item>
        <item name="colorOnPrimary">@color/white</item>
        <item name="colorSecondary">@color/brand_teal</item>
        <item name="android:statusBarColor">@color/brand_blue_dark</item>
        <item name="android:windowLightStatusBar" tools:targetApi="m">false</item>
        <item name="android:windowBackground">@color/page_background</item>
    </style>
</resources>
```

`app/src/main/res/values/strings.xml` (Arabic default — full key set for all tasks)
```xml
<?xml version="1.0" encoding="utf-8"?>
<resources>
    <string name="app_name">ScanPro</string>
    <string name="scan_new">مسح جديد</string>
    <string name="import_images">استيراد صور</string>
    <string name="library">المكتبة</string>
    <string name="search_hint">ابحث في المستندات</string>
    <string name="search_no_results">لا توجد نتائج</string>
    <string name="empty_library">لا توجد مستندات بعد</string>
    <string name="empty_library_hint">اضغط «مسح جديد» أو «استيراد صور» للبدء</string>
    <string name="rename">إعادة تسمية</string>
    <string name="delete">حذف</string>
    <string name="cancel">إلغاء</string>
    <string name="save">حفظ</string>
    <string name="ok">موافق</string>
    <string name="capture">تصوير</string>
    <string name="done">تم</string>
    <string name="close">إغلاق</string>
    <string name="flash">الفلاش</string>
    <string name="pages_count">%1$d صفحة</string>
    <string name="page_of">%1$d / %2$d</string>
    <string name="document_title">اسم المستند</string>
    <string name="untitled">مستند بدون اسم</string>
    <string name="delete_title">حذف المستند</string>
    <string name="delete_message">سيتم حذف المستند وكل صفحاته نهائياً. هل أنت متأكد؟</string>
    <string name="rename_title">اسم جديد</string>
    <string name="crop">قص</string>
    <string name="apply">تطبيق</string>
    <string name="reset">إعادة ضبط</string>
    <string name="rotate">تدوير</string>
    <string name="delete_page">حذف الصفحة</string>
    <string name="delete_page_message">سيتم حذف هذه الصفحة نهائياً. متابعة؟</string>
    <string name="add_page">إضافة صفحة</string>
    <string name="filter">الفلتر</string>
    <string name="filter_original">أصلي</string>
    <string name="filter_auto">تحسين</string>
    <string name="filter_bw">أبيض وأسود</string>
    <string name="filter_gray">رمادي</string>
    <string name="filter_lighten">تفتيح</string>
    <string name="export_pdf">تصدير PDF</string>
    <string name="export_title">تصدير PDF</string>
    <string name="file_name">اسم الملف</string>
    <string name="quality">الجودة</string>
    <string name="quality_low">منخفضة</string>
    <string name="quality_medium">متوسطة</string>
    <string name="quality_high">عالية</string>
    <string name="page_size">مقاس الصفحة</string>
    <string name="size_a4">A4</string>
    <string name="size_auto">تلقائي</string>
    <string name="password_optional">كلمة مرور (اختياري)</string>
    <string name="password_hint">اتركها فارغة بدون حماية</string>
    <string name="exporting">جاري التصدير…</string>
    <string name="export_done">تم إنشاء الملف</string>
    <string name="export_failed">فشل التصدير</string>
    <string name="open_pdf">فتح</string>
    <string name="ocr">OCR</string>
    <string name="ocr_running">جاري استخراج النص…</string>
    <string name="ocr_result">النص المستخرج</string>
    <string name="ocr_empty">لم يتم العثور على نص في هذه الصفحة</string>
    <string name="copy_text">نسخ</string>
    <string name="copied">تم النسخ</string>
    <string name="save_txt">حفظ TXT</string>
    <string name="txt_saved">تم حفظ الملف النصي</string>
    <string name="signature">توقيع</string>
    <string name="signature_new">رسم توقيع جديد</string>
    <string name="signature_choose">اختر توقيعاً</string>
    <string name="signature_none">لا توجد توقيعات محفوظة</string>
    <string name="signature_clear">مسح</string>
    <string name="signature_saved">تم حفظ التوقيع</string>
    <string name="signature_remove">إزالة التوقيع</string>
    <string name="sign_rotate_left">تدوير لليسار</string>
    <string name="sign_rotate_right">تدوير لليمين</string>
    <string name="share">مشاركة</string>
    <string name="share_pdf">مشاركة PDF</string>
    <string name="share_text">مشاركة النص</string>
    <string name="settings">الإعدادات</string>
    <string name="language">اللغة</string>
    <string name="language_system">لغة النظام</string>
    <string name="arabic">العربية</string>
    <string name="english">English</string>
    <string name="default_quality">جودة PDF الافتراضية</string>
    <string name="about">عن التطبيق</string>
    <string name="version">الإصدار</string>
    <string name="camera_permission">يلزم إذن الكاميرا للمسح</string>
    <string name="camera_unavailable">الكاميرا غير متاحة على هذا الجهاز</string>
    <string name="error_generic">حدث خطأ، حاول مرة أخرى</string>
    <string name="no_pages">لا توجد صفحات</string>
    <string name="import_failed">تعذر استيراد الصور</string>
    <string name="doc_created">تم إنشاء المستند</string>
    <string name="duplicate_page_limit">وصلت للحد الأقصى 100 صفحة</string>
    <string name="saving">جاري الحفظ…</string>
</resources>
```

`app/src/main/java/com/essa/scanpro/ScanProApp.kt`
```kotlin
package com.essa.scanpro

import android.app.Application
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class ScanProApp : Application() {
    override fun onCreate() {
        super.onCreate()
        PDFBoxResourceLoader.init(applicationContext)
    }
}
```

`app/src/main/java/com/essa/scanpro/ui/main/MainActivity.kt`
```kotlin
package com.essa.scanpro.ui.main

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.essa.scanpro.R

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
    }
}
```

`app/src/main/res/layout/activity_main.xml`
```xml
<?xml version="1.0" encoding="utf-8"?>
<FrameLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="match_parent">

    <TextView
        android:layout_width="wrap_content"
        android:layout_height="wrap_content"
        android:layout_gravity="center"
        android:text="@string/app_name"
        android:textSize="24sp" />
</FrameLayout>
```

- [ ] **Step 3: Initialize local git repo and commit scaffold**

```bash
git init
git config user.email "essa808@users.noreply.github.com"
git config user.name "Essa"
git add -A
git commit -m "chore: scaffold ScanPro project"
```

- [ ] **Step 4: Generate Gradle wrapper and build**

```bash
export JAVA_HOME="$HOME/.qoder/tools/jdk17/jdk-17.0.21+9"
export PATH="$JAVA_HOME/bin:$PATH"
export ANDROID_HOME="$LOCALAPPDATA/Android/Sdk"
GRADLE_BIN=$(ls -d "$HOME/.gradle/wrapper/dists/gradle-8.14.3-bin"/*/gradle-8.14.3/bin/gradle | head -1)
"$GRADLE_BIN" wrapper --gradle-version 8.14.3
./gradlew :app:assembleDebug
```
Expected: `BUILD SUCCESSFUL`. First run downloads AGP/Kotlin/dependency artifacts.

- [ ] **Step 5: Commit wrapper and verify no INTERNET permission**

```bash
git add -A
git commit -m "chore: add Gradle wrapper"
```
Manually confirm `AndroidManifest.xml` contains only `CAMERA` permission.

---

### Task 1: Perspective geometry (pure, TDD)

**Files:**
- Create: `app/src/main/java/com/essa/scanpro/imaging/QuadGeometry.kt`
- Test: `app/src/test/java/com/essa/scanpro/imaging/QuadGeometryTest.kt`

**Interfaces:**
- Produces:
  - `data class QuadPoint(val x: Float, val y: Float)`
  - `QuadGeometry.orderCorners(points: List<QuadPoint>): List<QuadPoint>` → `[topLeft, topRight, bottomRight, bottomLeft]`
  - `QuadGeometry.outputSize(quad: List<QuadPoint>): Pair<Int, Int>`

- [ ] **Step 1: Write the failing tests**

`QuadGeometryTest.kt`
```kotlin
package com.essa.scanpro.imaging

import org.junit.Assert.assertEquals
import org.junit.Test

class QuadGeometryTest {

    @Test
    fun ordersCornersClockwiseFromTopLeft() {
        val points = listOf(
            QuadPoint(90f, 95f),
            QuadPoint(10f, 8f),
            QuadPoint(5f, 90f),
            QuadPoint(100f, 12f)
        )
        val ordered = QuadGeometry.orderCorners(points)
        assertEquals(QuadPoint(10f, 8f), ordered[0])
        assertEquals(QuadPoint(100f, 12f), ordered[1])
        assertEquals(QuadPoint(90f, 95f), ordered[2])
        assertEquals(QuadPoint(5f, 90f), ordered[3])
    }

    @Test
    fun outputSizeUsesLongestOppositeEdges() {
        val quad = listOf(
            QuadPoint(0f, 0f), QuadPoint(100f, 0f),
            QuadPoint(100f, 50f), QuadPoint(0f, 50f)
        )
        assertEquals(100 to 50, QuadGeometry.outputSize(quad))
    }

    @Test
    fun outputSizeNeverReturnsZero() {
        val quad = listOf(
            QuadPoint(5f, 5f), QuadPoint(5f, 5f),
            QuadPoint(5f, 5f), QuadPoint(5f, 5f)
        )
        assertEquals(1 to 1, QuadGeometry.outputSize(quad))
    }
}
```

- [ ] **Step 2: Run tests to verify they fail**

```bash
./gradlew :app:testDebugUnitTest --tests "com.essa.scanpro.imaging.QuadGeometryTest"
```
Expected: compilation FAILURE (unresolved `QuadGeometry`).

- [ ] **Step 3: Implement `QuadGeometry`**

```kotlin
package com.essa.scanpro.imaging

import kotlin.math.hypot

data class QuadPoint(val x: Float, val y: Float)

object QuadGeometry {

    fun orderCorners(points: List<QuadPoint>): List<QuadPoint> {
        require(points.size == 4) { "quad needs 4 points" }
        val topLeft = points.minBy { it.x + it.y }
        val bottomRight = points.maxBy { it.x + it.y }
        val topRight = points.maxBy { it.x - it.y }
        val bottomLeft = points.minBy { it.x - it.y }
        return listOf(topLeft, topRight, bottomRight, bottomLeft)
    }

    fun outputSize(quad: List<QuadPoint>): Pair<Int, Int> {
        val q = orderCorners(quad)
        fun distance(a: QuadPoint, b: QuadPoint): Double =
            hypot((a.x - b.x).toDouble(), (a.y - b.y).toDouble())

        val width = maxOf(distance(q[0], q[1]), distance(q[3], q[2]))
        val height = maxOf(distance(q[0], q[3]), distance(q[1], q[2]))
        return width.toInt().coerceAtLeast(1) to height.toInt().coerceAtLeast(1)
    }
}
```

- [ ] **Step 4: Run tests to verify they pass**

```bash
./gradlew :app:testDebugUnitTest --tests "com.essa.scanpro.imaging.QuadGeometryTest"
```
Expected: `BUILD SUCCESSFUL`, 3 tests passed.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/essa/scanpro/imaging/QuadGeometry.kt app/src/test/java/com/essa/scanpro/imaging/QuadGeometryTest.kt
git commit -m "feat: add perspective quad geometry"
```

---

### Task 2: Data layer (Room, storage paths, codecs, repository)

**Files:**
- Create: `app/src/main/java/com/essa/scanpro/data/FilterType.kt`
- Create: `app/src/main/java/com/essa/scanpro/data/PageCodecs.kt`
- Create: `app/src/main/java/com/essa/scanpro/data/StoragePaths.kt`
- Create: `app/src/main/java/com/essa/scanpro/data/db/DocumentEntity.kt`
- Create: `app/src/main/java/com/essa/scanpro/data/db/PageEntity.kt`
- Create: `app/src/main/java/com/essa/scanpro/data/db/DocumentDao.kt`
- Create: `app/src/main/java/com/essa/scanpro/data/db/AppDatabase.kt`
- Create: `app/src/main/java/com/essa/scanpro/data/DocumentRepository.kt`
- Create: `app/src/main/java/com/essa/scanpro/imaging/ImageOps.kt`
- Modify: `app/src/main/java/com/essa/scanpro/ScanProApp.kt`
- Test: `app/src/test/java/com/essa/scanpro/data/StoragePathsTest.kt`, `PageCodecsTest.kt`

**Interfaces:**
- Produces:
  - `enum class FilterType { ORIGINAL, AUTO, BW, GRAY, LIGHTEN }`
  - `data class SignatureOverlayData(xFrac, yFrac, widthFrac, rotation, fileName)`
  - `PageCodecs.encodeCrop / decodeCrop / toPixels / encodeSignature / decodeSignature`
  - `StoragePaths(filesDir)` with `documentDir(id)`, `newPageFile(docId)`, `newTmpFile(prefix)`, `signatureFile(name)`, `ensureDirs()`
  - Room `DocumentEntity`, `PageEntity`, `DocumentDao`, `AppDatabase`
  - `DocumentRepository` methods: `observeDocuments()`, `document(id)`, `pages(docId)`, `page(id)`, `createDocument(title, files)`, `addPage(docId, file)`, `updatePage(page)`, `deletePage(page)`, `rename(docId, title)`, `deleteDocument(docId)`, `reorder(docId, orderedIds)`
  - `ImageOps.decodeSampled(path, maxDim)`, `rotate(bitmap, degrees)`, `cropToQuad(bitmap, pixelQuad)`, `saveJpeg(bitmap, file, quality)`
  - `ScanProApp.repository`, `ScanProApp.paths`

- [ ] **Step 1: Write failing codec and path tests**

`StoragePathsTest.kt`
```kotlin
package com.essa.scanpro.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StoragePathsTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun pageFilesLiveInsideDocumentDirectory() {
        val paths = StoragePaths(temp.root)
        val file = paths.newPageFile("doc-1")
        assertEquals(paths.documentDir("doc-1"), file.parentFile)
        assertTrue(file.name.endsWith(".jpg"))
        assertNotEquals(file.name, paths.newPageFile("doc-1").name)
    }

    @Test
    fun signatureFileUsesSignaturesDirectory() {
        val paths = StoragePaths(temp.root)
        assertEquals(paths.signaturesDir, paths.signatureFile("sig_a.png").parentFile)
    }
}
```

`PageCodecsTest.kt`
```kotlin
package com.essa.scanpro.data

import com.essa.scanpro.imaging.QuadPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class PageCodecsTest {

    @Test
    fun cropRoundTripKeepsFractions() {
        val points = listOf(
            QuadPoint(0.1f, 0.2f), QuadPoint(0.9f, 0.1f),
            QuadPoint(0.8f, 0.95f), QuadPoint(0.05f, 0.9f)
        )
        val decoded = PageCodecs.decodeCrop(PageCodecs.encodeCrop(points))
        assertNotNull(decoded)
        decoded!!
        assertEquals(4, decoded.size)
        for (i in 0 until 4) {
            assertEquals(points[i].x, decoded[i].x, 0.0001f)
            assertEquals(points[i].y, decoded[i].y, 0.0001f)
        }
    }

    @Test
    fun signatureRoundTripKeepsFileName() {
        val overlay = SignatureOverlayData(0.5f, 0.7f, 0.4f, 15f, "sig_a.png")
        val decoded = PageCodecs.decodeSignature(PageCodecs.encodeSignature(overlay))
        assertEquals(overlay, decoded)
    }

    @Test
    fun invalidCropReturnsNull() {
        assertEquals(null, PageCodecs.decodeCrop("1,2,3"))
        assertEquals(null, PageCodecs.decodeCrop(null))
    }
}
```

- [ ] **Step 2: Run tests to verify they fail**

```bash
./gradlew :app:testDebugUnitTest --tests "com.essa.scanpro.data.*"
```
Expected: compilation FAILURE (missing classes).

- [ ] **Step 3: Implement data classes, codecs, and paths**

`FilterType.kt`
```kotlin
package com.essa.scanpro.data

enum class FilterType { ORIGINAL, AUTO, BW, GRAY, LIGHTEN }
```

`PageCodecs.kt`
```kotlin
package com.essa.scanpro.data

import com.essa.scanpro.imaging.QuadPoint

data class SignatureOverlayData(
    val xFrac: Float,
    val yFrac: Float,
    val widthFrac: Float,
    val rotation: Float,
    val fileName: String
)

object PageCodecs {

    fun encodeCrop(points: List<QuadPoint>): String =
        points.joinToString(",") { "${it.x},${it.y}" }

    fun decodeCrop(raw: String?): List<QuadPoint>? {
        if (raw.isNullOrBlank()) return null
        val values = raw.split(",").mapNotNull { it.trim().toFloatOrNull() }
        if (values.size != 8) return null
        return (0 until 4).map { QuadPoint(values[it * 2], values[it * 2 + 1]) }
    }

    fun toPixels(points: List<QuadPoint>, width: Int, height: Int): List<QuadPoint> =
        points.map { QuadPoint(it.x * width, it.y * height) }

    fun encodeSignature(data: SignatureOverlayData): String =
        "${data.xFrac},${data.yFrac},${data.widthFrac},${data.rotation},${data.fileName}"

    fun decodeSignature(raw: String?): SignatureOverlayData? {
        if (raw.isNullOrBlank()) return null
        val parts = raw.split(",", limit = 5)
        if (parts.size != 5) return null
        val x = parts[0].toFloatOrNull() ?: return null
        val y = parts[1].toFloatOrNull() ?: return null
        val width = parts[2].toFloatOrNull() ?: return null
        val rotation = parts[3].toFloatOrNull() ?: return null
        return SignatureOverlayData(x, y, width, rotation, parts[4])
    }
}
```

`StoragePaths.kt`
```kotlin
package com.essa.scanpro.data

import java.io.File
import java.util.UUID

class StoragePaths(private val filesDir: File) {

    val documentsDir: File get() = File(filesDir, "documents")
    val exportsDir: File get() = File(filesDir, "exports")
    val tmpDir: File get() = File(filesDir, "tmp")
    val signaturesDir: File get() = File(filesDir, "signatures")
    val tessdataDir: File get() = File(filesDir, "tessdata")

    fun documentDir(documentId: String): File = File(documentsDir, documentId)

    fun newPageFile(documentId: String): File =
        File(documentDir(documentId), "page_${UUID.randomUUID()}.jpg")

    fun newTmpFile(prefix: String): File =
        File(tmpDir, "${prefix}_${UUID.randomUUID()}.jpg")

    fun signatureFile(name: String): File = File(signaturesDir, name)

    fun ensureDirs() {
        documentsDir.mkdirs()
        exportsDir.mkdirs()
        tmpDir.mkdirs()
        signaturesDir.mkdirs()
    }
}
```

- [ ] **Step 4: Implement Room entities, DAO, database, repository, ImageOps**

`DocumentEntity.kt`
```kotlin
package com.essa.scanpro.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "documents")
data class DocumentEntity(
    @PrimaryKey val id: String,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    val pageCount: Int = 0,
    val thumbPath: String?
)
```

`PageEntity.kt`
```kotlin
package com.essa.scanpro.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.essa.scanpro.data.FilterType

@Entity(
    tableName = "pages",
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("documentId")]
)
data class PageEntity(
    @PrimaryKey val id: String,
    val documentId: String,
    val position: Int,
    val originalPath: String,
    val filter: String = FilterType.ORIGINAL.name,
    val rotation: Int = 0,
    val crop: String? = null,
    val signature: String? = null,
    val ocrText: String? = null
)
```

`DocumentDao.kt`
```kotlin
package com.essa.scanpro.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface DocumentDao {

    @Query("SELECT * FROM documents ORDER BY updatedAt DESC")
    fun observeDocuments(): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents WHERE id = :id")
    suspend fun document(id: String): DocumentEntity?

    @Insert
    suspend fun insertDocument(document: DocumentEntity)

    @Update
    suspend fun updateDocument(document: DocumentEntity)

    @Query("DELETE FROM documents WHERE id = :id")
    suspend fun deleteDocument(id: String)

    @Query("SELECT * FROM pages WHERE documentId = :documentId ORDER BY position ASC")
    suspend fun pages(documentId: String): List<PageEntity>

    @Query("SELECT * FROM pages WHERE id = :id")
    suspend fun page(id: String): PageEntity?

    @Insert
    suspend fun insertPage(page: PageEntity)

    @Insert
    suspend fun insertPages(pages: List<PageEntity>)

    @Update
    suspend fun updatePage(page: PageEntity)

    @Query("DELETE FROM pages WHERE id = :id")
    suspend fun deletePage(id: String)
}
```

`AppDatabase.kt`
```kotlin
package com.essa.scanpro.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [DocumentEntity::class, PageEntity::class],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun dao(): DocumentDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "scanpro.db")
                .build()
    }
}
```

`DocumentRepository.kt`
```kotlin
package com.essa.scanpro.data

import android.content.Context
import com.essa.scanpro.data.db.DocumentDao
import com.essa.scanpro.data.db.DocumentEntity
import com.essa.scanpro.data.db.PageEntity
import kotlinx.coroutines.flow.Flow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class DocumentRepository(
    private val context: Context,
    private val dao: DocumentDao,
    private val paths: StoragePaths
) {

    companion object {
        const val MAX_PAGES = 100
    }

    fun observeDocuments(): Flow<List<DocumentEntity>> = dao.observeDocuments()

    suspend fun document(id: String): DocumentEntity? = dao.document(id)

    suspend fun pages(documentId: String): List<PageEntity> = dao.pages(documentId)

    suspend fun page(id: String): PageEntity? = dao.page(id)

    suspend fun createDocument(title: String?, sourceImages: List<File>): String {
        require(sourceImages.isNotEmpty()) { "no images" }
        val documentId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        paths.documentDir(documentId).mkdirs()

        val pages = sourceImages.take(MAX_PAGES).mapIndexed { index, source ->
            val destination = paths.newPageFile(documentId)
            source.copyTo(destination, overwrite = true)
            if (source.absolutePath.startsWith(paths.tmpDir.absolutePath)) source.delete()
            PageEntity(
                id = UUID.randomUUID().toString(),
                documentId = documentId,
                position = index,
                originalPath = destination.absolutePath
            )
        }

        val document = DocumentEntity(
            id = documentId,
            title = title?.trim().takeUnless { it.isNullOrEmpty() } ?: defaultTitle(now),
            createdAt = now,
            updatedAt = now,
            pageCount = pages.size,
            thumbPath = pages.firstOrNull()?.originalPath
        )
        dao.insertDocument(document)
        dao.insertPages(pages)
        return documentId
    }

    suspend fun addPage(documentId: String, source: File): PageEntity {
        val existing = dao.pages(documentId)
        check(existing.size < MAX_PAGES) { "page limit" }
        val destination = paths.newPageFile(documentId)
        source.copyTo(destination, overwrite = true)
        if (source.absolutePath.startsWith(paths.tmpDir.absolutePath)) source.delete()
        val page = PageEntity(
            id = UUID.randomUUID().toString(),
            documentId = documentId,
            position = existing.size,
            originalPath = destination.absolutePath
        )
        dao.insertPage(page)
        dao.document(documentId)?.let { document ->
            dao.updateDocument(
                document.copy(
                    updatedAt = System.currentTimeMillis(),
                    pageCount = existing.size + 1,
                    thumbPath = document.thumbPath ?: page.originalPath
                )
            )
        }
        return page
    }

    suspend fun updatePage(page: PageEntity) {
        dao.updatePage(page)
        touch(page.documentId, null)
    }

    suspend fun deletePage(page: PageEntity) {
        File(page.originalPath).delete()
        dao.deletePage(page.id)
        val remaining = dao.pages(page.documentId)
        remaining.forEachIndexed { index, item ->
            if (item.position != index) dao.updatePage(item.copy(position = index))
        }
        dao.document(page.documentId)?.let { document ->
            dao.updateDocument(
                document.copy(
                    updatedAt = System.currentTimeMillis(),
                    pageCount = remaining.size,
                    thumbPath = remaining.firstOrNull()?.originalPath
                )
            )
        }
    }

    suspend fun rename(documentId: String, title: String) {
        dao.document(documentId)?.let {
            dao.updateDocument(it.copy(title = title.trim(), updatedAt = System.currentTimeMillis()))
        }
    }

    suspend fun deleteDocument(documentId: String) {
        paths.documentDir(documentId).deleteRecursively()
        dao.deleteDocument(documentId)
    }

    suspend fun reorder(documentId: String, orderedPageIds: List<String>) {
        orderedPageIds.forEachIndexed { index, pageId ->
            dao.page(pageId)?.let { dao.updatePage(it.copy(position = index)) }
        }
        touch(documentId, null)
    }

    private suspend fun touch(documentId: String, thumbPath: String?) {
        dao.document(documentId)?.let { document ->
            dao.updateDocument(
                document.copy(
                    updatedAt = System.currentTimeMillis(),
                    thumbPath = thumbPath ?: document.thumbPath
                )
            )
        }
    }

    private fun defaultTitle(timestamp: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(timestamp))
}
```

`ImageOps.kt`
```kotlin
package com.essa.scanpro.imaging

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import java.io.File
import java.io.FileOutputStream

object ImageOps {

    fun decodeSampled(path: String, maxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxDim) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeFile(path, options)
    }

    fun rotate(source: Bitmap, degrees: Int): Bitmap {
        val normalized = ((degrees % 360) + 360) % 360
        if (normalized == 0) return source
        val matrix = Matrix().apply { postRotate(normalized.toFloat()) }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }

    fun cropToQuad(source: Bitmap, pixelQuad: List<QuadPoint>): Bitmap {
        val ordered = QuadGeometry.orderCorners(pixelQuad)
        val (outWidth, outHeight) = QuadGeometry.outputSize(ordered)

        val sourcePoints = floatArrayOf(
            ordered[0].x, ordered[0].y,
            ordered[1].x, ordered[1].y,
            ordered[2].x, ordered[2].y,
            ordered[3].x, ordered[3].y
        )
        val destinationPoints = floatArrayOf(
            0f, 0f,
            outWidth.toFloat(), 0f,
            outWidth.toFloat(), outHeight.toFloat(),
            0f, outHeight.toFloat()
        )

        val matrix = Matrix()
        matrix.setPolyToPoly(sourcePoints, 0, destinationPoints, 0, 4)

        val output = Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(source, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
        return output
    }

    fun saveJpeg(source: Bitmap, target: File, quality: Int) {
        target.parentFile?.mkdirs()
        FileOutputStream(target).use { stream ->
            source.compress(Bitmap.CompressFormat.JPEG, quality, stream)
        }
    }
}
```

- [ ] **Step 5: Wire `ScanProApp` and run tests**

`ScanProApp.kt`
```kotlin
package com.essa.scanpro

import android.app.Application
import com.essa.scanpro.data.DocumentRepository
import com.essa.scanpro.data.StoragePaths
import com.essa.scanpro.data.db.AppDatabase
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class ScanProApp : Application() {

    val paths: StoragePaths by lazy { StoragePaths(filesDir) }
    val database: AppDatabase by lazy { AppDatabase.create(this) }
    val repository: DocumentRepository by lazy {
        DocumentRepository(this, database.dao(), paths)
    }

    override fun onCreate() {
        super.onCreate()
        PDFBoxResourceLoader.init(applicationContext)
        paths.ensureDirs()
    }
}
```

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
```
Expected: all tests pass and `BUILD SUCCESSFUL`.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/com/essa/scanpro/data app/src/main/java/com/essa/scanpro/imaging/ImageOps.kt app/src/main/java/com/essa/scanpro/ScanProApp.kt app/src/test/java/com/essa/scanpro/data
git commit -m "feat: add Room data layer, storage paths, and image basics"
```

---

### Task 3: Camera capture flow

**Files:**
- Create: `app/src/main/java/com/essa/scanpro/ui/capture/CaptureActivity.kt`
- Create: `app/src/main/res/layout/activity_capture.xml`
- Modify: `app/src/main/AndroidManifest.xml`
- Modify: `app/src/main/java/com/essa/scanpro/ui/main/MainActivity.kt` (temporary counter screen)
- Modify: `app/src/main/res/layout/activity_main.xml`

**Interfaces:**
- Consumes: `ScanProApp.repository`, `ScanProApp.paths`.
- Produces:
  - `CaptureActivity.EXTRA_TARGET_DOC_ID` (optional String) — when present add pages to an existing document.
  - Captured shots saved to `StoragePaths.newTmpFile("cap")`; on Done, `repository.createDocument(null, files)` or `repository.addPage(...)` per shot.

- [ ] **Step 1: Write capture layout**

`activity_capture.xml`
```xml
<?xml version="1.0" encoding="utf-8"?>
<FrameLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:background="@color/black">

    <androidx.camera.view.PreviewView
        android:id="@+id/preview"
        android:layout_width="match_parent"
        android:layout_height="match_parent" />

    <LinearLayout
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:layout_gravity="top"
        android:orientation="horizontal"
        android:padding="12dp">

        <ImageButton
            android:id="@+id/btnClose"
            android:layout_width="48dp"
            android:layout_height="48dp"
            android:background="@android:color/transparent"
            android:contentDescription="@string/close"
            android:src="@android:drawable/ic_menu_close_clear_cancel"
            android:tint="@color/white" />

        <Space
            android:layout_width="0dp"
            android:layout_height="1dp"
            android:layout_weight="1" />

        <ImageButton
            android:id="@+id/btnFlash"
            android:layout_width="48dp"
            android:layout_height="48dp"
            android:background="@android:color/transparent"
            android:contentDescription="@string/flash"
            android:src="@android:drawable/ic_menu_camera"
            android:tint="@color/white" />
    </LinearLayout>

    <LinearLayout
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:layout_gravity="bottom"
        android:gravity="center_vertical"
        android:orientation="horizontal"
        android:padding="20dp">

        <TextView
            android:id="@+id/txtCount"
            android:layout_width="wrap_content"
            android:layout_height="wrap_content"
            android:text="0"
            android:textColor="@color/white"
            android:textSize="18sp" />

        <Space
            android:layout_width="0dp"
            android:layout_height="1dp"
            android:layout_weight="1" />

        <Button
            android:id="@+id/btnShutter"
            android:layout_width="72dp"
            android:layout_height="72dp"
            android:text="@string/capture" />

        <Space
            android:layout_width="0dp"
            android:layout_height="1dp"
            android:layout_weight="1" />

        <Button
            android:id="@+id/btnDone"
            android:layout_width="wrap_content"
            android:layout_height="wrap_content"
            android:text="@string/done" />
    </LinearLayout>
</FrameLayout>
```

- [ ] **Step 2: Implement CaptureActivity**

`CaptureActivity.kt`
```kotlin
package com.essa.scanpro.ui.capture

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.essa.scanpro.R
import com.essa.scanpro.ScanProApp
import com.essa.scanpro.databinding.ActivityCaptureBinding
import kotlinx.coroutines.launch
import java.io.File

class CaptureActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_TARGET_DOC_ID = "target_doc_id"
    }

    private lateinit var binding: ActivityCaptureBinding
    private val app by lazy { application as ScanProApp }
    private var imageCapture: ImageCapture? = null
    private var camera: androidx.camera.core.Camera? = null
    private val shots = mutableListOf<File>()
    private var torchOn = false

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) startCamera() else {
                Toast.makeText(this, R.string.camera_permission, Toast.LENGTH_LONG).show()
                finish()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCaptureBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnClose.setOnClickListener { discardAndFinish() }
        binding.btnShutter.setOnClickListener { takeShot() }
        binding.btnFlash.setOnClickListener { toggleTorch() }
        binding.btnDone.setOnClickListener { finishWithShots() }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            startCamera()
        } else {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                val provider = future.get()
                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(binding.preview.surfaceProvider)
                }
                imageCapture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .build()
                provider.unbindAll()
                camera = provider.bindToLifecycle(
                    this,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    imageCapture
                )
            } catch (error: Exception) {
                Toast.makeText(this, R.string.camera_unavailable, Toast.LENGTH_LONG).show()
                finish()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun takeShot() {
        val capture = imageCapture ?: return
        val target = app.paths.newTmpFile("cap")
        val options = ImageCapture.OutputFileOptions.Builder(target).build()
        capture.takePicture(
            options,
            ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    shots.add(target)
                    binding.txtCount.text = shots.size.toString()
                }

                override fun onError(exception: ImageCaptureException) {
                    Toast.makeText(this@CaptureActivity, R.string.error_generic, Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    private fun toggleTorch() {
        val control = camera?.cameraControl ?: return
        control.enableTorch(!torchOn)
        torchOn = !torchOn
    }

    private fun finishWithShots() {
        if (shots.isEmpty()) {
            finish()
            return
        }
        val targetDocId = intent.getStringExtra(EXTRA_TARGET_DOC_ID)
        lifecycleScope.launch {
            try {
                if (targetDocId == null) {
                    app.repository.createDocument(null, shots.toList())
                } else {
                    shots.forEach { app.repository.addPage(targetDocId, it) }
                }
                Toast.makeText(this@CaptureActivity, R.string.doc_created, Toast.LENGTH_SHORT).show()
                setResult(RESULT_OK)
                finish()
            } catch (error: Exception) {
                Toast.makeText(this@CaptureActivity, R.string.error_generic, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun discardAndFinish() {
        shots.forEach { it.delete() }
        finish()
    }
}
```

- [ ] **Step 3: Register activity and temporary main counter**

Manifest (inside `<application>`)
```xml
<activity
    android:name=".ui.capture.CaptureActivity"
    android:exported="false"
    android:theme="@style/Theme.ScanPro" />
```

`activity_main.xml` (temporary until Task 5)
```xml
<?xml version="1.0" encoding="utf-8"?>
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:gravity="center"
    android:orientation="vertical"
    android:padding="24dp">

    <TextView
        android:id="@+id/txtCount"
        android:layout_width="wrap_content"
        android:layout_height="wrap_content"
        android:textSize="20sp" />

    <Button
        android:id="@+id/btnScan"
        android:layout_width="wrap_content"
        android:layout_height="wrap_content"
        android:layout_marginTop="16dp"
        android:text="@string/scan_new" />
</LinearLayout>
```

`MainActivity.kt` (temporary)
```kotlin
package com.essa.scanpro.ui.main

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.essa.scanpro.ScanProApp
import com.essa.scanpro.databinding.ActivityMainBinding
import com.essa.scanpro.ui.capture.CaptureActivity
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val app by lazy { application as ScanProApp }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnScan.setOnClickListener {
            startActivity(Intent(this, CaptureActivity::class.java))
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.repository.observeDocuments().collect { documents ->
                    binding.txtCount.text = documents.size.toString()
                }
            }
        }
    }
}
```

- [ ] **Step 4: Build and smoke-test capture**

```bash
./gradlew :app:assembleDebug
```
Install on a connected device with `adb install -r app/build/outputs/apk/debug/app-debug.apk`; grant camera; take 2 pictures; press Done; document count shows `1`. If no device is connected, record that manual verification is pending and continue.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/essa/scanpro/ui app/src/main/res/layout app/src/main/res/values/strings.xml app/src/main/AndroidManifest.xml
git commit -m "feat: CameraX capture flow creating documents"
```

---

### Task 4: Review screen with perspective crop and rotation

**Files:**
- Create: `app/src/main/java/com/essa/scanpro/imaging/PageRenderer.kt`
- Create: `app/src/main/java/com/essa/scanpro/ui/review/CropView.kt`
- Create: `app/src/main/java/com/essa/scanpro/ui/review/ReviewActivity.kt`
- Create: `app/src/main/java/com/essa/scanpro/ui/review/ReviewPagerAdapter.kt`
- Create: `app/src/main/res/layout/activity_review.xml`, `item_page.xml`, `dialog_crop.xml`
- Modify: `app/src/main/AndroidManifest.xml`
- Modify: `MainActivity` (open last document button)
- Modify: `CaptureActivity` (open `ReviewActivity` after saving new document)

**Interfaces:**
- Consumes: `PageCodecs`, `ImageOps`, `QuadGeometry`, `DocumentRepository`, `CaptureActivity.EXTRA_TARGET_DOC_ID`.
- Produces:
  - `PageRenderer.render(context: Context, page: PageEntity, maxDim: Int): Bitmap?`
  - `ReviewActivity.newIntent(context, documentId): Intent`
  - `CropView.setBitmap(bitmap)`, `CropView.fractions()`

- [ ] **Step 1: Implement `PageRenderer` and `CropView`**

`PageRenderer.kt`
```kotlin
package com.essa.scanpro.imaging

import android.content.Context
import android.graphics.Bitmap
import com.essa.scanpro.data.PageCodecs
import com.essa.scanpro.data.db.PageEntity

object PageRenderer {

    fun render(context: Context, page: PageEntity, maxDim: Int): Bitmap? {
        val base = ImageOps.decodeSampled(page.originalPath, maxDim) ?: return null
        val rotated = ImageOps.rotate(base, page.rotation)
        val crop = PageCodecs.decodeCrop(page.crop) ?: return rotated
        return ImageOps.cropToQuad(rotated, PageCodecs.toPixels(crop, rotated.width, rotated.height))
    }
}
```

`CropView.kt`
```kotlin
package com.essa.scanpro.ui.review

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.essa.scanpro.imaging.QuadPoint
import kotlin.math.hypot
import kotlin.math.min

class CropView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var bitmap: Bitmap? = null
    private val quad = floatArrayOf(0.08f, 0.08f, 0.92f, 0.08f, 0.92f, 0.92f, 0.08f, 0.92f)
    private val imageRect = RectF()
    private var activeHandle = -1

    private val density = resources.displayMetrics.density
    private val handleRadius = 9f * density
    private val touchRadius = 36f * density

    private val dimPaint = Paint().apply { color = Color.argb(150, 0, 0, 0) }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
    }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }

    fun setBitmap(value: Bitmap) {
        bitmap = value
        activeHandle = -1
        updateImageRect()
        requestLayout()
        invalidate()
    }

    fun fractions(): List<QuadPoint> =
        (0 until 4).map { QuadPoint(quad[it * 2], quad[it * 2 + 1]) }

    private fun px(index: Int): Float = imageRect.left + quad[index * 2] * imageRect.width()

    private fun py(index: Int): Float = imageRect.top + quad[index * 2 + 1] * imageRect.height()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateImageRect()
    }

    private fun updateImageRect() {
        val bmp = bitmap ?: return
        if (width == 0 || height == 0) return
        val scale = min(width / bmp.width.toFloat(), height / bmp.height.toFloat())
        val drawWidth = bmp.width * scale
        val drawHeight = bmp.height * scale
        imageRect.set(
            (width - drawWidth) / 2f,
            (height - drawHeight) / 2f,
            (width + drawWidth) / 2f,
            (height + drawHeight) / 2f
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bmp = bitmap ?: return
        canvas.drawBitmap(bmp, null, imageRect, null)

        val path = Path().apply {
            fillType = Path.FillType.EVEN_ODD
            addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW)
            moveTo(px(0), py(0))
            for (i in 1 until 4) lineTo(px(i), py(i))
            close()
        }
        canvas.drawPath(path, dimPaint)

        val border = Path().apply {
            moveTo(px(0), py(0))
            for (i in 1 until 4) lineTo(px(i), py(i))
            close()
        }
        canvas.drawPath(border, linePaint)
        for (i in 0 until 4) canvas.drawCircle(px(i), py(i), handleRadius, handlePaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activeHandle = findHandle(event.x, event.y)
                return activeHandle != -1
            }
            MotionEvent.ACTION_MOVE -> {
                if (activeHandle == -1) return false
                val fx = ((event.x - imageRect.left) / imageRect.width()).coerceIn(0f, 1f)
                val fy = ((event.y - imageRect.top) / imageRect.height()).coerceIn(0f, 1f)
                quad[activeHandle * 2] = fx
                quad[activeHandle * 2 + 1] = fy
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                activeHandle = -1
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun findHandle(x: Float, y: Float): Int {
        for (i in 0 until 4) {
            if (hypot((x - px(i)).toDouble(), (y - py(i)).toDouble()) <= touchRadius) return i
        }
        return -1
    }
}
```

- [ ] **Step 2: Write review layouts**

`activity_review.xml`
```xml
<?xml version="1.0" encoding="utf-8"?>
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:orientation="vertical">

    <com.google.android.material.appbar.MaterialToolbar
        android:id="@+id/toolbar"
        android:layout_width="match_parent"
        android:layout_height="?attr/actionBarSize"
        android:background="@color/brand_blue"
        android:titleTextColor="@color/white" />

    <androidx.viewpager2.widget.ViewPager2
        android:id="@+id/pager"
        android:layout_width="match_parent"
        android:layout_height="0dp"
        android:layout_weight="1" />

    <HorizontalScrollView
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:padding="6dp"
        android:scrollbars="none">

        <LinearLayout
            android:id="@+id/actionBar"
            android:layout_width="wrap_content"
            android:layout_height="wrap_content"
            android:orientation="horizontal">

            <Button
                android:id="@+id/btnCrop"
                style="?attr/materialButtonOutlinedStyle"
                android:layout_width="wrap_content"
                android:layout_height="wrap_content"
                android:layout_marginEnd="4dp"
                android:text="@string/crop" />

            <Button
                android:id="@+id/btnRotate"
                style="?attr/materialButtonOutlinedStyle"
                android:layout_width="wrap_content"
                android:layout_height="wrap_content"
                android:layout_marginEnd="4dp"
                android:text="@string/rotate" />

            <Button
                android:id="@+id/btnDeletePage"
                style="?attr/materialButtonOutlinedStyle"
                android:layout_width="wrap_content"
                android:layout_height="wrap_content"
                android:layout_marginEnd="4dp"
                android:text="@string/delete_page" />

            <Button
                android:id="@+id/btnAddPage"
                style="?attr/materialButtonOutlinedStyle"
                android:layout_width="wrap_content"
                android:layout_height="wrap_content"
                android:layout_marginEnd="4dp"
                android:text="@string/add_page" />
        </LinearLayout>
    </HorizontalScrollView>
</LinearLayout>
```

`item_page.xml`
```xml
<?xml version="1.0" encoding="utf-8"?>
<FrameLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:background="@color/page_background">

    <ImageView
        android:id="@+id/pageImage"
        android:layout_width="match_parent"
        android:layout_height="match_parent"
        android:contentDescription="@string/no_pages"
        android:scaleType="centerInside" />
</FrameLayout>
```

`dialog_crop.xml`
```xml
<?xml version="1.0" encoding="utf-8"?>
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:background="@color/black"
    android:orientation="vertical">

    <TextView
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:padding="12dp"
        android:text="@string/crop"
        android:textColor="@color/white"
        android:textSize="18sp" />

    <com.essa.scanpro.ui.review.CropView
        android:id="@+id/cropView"
        android:layout_width="match_parent"
        android:layout_height="0dp"
        android:layout_weight="1" />

    <LinearLayout
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:gravity="end"
        android:padding="8dp">

        <Button
            android:id="@+id/btnCancelCrop"
            style="?attr/borderlessButtonStyle"
            android:layout_width="wrap_content"
            android:layout_height="wrap_content"
            android:text="@string/cancel"
            android:textColor="@color/white" />

        <Button
            android:id="@+id/btnApplyCrop"
            style="?attr/borderlessButtonStyle"
            android:layout_width="wrap_content"
            android:layout_height="wrap_content"
            android:text="@string/apply"
            android:textColor="@color/white" />
    </LinearLayout>
</LinearLayout>
```

- [ ] **Step 3: Implement pager adapter and ReviewActivity**

`ReviewPagerAdapter.kt`
```kotlin
package com.essa.scanpro.ui.review

import android.graphics.Bitmap
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.essa.scanpro.data.db.PageEntity
import com.essa.scanpro.databinding.ItemPageBinding
import com.essa.scanpro.imaging.PageRenderer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ReviewPagerAdapter : RecyclerView.Adapter<ReviewPagerAdapter.PageHolder>() {

    private val items = mutableListOf<PageEntity>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun submit(list: List<PageEntity>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    fun itemAt(position: Int): PageEntity? = items.getOrNull(position)

    fun pageCount(): Int = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageHolder {
        val binding = ItemPageBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return PageHolder(binding)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: PageHolder, position: Int) {
        val page = items[position]
        holder.binding.pageImage.tag = page.id
        holder.binding.pageImage.setImageBitmap(null)
        val context = holder.binding.root.context
        scope.launch {
            val bitmap: Bitmap? = withContext(Dispatchers.IO) {
                PageRenderer.render(context, page, 1600)
            }
            if (holder.binding.pageImage.tag == page.id) {
                holder.binding.pageImage.setImageBitmap(bitmap)
            }
        }
    }

    override fun onDetachedFromRecyclerView(recyclerView: RecyclerView) {
        scope.cancel()
        super.onDetachedFromRecyclerView(recyclerView)
    }

    class PageHolder(val binding: ItemPageBinding) : RecyclerView.ViewHolder(binding.root)
}
```

`ReviewActivity.kt`
```kotlin
package com.essa.scanpro.ui.review

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.viewpager2.widget.ViewPager2
import com.essa.scanpro.R
import com.essa.scanpro.ScanProApp
import com.essa.scanpro.data.PageCodecs
import com.essa.scanpro.data.db.PageEntity
import com.essa.scanpro.databinding.ActivityReviewBinding
import com.essa.scanpro.databinding.DialogCropBinding
import com.essa.scanpro.imaging.ImageOps
import com.essa.scanpro.imaging.PageRenderer
import com.essa.scanpro.ui.capture.CaptureActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ReviewActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_DOC_ID = "doc_id"

        fun newIntent(context: Context, documentId: String): Intent =
            Intent(context, ReviewActivity::class.java).putExtra(EXTRA_DOC_ID, documentId)
    }

    private lateinit var binding: ActivityReviewBinding
    private lateinit var adapter: ReviewPagerAdapter
    private val app by lazy { application as ScanProApp }
    private lateinit var documentId: String
    private var pages: List<PageEntity> = emptyList()

    private val addPageLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { reloadPages() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityReviewBinding.inflate(layoutInflater)
        setContentView(binding.root)

        documentId = intent.getStringExtra(EXTRA_DOC_ID) ?: run {
            finish()
            return
        }

        adapter = ReviewPagerAdapter()
        binding.pager.adapter = adapter
        binding.pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) = Unit
        })

        binding.btnCrop.setOnClickListener { currentPage()?.let(::showCropDialog) }
        binding.btnRotate.setOnClickListener { rotateCurrentPage() }
        binding.btnDeletePage.setOnClickListener { deleteCurrentPage() }
        binding.btnAddPage.setOnClickListener {
            val intent = Intent(this, CaptureActivity::class.java)
                .putExtra(CaptureActivity.EXTRA_TARGET_DOC_ID, documentId)
            addPageLauncher.launch(intent)
        }

        reloadPages()
        refreshTitle()
    }

    private fun currentPage(): PageEntity? = adapter.itemAt(binding.pager.currentItem)

    private suspend fun reloadPagesNow() {
        pages = app.repository.pages(documentId)
        if (pages.isEmpty()) {
            finish()
            return
        }
        adapter.submit(pages)
    }

    private fun reloadPages() {
        lifecycleScope.launch {
            reloadPagesNow()
            refreshTitle()
        }
    }

    private fun refreshTitle() {
        lifecycleScope.launch {
            binding.toolbar.title = app.repository.document(documentId)?.title ?: getString(R.string.app_name)
        }
    }

    private fun showCropDialog(page: PageEntity) {
        lifecycleScope.launch {
            val preview = withContext(Dispatchers.IO) {
                val base = ImageOps.decodeSampled(page.originalPath, 1600) ?: return@withContext null
                ImageOps.rotate(base, page.rotation)
            } ?: return@launch

            val dialog = Dialog(this@ReviewActivity, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
            val dialogBinding = DialogCropBinding.inflate(LayoutInflater.from(this@ReviewActivity))
            dialog.setContentView(dialogBinding.root)
            dialog.window?.setBackgroundDrawable(ColorDrawable(Color.BLACK))
            dialog.window?.setLayout(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            dialogBinding.cropView.setBitmap(preview)
            dialogBinding.btnCancelCrop.setOnClickListener { dialog.dismiss() }
            dialogBinding.btnApplyCrop.setOnClickListener {
                val fractions = dialogBinding.cropView.fractions()
                lifecycleScope.launch {
                    app.repository.updatePage(page.copy(crop = PageCodecs.encodeCrop(fractions)))
                    dialog.dismiss()
                    reloadPages()
                }
            }
            dialog.show()
        }
    }

    private fun rotateCurrentPage() {
        val page = currentPage() ?: return
        val rotated = page.copy(
            rotation = (page.rotation + 90) % 360,
            crop = null
        )
        lifecycleScope.launch {
            app.repository.updatePage(rotated)
            reloadPages()
        }
    }

    private fun deleteCurrentPage() {
        val page = currentPage() ?: return
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(R.string.delete_page)
            .setMessage(R.string.delete_page_message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.delete) { _, _ ->
                lifecycleScope.launch {
                    app.repository.deletePage(page)
                    reloadPages()
                }
            }
            .show()
    }
}
```

- [ ] **Step 4: Wire navigation**

Add to manifest:
```xml
<activity
    android:name=".ui.review.ReviewActivity"
    android:exported="false" />
```

In `CaptureActivity.finishWithShots()`, after creating a document capture the returned id and open review:
```kotlin
val createdId = app.repository.createDocument(null, shots.toList())
Toast.makeText(this@CaptureActivity, R.string.doc_created, Toast.LENGTH_SHORT).show()
setResult(RESULT_OK)
startActivity(com.essa.scanpro.ui.review.ReviewActivity.newIntent(this@CaptureActivity, createdId))
finish()
```
When `targetDocId != null`, keep the current behavior (Review refreshes on return).

In temporary `MainActivity`, add a button `btnOpenLast` to `activity_main.xml` and open the newest document:
```kotlin
binding.btnOpenLast.setOnClickListener {
    lifecycleScope.launch {
        val documents = app.repository.observeDocuments().first()
        documents.firstOrNull()?.let {
            startActivity(com.essa.scanpro.ui.review.ReviewActivity.newIntent(this@MainActivity, it.id))
        }
    }
}
```
Use `kotlinx.coroutines.flow.first` import: `import kotlinx.coroutines.flow.first`.

- [ ] **Step 5: Build and verify crop on device**

```bash
./gradlew :app:assembleDebug
```
Manual: capture a page, open review, drag corners, Apply, confirm preview is straightened; rotate twice; delete a page.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/com/essa/scanpro/ui/review app/src/main/java/com/essa/scanpro/imaging/PageRenderer.kt app/src/main/res/layout app/src/main/AndroidManifest.xml app/src/main/java/com/essa/scanpro/ui/main app/src/main/java/com/essa/scanpro/ui/capture
git commit -m "feat: review screen with perspective crop and rotation"
```

---

### Task 5: Library screen with search, rename, delete, import

**Files:**
- Create: `app/src/main/java/com/essa/scanpro/ui/main/DocumentAdapter.kt`
- Create: `app/src/main/java/com/essa/scanpro/ui/main/ThumbLoader.kt`
- Create: `app/src/main/res/layout/item_document.xml`
- Modify: `app/src/main/java/com/essa/scanpro/ui/main/MainActivity.kt` (replace temporary screen)
- Modify: `app/src/main/res/layout/activity_main.xml` (replace temporary layout)

**Interfaces:**
- Consumes: `repository.observeDocuments()`, `repository.deleteDocument`, `repository.rename`, `ReviewActivity.newIntent`, `CaptureActivity`.
- Produces: full library screen; tapping a document opens review; long-press opens rename/delete menu.

- [ ] **Step 1: Write library layouts**

`activity_main.xml`
```xml
<?xml version="1.0" encoding="utf-8"?>
<androidx.coordinatorlayout.widget.CoordinatorLayout xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:app="http://schemas.android.com/apk/res-auto"
    android:layout_width="match_parent"
    android:layout_height="match_parent">

    <LinearLayout
        android:layout_width="match_parent"
        android:layout_height="match_parent"
        android:orientation="vertical">

        <com.google.android.material.appbar.MaterialToolbar
            android:id="@+id/toolbar"
            android:layout_width="match_parent"
            android:layout_height="?attr/actionBarSize"
            android:background="@color/brand_blue"
            android:title="@string/library"
            android:titleTextColor="@color/white"
            app:menu="@menu/menu_main" />

        <EditText
            android:id="@+id/editSearch"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:layout_margin="8dp"
            android:hint="@string/search_hint"
            android:imeOptions="actionSearch"
            android:inputType="text"
            android:maxLines="1" />

        <TextView
            android:id="@+id/txtEmpty"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:gravity="center"
            android:padding="32dp"
            android:text="@string/empty_library"
            android:textSize="18sp"
            android:visibility="gone" />

        <TextView
            android:id="@+id/txtEmptyHint"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:gravity="center"
            android:text="@string/empty_library_hint"
            android:visibility="gone" />

        <androidx.recyclerview.widget.RecyclerView
            android:id="@+id/recycler"
            android:layout_width="match_parent"
            android:layout_height="0dp"
            android:layout_weight="1"
            android:padding="6dp"
            android:clipToPadding="false" />
    </LinearLayout>

    <com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton
        android:id="@+id/fabScan"
        android:layout_width="wrap_content"
        android:layout_height="wrap_content"
        android:layout_gravity="bottom|end"
        android:layout_margin="16dp"
        android:text="@string/scan_new"
        app:icon="@android:drawable/ic_menu_camera" />
</androidx.coordinatorlayout.widget.CoordinatorLayout>
```

`res/menu/menu_main.xml`
```xml
<?xml version="1.0" encoding="utf-8"?>
<menu xmlns:android="http://schemas.android.com/apk/res/android">
    <item
        android:id="@+id/action_import"
        android:title="@string/import_images"
        android:showAsAction="never" />
</menu>
```

`item_document.xml`
```xml
<?xml version="1.0" encoding="utf-8"?>
<com.google.android.material.card.MaterialCardView xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:app="http://schemas.android.com/apk/res-auto"
    android:layout_width="match_parent"
    android:layout_height="wrap_content"
    android:layout_margin="6dp"
    app:cardCornerRadius="10dp"
    app:cardElevation="2dp">

    <LinearLayout
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:orientation="vertical">

        <ImageView
            android:id="@+id/imageThumb"
            android:layout_width="match_parent"
            android:layout_height="160dp"
            android:background="@color/page_background"
            android:contentDescription="@string/library"
            android:scaleType="centerCrop" />

        <TextView
            android:id="@+id/txtTitle"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:ellipsize="end"
            android:maxLines="1"
            android:paddingStart="10dp"
            android:paddingTop="8dp"
            android:paddingEnd="10dp"
            android:textSize="15sp" />

        <TextView
            android:id="@+id/txtMeta"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:paddingStart="10dp"
            android:paddingEnd="10dp"
            android:paddingBottom="8dp"
            android:textSize="12sp" />
    </LinearLayout>
</com.google.android.material.card.MaterialCardView>
```

- [ ] **Step 2: Implement thumbnail loader and adapter**

`ThumbLoader.kt`
```kotlin
package com.essa.scanpro.ui.main

import android.graphics.Bitmap
import android.util.LruCache
import com.essa.scanpro.imaging.ImageOps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object ThumbLoader {

    private val cache = LruCache<String, Bitmap>(48)

    suspend fun load(path: String?): Bitmap? {
        if (path.isNullOrBlank()) return null
        cache.get(path)?.let { return it }
        val bitmap = withContext(Dispatchers.IO) { ImageOps.decodeSampled(path, 400) }
        if (bitmap != null) cache.put(path, bitmap)
        return bitmap
    }
}
```

`DocumentAdapter.kt`
```kotlin
package com.essa.scanpro.ui.main

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.essa.scanpro.data.db.DocumentEntity
import com.essa.scanpro.databinding.ItemDocumentBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class DocumentAdapter(
    private val onClick: (DocumentEntity) -> Unit,
    private val onLongClick: (DocumentEntity) -> Unit
) : RecyclerView.Adapter<DocumentAdapter.DocumentHolder>() {

    private val items = mutableListOf<DocumentEntity>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun submit(list: List<DocumentEntity>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DocumentHolder {
        val binding = ItemDocumentBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return DocumentHolder(binding)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: DocumentHolder, position: Int) {
        val document = items[position]
        holder.binding.txtTitle.text = document.title
        holder.binding.txtMeta.text = holder.binding.root.context.getString(com.essa.scanpro.R.string.pages_count, document.pageCount)
        holder.binding.imageThumb.tag = document.id
        holder.binding.imageThumb.setImageBitmap(null)

        scope.launch {
            val bitmap = ThumbLoader.load(document.thumbPath)
            if (holder.binding.imageThumb.tag == document.id) {
                holder.binding.imageThumb.setImageBitmap(bitmap)
            }
        }

        holder.binding.root.setOnClickListener { onClick(document) }
        holder.binding.root.setOnLongClickListener {
            onLongClick(document)
            true
        }
    }

    override fun onDetachedFromRecyclerView(recyclerView: RecyclerView) {
        scope.cancel()
        super.onDetachedFromRecyclerView(recyclerView)
    }

    class DocumentHolder(val binding: ItemDocumentBinding) : RecyclerView.ViewHolder(binding.root)
}
```

- [ ] **Step 3: Replace `MainActivity` with the library**

```kotlin
package com.essa.scanpro.ui.main

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.widget.EditText
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.GridLayoutManager
import com.essa.scanpro.R
import com.essa.scanpro.ScanProApp
import com.essa.scanpro.data.db.DocumentEntity
import com.essa.scanpro.databinding.ActivityMainBinding
import com.essa.scanpro.ui.capture.CaptureActivity
import com.essa.scanpro.ui.review.ReviewActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var adapter: DocumentAdapter
    private val app by lazy { application as ScanProApp }
    private var allDocuments: List<DocumentEntity> = emptyList()
    private var query: String = ""

    private val importLauncher = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris -> importImages(uris) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        adapter = DocumentAdapter(
            onClick = { startActivity(ReviewActivity.newIntent(this, it.id)) },
            onLongClick = { showDocumentMenu(it) }
        )
        binding.recycler.layoutManager = GridLayoutManager(this, 2)
        binding.recycler.adapter = adapter

        binding.fabScan.setOnClickListener {
            startActivity(Intent(this, CaptureActivity::class.java))
        }
        binding.toolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == R.id.action_import) {
                importLauncher.launch(arrayOf("image/*"))
                true
            } else false
        }

        binding.editSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                query = s?.toString()?.trim().orEmpty()
                render()
            }
        })

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.repository.observeDocuments().collect { documents ->
                    allDocuments = documents
                    render()
                }
            }
        }
    }

    private fun render() {
        val filtered = if (query.isEmpty()) allDocuments else allDocuments.filter {
            it.title.contains(query, ignoreCase = true)
        }
        adapter.submit(filtered)
        val empty = filtered.isEmpty()
        binding.txtEmpty.visibility = if (empty) android.view.View.VISIBLE else android.view.View.GONE
        binding.txtEmptyHint.visibility = binding.txtEmpty.visibility
        binding.recycler.visibility = if (empty) android.view.View.GONE else android.view.View.VISIBLE
    }

    private fun showDocumentMenu(document: DocumentEntity) {
        val options = arrayOf(getString(R.string.rename), getString(R.string.delete))
        AlertDialog.Builder(this)
            .setTitle(document.title)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> showRenameDialog(document)
                    1 -> showDeleteDialog(document)
                }
            }
            .show()
    }

    private fun showRenameDialog(document: DocumentEntity) {
        val input = EditText(this).apply { setText(document.title) }
        AlertDialog.Builder(this)
            .setTitle(R.string.rename_title)
            .setView(input)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.save) { _, _ ->
                val title = input.text.toString().trim()
                if (title.isNotEmpty()) lifecycleScope.launch {
                    app.repository.rename(document.id, title)
                }
            }
            .show()
    }

    private fun showDeleteDialog(document: DocumentEntity) {
        AlertDialog.Builder(this)
            .setTitle(R.string.delete_title)
            .setMessage(R.string.delete_message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.delete) { _, _ ->
                lifecycleScope.launch { app.repository.deleteDocument(document.id) }
            }
            .show()
    }

    private fun importImages(uris: List<Uri>) {
        if (uris.isEmpty()) return
        lifecycleScope.launch {
            val files = withContext(Dispatchers.IO) {
                uris.mapNotNull { uri ->
                    runCatching {
                        val file = app.paths.newTmpFile("import")
                        contentResolver.openInputStream(uri)?.use { input ->
                            file.outputStream().use { output -> input.copyTo(output) }
                        }
                        file
                    }.getOrNull()
                }
            }
            if (files.isEmpty()) {
                Toast.makeText(this@MainActivity, R.string.import_failed, Toast.LENGTH_LONG).show()
                return@launch
            }
            val documentId = app.repository.createDocument(null, files)
            startActivity(ReviewActivity.newIntent(this@MainActivity, documentId))
        }
    }
}
```

- [ ] **Step 4: Build and verify library**

```bash
./gradlew :app:assembleDebug
```
Manual: create/import documents, search by title, rename, delete with confirmation; empty state appears when the library is empty.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/essa/scanpro/ui/main app/src/main/res/layout app/src/main/res/menu
git commit -m "feat: document library with search, rename, delete, and import"
```

---

### Task 6: Filters

**Files:**
- Create: `app/src/main/java/com/essa/scanpro/imaging/Filters.kt`
- Modify: `app/src/main/java/com/essa/scanpro/imaging/PageRenderer.kt`
- Modify: `app/src/main/res/layout/activity_review.xml` (filter chips row)
- Modify: `ReviewActivity` (chip wiring)

**Interfaces:**
- Produces: `Filters.apply(source: Bitmap, type: FilterType): Bitmap`; `PageRenderer` applies the page filter after crop.
- `FilterType` values: `ORIGINAL`, `AUTO`, `BW`, `GRAY`, `LIGHTEN`.

- [ ] **Step 1: Implement filter engine**

`Filters.kt`
```kotlin
package com.essa.scanpro.imaging

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import com.essa.scanpro.data.FilterType

object Filters {

    fun apply(source: Bitmap, type: FilterType): Bitmap = when (type) {
        FilterType.ORIGINAL -> source
        FilterType.GRAY -> applyColorMatrix(source, ColorMatrix().apply { setSaturation(0f) })
        FilterType.AUTO -> applyColorMatrix(source, contrastBrightness(1.25f, 8f))
        FilterType.LIGHTEN -> applyColorMatrix(source, contrastBrightness(1.05f, 28f))
        FilterType.BW -> binarize(source, 140)
    }

    private fun contrastBrightness(contrast: Float, brightness: Float): ColorMatrix {
        val translate = (-0.5f * contrast + 0.5f) * 255f + brightness
        return ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, translate,
                0f, contrast, 0f, 0f, translate,
                0f, 0f, contrast, 0f, translate,
                0f, 0f, 0f, 1f, 0f
            )
        )
    }

    private fun applyColorMatrix(source: Bitmap, matrix: ColorMatrix): Bitmap {
        val output = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(matrix)
        }
        canvas.drawBitmap(source, 0f, 0f, paint)
        return output
    }

    private fun binarize(source: Bitmap, threshold: Int): Bitmap {
        val width = source.width
        val height = source.height
        val pixels = IntArray(width * height)
        source.getPixels(pixels, 0, width, 0, 0, width, height)
        for (index in pixels.indices) {
            val pixel = pixels[index]
            val red = (pixel shr 16) and 0xFF
            val green = (pixel shr 8) and 0xFF
            val blue = pixel and 0xFF
            val luminance = (red * 299 + green * 587 + blue * 114) / 1000
            pixels[index] = if (luminance < threshold) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }
}
```

`PageRenderer.render` final body (replace the crop return):
```kotlin
val cropped = if (crop != null) {
    ImageOps.cropToQuad(rotated, PageCodecs.toPixels(crop, rotated.width, rotated.height))
} else rotated
return Filters.apply(cropped, FilterType.valueOf(page.filter))
```
Add import `com.essa.scanpro.data.FilterType`.

- [ ] **Step 2: Add filter chips to review layout**

Insert above the bottom buttons in `activity_review.xml`:
```xml
<HorizontalScrollView
    android:layout_width="match_parent"
    android:layout_height="wrap_content"
    android:paddingStart="6dp">

    <com.google.android.material.chip.ChipGroup
        android:id="@+id/chipGroupFilters"
        android:layout_width="wrap_content"
        android:layout_height="wrap_content"
        app:singleSelection="true"
        app:selectionRequired="true" />
</HorizontalScrollView>
```
Add `xmlns:app="http://schemas.android.com/apk/res-auto"` to the root.

- [ ] **Step 3: Wire chips in `ReviewActivity`**

Add after `reloadPages()` in `onCreate`:
```kotlin
setupFilterChips()
```

New methods:
```kotlin
private fun setupFilterChips() {
    com.essa.scanpro.data.FilterType.values().forEach { type ->
        val chip = com.google.android.material.chip.Chip(this).apply {
            text = filterLabel(type)
            tag = type
            isCheckable = true
            isClickable = true
        }
        binding.chipGroupFilters.addView(chip)
    }
    binding.chipGroupFilters.setOnCheckedStateChangeListener { group, checkedIds ->
        val chip = group.findViewById<com.google.android.material.chip.Chip>(checkedIds.firstOrNull() ?: return@setOnCheckedStateChangeListener)
        val type = chip.tag as com.essa.scanpro.data.FilterType
        val page = currentPage() ?: return@setOnCheckedStateChangeListener
        if (page.filter != type.name) {
            lifecycleScope.launch {
                app.repository.updatePage(page.copy(filter = type.name))
                reloadPages()
            }
        }
    }
}

private fun filterLabel(type: com.essa.scanpro.data.FilterType): Int = when (type) {
    com.essa.scanpro.data.FilterType.ORIGINAL -> R.string.filter_original
    com.essa.scanpro.data.FilterType.AUTO -> R.string.filter_auto
    com.essa.scanpro.data.FilterType.BW -> R.string.filter_bw
    com.essa.scanpro.data.FilterType.GRAY -> R.string.filter_gray
    com.essa.scanpro.data.FilterType.LIGHTEN -> R.string.filter_lighten
}
```

Note: after `reloadPages`, checked chip must reflect the current page's filter. Add at the end of `reloadPagesNow()`:
```kotlin
binding.chipGroupFilters.children.forEach { child ->
    val chip = child as? com.google.android.material.chip.Chip ?: return@forEach
    chip.isChecked = (chip.tag as? com.essa.scanpro.data.FilterType)?.name == pages.getOrNull(binding.pager.currentItem)?.filter
}
```
(Import `androidx.core.view.children`.)

- [ ] **Step 4: Build and verify filters visually**

```bash
./gradlew :app:assembleDebug
```
Manual: switch all five filters on a page; confirm B&W becomes high-contrast black/white and gray removes color.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/essa/scanpro/imaging/Filters.kt app/src/main/java/com/essa/scanpro/imaging/PageRenderer.kt app/src/main/java/com/essa/scanpro/ui/review app/src/main/res/layout
git commit -m "feat: page filters"
```

---

### Task 7: PDF export (TDD layout math)

**Files:**
- Create: `app/src/main/java/com/essa/scanpro/pdf/PdfPageLayout.kt`
- Create: `app/src/main/java/com/essa/scanpro/pdf/PdfExporter.kt`
- Create: `app/src/main/res/layout/dialog_export.xml`
- Test: `app/src/test/java/com/essa/scanpro/pdf/PdfPageLayoutTest.kt`
- Modify: `ReviewActivity` (export button, dialog, open result)

**Interfaces:**
- Produces:
  - `data class ImageRect(val x: Float, val y: Float, val width: Float, val height: Float)`
  - `PdfPageLayout.fit(imageWidth: Int, imageHeight: Int, pageWidth: Float, pageHeight: Float): ImageRect`
  - `PdfPageLayout.autoPageSize(imageWidth: Int, imageHeight: Int): Pair<Float, Float>`
  - `PdfExporter.export(context, pages, output, a4, quality, password): File` (suspend, IO)

- [ ] **Step 1: Write failing layout tests**

`PdfPageLayoutTest.kt`
```kotlin
package com.essa.scanpro.pdf

import org.junit.Assert.assertEquals
import org.junit.Test

class PdfPageLayoutTest {

    @Test
    fun fitsPortraitImageCenteredOnA4() {
        val rect = PdfPageLayout.fit(1000, 1414, 595f, 842f)
        assertEquals(0f, rect.x, 0.5f)
        assertEquals(0f, rect.y, 0.5f)
        assertEquals(595f, rect.width, 0.5f)
        assertEquals(841.3f, rect.height, 1f)
    }

    @Test
    fun fitsLandscapeImageCenteredVertically() {
        val rect = PdfPageLayout.fit(2000, 1000, 595f, 842f)
        assertEquals(0f, rect.x, 0.5f)
        assertEquals((842f - 297.5f) / 2f, rect.y, 0.6f)
        assertEquals(595f, rect.width, 0.5f)
        assertEquals(297.5f, rect.height, 0.6f)
    }

    @Test
    fun autoPageSizeKeepsAspectRatio() {
        val size = PdfPageLayout.autoPageSize(1000, 2000)
        assertEquals(421f, size.first, 0.6f)
        assertEquals(842f, size.second, 0.6f)
    }
}
```

- [ ] **Step 2: Run tests to verify they fail**

```bash
./gradlew :app:testDebugUnitTest --tests "com.essa.scanpro.pdf.PdfPageLayoutTest"
```
Expected: compilation FAILURE.

- [ ] **Step 3: Implement layout math and exporter**

`PdfPageLayout.kt`
```kotlin
package com.essa.scanpro.pdf

import kotlin.math.max
import kotlin.math.min

data class ImageRect(val x: Float, val y: Float, val width: Float, val height: Float)

object PdfPageLayout {

    fun fit(imageWidth: Int, imageHeight: Int, pageWidth: Float, pageHeight: Float): ImageRect {
        val scale = min(pageWidth / imageWidth, pageHeight / imageHeight)
        val width = imageWidth * scale
        val height = imageHeight * scale
        return ImageRect((pageWidth - width) / 2f, (pageHeight - height) / 2f, width, height)
    }

    fun autoPageSize(imageWidth: Int, imageHeight: Int): Pair<Float, Float> {
        val longest = max(imageWidth, imageHeight).toFloat()
        val scale = 842f / longest
        return imageWidth * scale to imageHeight * scale
    }
}
```

`PdfExporter.kt`
```kotlin
package com.essa.scanpro.pdf

import android.content.Context
import android.graphics.Bitmap
import com.essa.scanpro.data.db.PageEntity
import com.essa.scanpro.imaging.PageRenderer
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

object PdfExporter {

    suspend fun export(
        context: Context,
        pages: List<PageEntity>,
        output: File,
        a4: Boolean,
        quality: Int,
        password: String?
    ): File = withContext(Dispatchers.IO) {
        val document = PDDocument()
        try {
            pages.forEach { page ->
                val bitmap: Bitmap = PageRenderer.render(context, page, 2000) ?: return@forEach
                val jpeg = ByteArrayOutputStream().also {
                    bitmap.compress(Bitmap.CompressFormat.JPEG, quality, it)
                }.toByteArray()

                val (pageWidth, pageHeight) = if (a4) {
                    595f to 842f
                } else {
                    PdfPageLayout.autoPageSize(bitmap.width, bitmap.height)
                }

                val pdfPage = PDPage(PDRectangle(pageWidth, pageHeight))
                document.addPage(pdfPage)
                val image = PDImageXObject.createFromByteArray(document, jpeg, "page")
                PDPageContentStream(document, pdfPage).use { stream ->
                    val rect = PdfPageLayout.fit(bitmap.width, bitmap.height, pageWidth, pageHeight)
                    stream.drawImage(image, rect.x, rect.y, rect.width, rect.height)
                }
                bitmap.recycle()
            }

            if (!password.isNullOrBlank()) {
                val policy = StandardProtectionPolicy(password, password, AccessPermission())
                document.protect(policy)
            }

            output.parentFile?.mkdirs()
            document.save(output)
        } finally {
            document.close()
        }
        output
    }
}
```

- [ ] **Step 4: Write export dialog and wire the button**

`dialog_export.xml`
```xml
<?xml version="1.0" encoding="utf-8"?>
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="wrap_content"
    android:orientation="vertical"
    android:padding="20dp">

    <EditText
        android:id="@+id/editName"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:hint="@string/file_name"
        android:inputType="text" />

    <TextView
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:layout_marginTop="10dp"
        android:text="@string/quality" />

    <RadioGroup
        android:id="@+id/radioQuality"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:orientation="horizontal">

        <RadioButton
            android:id="@+id/radioLow"
            android:layout_width="wrap_content"
            android:layout_height="wrap_content"
            android:text="@string/quality_low" />

        <RadioButton
            android:id="@+id/radioMedium"
            android:layout_width="wrap_content"
            android:layout_height="wrap_content"
            android:checked="true"
            android:text="@string/quality_medium" />

        <RadioButton
            android:id="@+id/radioHigh"
            android:layout_width="wrap_content"
            android:layout_height="wrap_content"
            android:text="@string/quality_high" />
    </RadioGroup>

    <TextView
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:layout_marginTop="10dp"
        android:text="@string/page_size" />

    <RadioGroup
        android:id="@+id/radioSize"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:orientation="horizontal">

        <RadioButton
            android:id="@+id/radioA4"
            android:layout_width="wrap_content"
            android:layout_height="wrap_content"
            android:checked="true"
            android:text="@string/size_a4" />

        <RadioButton
            android:id="@+id/radioAuto"
            android:layout_width="wrap_content"
            android:layout_height="wrap_content"
            android:text="@string/size_auto" />
    </RadioGroup>

    <EditText
        android:id="@+id/editPassword"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:layout_marginTop="10dp"
        android:hint="@string/password_optional"
        android:inputType="textPassword" />
</LinearLayout>
```

Add an export button to the `@+id/actionBar` row in `activity_review.xml` (append after `btnAddPage`):
```xml
<Button
    android:id="@+id/btnExport"
    style="?attr/materialButtonOutlinedStyle"
    android:layout_width="wrap_content"
    android:layout_height="wrap_content"
    android:layout_marginEnd="4dp"
    android:text="@string/export_pdf" />
```

Add to `ReviewActivity.onCreate`:
```kotlin
binding.btnExport.setOnClickListener { showExportDialog() }
```

Methods:
```kotlin
private fun showExportDialog() {
    val dialogBinding = com.essa.scanpro.databinding.DialogExportBinding.inflate(layoutInflater)
    lifecycleScope.launch {
        dialogBinding.editName.setText(app.repository.document(documentId)?.title ?: getString(R.string.untitled))
    }

    androidx.appcompat.app.AlertDialog.Builder(this)
        .setTitle(R.string.export_title)
        .setView(dialogBinding.root)
        .setNegativeButton(R.string.cancel, null)
        .setPositiveButton(R.string.export_pdf) { _, _ ->
            val name = dialogBinding.editName.text.toString().trim().ifEmpty { "ScanPro document" }
            val quality = when (dialogBinding.radioQuality.checkedRadioButtonId) {
                R.id.radioLow -> 70
                R.id.radioHigh -> 95
                else -> 85
            }
            val a4 = dialogBinding.radioSize.checkedRadioButtonId == R.id.radioA4
            val password = dialogBinding.editPassword.text.toString().ifBlank { null }
            exportPdf(name, a4, quality, password)
        }
        .show()
}

private fun exportPdf(name: String, a4: Boolean, quality: Int, password: String?) {
    val progress = android.app.ProgressDialog.show(this, "", getString(R.string.exporting), true, false)
    lifecycleScope.launch {
        try {
            val safeName = name.replace(Regex("[^\\p{L}\\p{N} _-]"), "_")
            val output = java.io.File(app.paths.exportsDir, "$safeName.pdf")
            com.essa.scanpro.pdf.PdfExporter.export(
                this@ReviewActivity,
                app.repository.pages(documentId),
                output,
                a4,
                quality,
                password
            )
            progress.dismiss()
            Toast.makeText(this@ReviewActivity, R.string.export_done, Toast.LENGTH_SHORT).show()
            openPdf(output)
        } catch (error: Exception) {
            progress.dismiss()
            Toast.makeText(this@ReviewActivity, R.string.export_failed, Toast.LENGTH_LONG).show()
        }
    }
}

private fun openPdf(file: java.io.File) {
    val uri = androidx.core.content.FileProvider.getUriForFile(
        this,
        "${packageName}.fileprovider",
        file
    )
    val intent = android.content.Intent(android.content.Intent.ACTION_VIEW)
        .setDataAndType(uri, "application/pdf")
        .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { startActivity(intent) }
}
```

- [ ] **Step 5: Run tests, build, and verify the PDF**

```bash
./gradlew :app:testDebugUnitTest --tests "com.essa.scanpro.pdf.PdfPageLayoutTest"
./gradlew :app:assembleDebug
```
Manual: export a 2-page document with password `1234`; open it in an external PDF reader; verify pages straight and readable; verify password prompt appears.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/com/essa/scanpro/pdf app/src/test/java/com/essa/scanpro/pdf app/src/main/res/layout app/src/main/java/com/essa/scanpro/ui/review
git commit -m "feat: PDF export with A4/auto sizing and optional password"
```

---

### Task 8: Offline OCR (Arabic + English)

**Files:**
- Create: `app/src/main/assets/tessdata/ara.traineddata`, `eng.traineddata` (downloaded)
- Create: `app/src/main/java/com/essa/scanpro/ocr/OcrEngine.kt`
- Create: `app/src/main/java/com/essa/scanpro/ui/ocr/OcrResultActivity.kt`
- Create: `app/src/main/res/layout/activity_ocr_result.xml`
- Modify: `AndroidManifest.xml`, `activity_review.xml`, `ReviewActivity`

**Interfaces:**
- Produces: `OcrEngine.recognize(context, page): String` (suspend, background); `OcrResultActivity.newIntent(context, text): Intent`.

- [ ] **Step 1: Download OCR language data**

```bash
mkdir -p app/src/main/assets/tessdata
curl -L -o app/src/main/assets/tessdata/ara.traineddata https://github.com/tesseract-ocr/tessdata_fast/raw/main/ara.traineddata
curl -L -o app/src/main/assets/tessdata/eng.traineddata https://github.com/tesseract-ocr/tessdata_fast/raw/main/eng.traineddata
ls -l app/src/main/assets/tessdata
```
Expected: two files, each larger than 500 KB.

- [ ] **Step 2: Implement OCR engine**

`OcrEngine.kt`
```kotlin
package com.essa.scanpro.ocr

import android.content.Context
import com.essa.scanpro.data.db.PageEntity
import com.essa.scanpro.imaging.PageRenderer
import com.googlecode.tesseract.android.TessBaseAPI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

object OcrEngine {

    private val mutex = Mutex()

    suspend fun recognize(context: Context, page: PageEntity): String = withContext(Dispatchers.Default) {
        mutex.withLock {
            copyAssets(context)
            val bitmap = PageRenderer.render(context, page, 2400) ?: return@withLock ""
            val api = TessBaseAPI()
            try {
                if (!api.init(context.filesDir.absolutePath, "ara+eng")) return@withLock ""
                api.pageSegMode = TessBaseAPI.PageSegMode.PSM_AUTO
                api.setImage(bitmap)
                api.utF8Text ?: ""
            } finally {
                api.recycle()
                bitmap.recycle()
            }
        }
    }

    private fun copyAssets(context: Context) {
        val targetDir = File(context.filesDir, "tessdata").apply { mkdirs() }
        listOf("ara.traineddata", "eng.traineddata").forEach { name ->
            val target = File(targetDir, name)
            if (!target.exists() || target.length() < 500_000L) {
                context.assets.open("tessdata/$name").use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                }
            }
        }
    }
}
```

- [ ] **Step 3: Implement OCR result screen**

`activity_ocr_result.xml`
```xml
<?xml version="1.0" encoding="utf-8"?>
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:orientation="vertical">

    <com.google.android.material.appbar.MaterialToolbar
        android:id="@+id/toolbar"
        android:layout_width="match_parent"
        android:layout_height="?attr/actionBarSize"
        android:background="@color/brand_blue"
        android:title="@string/ocr_result"
        android:titleTextColor="@color/white" />

    <ScrollView
        android:layout_width="match_parent"
        android:layout_height="0dp"
        android:layout_weight="1">

        <TextView
            android:id="@+id/txtResult"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:padding="16dp"
            android:textDirection="locale"
            android:textIsSelectable="true"
            android:textSize="16sp" />
    </ScrollView>

    <LinearLayout
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:orientation="horizontal"
        android:padding="8dp">

        <Button
            android:id="@+id/btnCopy"
            android:layout_width="0dp"
            android:layout_height="wrap_content"
            android:layout_weight="1"
            android:text="@string/copy_text" />

        <Button
            android:id="@+id/btnSaveTxt"
            android:layout_width="0dp"
            android:layout_height="wrap_content"
            android:layout_weight="1"
            android:text="@string/save_txt" />
    </LinearLayout>
</LinearLayout>
```

`OcrResultActivity.kt`
```kotlin
package com.essa.scanpro.ui.ocr

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.essa.scanpro.R
import com.essa.scanpro.ScanProApp
import com.essa.scanpro.databinding.ActivityOcrResultBinding
import java.io.File

class OcrResultActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_TEXT = "text"
        fun newIntent(context: Context, text: String): Intent =
            Intent(context, OcrResultActivity::class.java).putExtra(EXTRA_TEXT, text)
    }

    private lateinit var binding: ActivityOcrResultBinding
    private val app by lazy { application as ScanProApp }
    private var text: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityOcrResultBinding.inflate(layoutInflater)
        setContentView(binding.root)
        text = intent.getStringExtra(EXTRA_TEXT).orEmpty()
        binding.txtResult.text = text

        binding.btnCopy.setOnClickListener {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("OCR", text))
            Toast.makeText(this, R.string.copied, Toast.LENGTH_SHORT).show()
        }

        binding.btnSaveTxt.setOnClickListener {
            val file = File(app.paths.exportsDir, "ocr_${System.currentTimeMillis()}.txt")
            file.parentFile?.mkdirs()
            file.writeText(text)
            Toast.makeText(this, R.string.txt_saved, Toast.LENGTH_SHORT).show()
        }
    }
}
```

- [ ] **Step 4: Wire OCR into review**

Manifest:
```xml
<activity
    android:name=".ui.ocr.OcrResultActivity"
    android:exported="false" />
```

`activity_review.xml`: add a `btnOcr` button with text `@string/ocr` inside the `@+id/actionBar` row (append after `btnExport`), using `android:layout_width="wrap_content"`, `android:layout_height="wrap_content"`, `android:layout_marginEnd="4dp"`, and `style="?attr/materialButtonOutlinedStyle"`.

`ReviewActivity`:
```kotlin
binding.btnOcr.setOnClickListener { runOcr() }
```

```kotlin
private fun runOcr() {
    val page = currentPage() ?: return
    val progress = android.app.ProgressDialog.show(this, "", getString(R.string.ocr_running), true, false)
    lifecycleScope.launch {
        val text = com.essa.scanpro.ocr.OcrEngine.recognize(this@ReviewActivity, page)
        progress.dismiss()
        if (text.isBlank()) {
            Toast.makeText(this@ReviewActivity, R.string.ocr_empty, Toast.LENGTH_LONG).show()
        } else {
            app.repository.updatePage(page.copy(ocrText = text))
            startActivity(com.essa.scanpro.ui.ocr.OcrResultActivity.newIntent(this@ReviewActivity, text))
        }
    }
}
```

- [ ] **Step 5: Build and verify OCR**

```bash
./gradlew :app:assembleDebug
```
Manual: photograph a printed Arabic sentence and an English one; run OCR; verify readable text appears; copy and save TXT work.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/assets app/src/main/java/com/essa/scanpro/ocr app/src/main/java/com/essa/scanpro/ui/ocr app/src/main/res/layout app/src/main/java/com/essa/scanpro/ui/review app/src/main/AndroidManifest.xml
git commit -m "feat: offline Arabic and English OCR"
```

---

### Task 9: Signature drawing and overlay (TDD overlay math)

**Files:**
- Create: `app/src/main/java/com/essa/scanpro/signature/OverlayMath.kt`
- Create: `app/src/main/java/com/essa/scanpro/signature/SignatureCanvasView.kt`
- Create: `app/src/main/java/com/essa/scanpro/ui/signature/SignatureActivity.kt`
- Create: `app/src/main/res/layout/activity_signature.xml`
- Test: `app/src/test/java/com/essa/scanpro/signature/OverlayMathTest.kt`
- Modify: `PageRenderer`, `ReviewActivity`, `ReviewPagerAdapter`, `item_page.xml`, `activity_review.xml`, `AndroidManifest.xml`

**Interfaces:**
- Produces:
  - `OverlayMath.placement(data: SignatureOverlayData, pageW: Int, pageH: Int, sigW: Int, sigH: Int): OverlayPlacement`
  - `SignatureActivity` saves PNG to `StoragePaths.signaturesDir` and returns the file name via result intent extra `signature_file`.
  - Page overlay stored in `PageEntity.signature` via `PageCodecs.encodeSignature`.

- [ ] **Step 1: Write failing overlay tests**

`OverlayMathTest.kt`
```kotlin
package com.essa.scanpro.signature

import com.essa.scanpro.data.SignatureOverlayData
import org.junit.Assert.assertEquals
import org.junit.Test

class OverlayMathTest {

    @Test
    fun placementUsesFractionsAndKeepsAspectRatio() {
        val data = SignatureOverlayData(0.5f, 0.25f, 0.4f, 0f, "sig.png")
        val placement = OverlayMath.placement(data, 1000, 2000, 400, 200)
        assertEquals(500f, placement.centerX, 0.01f)
        assertEquals(500f, placement.centerY, 0.01f)
        assertEquals(400f, placement.width, 0.01f)
        assertEquals(200f, placement.height, 0.01f)
    }

    @Test
    fun clampsFractionsIntoPage() {
        assertEquals(0f to 0f, OverlayMath.clampFractions(-0.2f, -1f))
        assertEquals(1f to 1f, OverlayMath.clampFractions(2f, 3f))
    }
}
```

- [ ] **Step 2: Run tests to verify they fail**

```bash
./gradlew :app:testDebugUnitTest --tests "com.essa.scanpro.signature.OverlayMathTest"
```
Expected: compilation FAILURE.

- [ ] **Step 3: Implement overlay math and canvas**

`OverlayMath.kt`
```kotlin
package com.essa.scanpro.signature

import com.essa.scanpro.data.SignatureOverlayData

data class OverlayPlacement(
    val centerX: Float,
    val centerY: Float,
    val width: Float,
    val height: Float
)

object OverlayMath {

    fun placement(
        data: SignatureOverlayData,
        pageWidth: Int,
        pageHeight: Int,
        signatureWidth: Int,
        signatureHeight: Int
    ): OverlayPlacement {
        val width = data.widthFrac * pageWidth
        val height = if (signatureWidth > 0) {
            width * signatureHeight / signatureWidth
        } else {
            width
        }
        return OverlayPlacement(
            centerX = data.xFrac * pageWidth,
            centerY = data.yFrac * pageHeight,
            width = width,
            height = height
        )
    }

    fun clampFractions(x: Float, y: Float): Pair<Float, Float> =
        x.coerceIn(0f, 1f) to y.coerceIn(0f, 1f)
}
```

`SignatureCanvasView.kt`
```kotlin
package com.essa.scanpro.signature

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View

class SignatureCanvasView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val path = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        style = Paint.Style.STROKE
        strokeWidth = 4f * resources.displayMetrics.density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    fun clear() {
        path.reset()
        invalidate()
    }

    fun toBitmap(): Bitmap {
        val bitmap = Bitmap.createBitmap(
            width.coerceAtLeast(1),
            height.coerceAtLeast(1),
            Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.TRANSPARENT)
        canvas.drawPath(path, paint)
        return bitmap
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawPath(path, paint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> path.moveTo(event.x, event.y)
            MotionEvent.ACTION_MOVE -> path.lineTo(event.x, event.y)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> path.lineTo(event.x, event.y)
        }
        invalidate()
        return true
    }
}
```

- [ ] **Step 4: Implement signature screen**

`activity_signature.xml`
```xml
<?xml version="1.0" encoding="utf-8"?>
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:background="@color/white"
    android:orientation="vertical">

    <com.google.android.material.appbar.MaterialToolbar
        android:id="@+id/toolbar"
        android:layout_width="match_parent"
        android:layout_height="?attr/actionBarSize"
        android:background="@color/brand_blue"
        android:title="@string/signature_new"
        android:titleTextColor="@color/white" />

    <com.essa.scanpro.signature.SignatureCanvasView
        android:id="@+id/canvas"
        android:layout_width="match_parent"
        android:layout_height="0dp"
        android:layout_weight="1" />

    <LinearLayout
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:orientation="horizontal"
        android:padding="8dp">

        <Button
            android:id="@+id/btnClear"
            android:layout_width="0dp"
            android:layout_height="wrap_content"
            android:layout_weight="1"
            android:text="@string/signature_clear" />

        <Button
            android:id="@+id/btnSave"
            android:layout_width="0dp"
            android:layout_height="wrap_content"
            android:layout_weight="1"
            android:text="@string/save" />
    </LinearLayout>
</LinearLayout>
```

`SignatureActivity.kt`
```kotlin
package com.essa.scanpro.ui.signature

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.essa.scanpro.R
import com.essa.scanpro.ScanProApp
import com.essa.scanpro.databinding.ActivitySignatureBinding
import com.essa.scanpro.imaging.ImageOps
import java.util.UUID

class SignatureActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_SIGNATURE_FILE = "signature_file"
        fun newIntent(context: Context): Intent = Intent(context, SignatureActivity::class.java)
    }

    private lateinit var binding: ActivitySignatureBinding
    private val app by lazy { application as ScanProApp }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySignatureBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnClear.setOnClickListener { binding.canvas.clear() }
        binding.btnSave.setOnClickListener {
            val bitmap = binding.canvas.toBitmap()
            val name = "sig_${UUID.randomUUID()}.png"
            val target = app.paths.signatureFile(name)
            target.parentFile?.mkdirs()
            target.outputStream().use { stream ->
                bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, stream)
            }
            Toast.makeText(this, R.string.signature_saved, Toast.LENGTH_SHORT).show()
            setResult(RESULT_OK, Intent().putExtra(EXTRA_SIGNATURE_FILE, name))
            finish()
        }
    }
}
```

- [ ] **Step 5: Integrate overlay into `PageRenderer`**

Replace the final lines of `PageRenderer.render` with:
```kotlin
val filtered = Filters.apply(cropped, FilterType.valueOf(page.filter))
val overlay = PageCodecs.decodeSignature(page.signature) ?: return filtered
val signatureFile = java.io.File(java.io.File(context.filesDir, "signatures"), overlay.fileName)
val signature = android.graphics.BitmapFactory.decodeFile(signatureFile.absolutePath) ?: return filtered

val result = filtered.copy(Bitmap.Config.ARGB_8888, true)
val canvas = android.graphics.Canvas(result)
val placement = OverlayMath.placement(overlay, result.width, result.height, signature.width, signature.height)
canvas.save()
canvas.rotate(overlay.rotation, placement.centerX, placement.centerY)
val rect = android.graphics.RectF(
    placement.centerX - placement.width / 2f,
    placement.centerY - placement.height / 2f,
    placement.centerX + placement.width / 2f,
    placement.centerY + placement.height / 2f
)
canvas.drawBitmap(signature, null, rect, android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
canvas.restore()
return result
```
Add imports for `OverlayMath` and `SignatureOverlayData` as needed.

- [ ] **Step 6: Wire signature picker and placement controls**

Add `btnSignature` inside the `@+id/actionBar` row in `activity_review.xml` (append after `btnExport`):
```xml
<Button
    android:id="@+id/btnSignature"
    style="?attr/materialButtonOutlinedStyle"
    android:layout_width="wrap_content"
    android:layout_height="wrap_content"
    android:layout_marginEnd="4dp"
    android:text="@string/signature" />
```

Add a controls block between the pager and the action bar (initially gone). The four move buttons are weighted in one row, the remaining five in a second row:
```xml
<LinearLayout
    android:id="@+id/signActions"
    android:layout_width="match_parent"
    android:layout_height="wrap_content"
    android:orientation="vertical"
    android:visibility="gone">

    <LinearLayout
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:orientation="horizontal">

        <Button
            android:id="@+id/btnSignUp"
            style="?attr/materialButtonOutlinedStyle"
            android:layout_width="0dp"
            android:layout_height="wrap_content"
            android:layout_weight="1"
            android:text="↑" />

        <Button
            android:id="@+id/btnSignDown"
            style="?attr/materialButtonOutlinedStyle"
            android:layout_width="0dp"
            android:layout_height="wrap_content"
            android:layout_weight="1"
            android:text="↓" />

        <Button
            android:id="@+id/btnSignLeftMove"
            style="?attr/materialButtonOutlinedStyle"
            android:layout_width="0dp"
            android:layout_height="wrap_content"
            android:layout_weight="1"
            android:text="←" />

        <Button
            android:id="@+id/btnSignRightMove"
            style="?attr/materialButtonOutlinedStyle"
            android:layout_width="0dp"
            android:layout_height="wrap_content"
            android:layout_weight="1"
            android:text="→" />
    </LinearLayout>

    <LinearLayout
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:orientation="horizontal">

        <Button
            android:id="@+id/btnSignSmaller"
            style="?attr/materialButtonOutlinedStyle"
            android:layout_width="0dp"
            android:layout_height="wrap_content"
            android:layout_weight="1"
            android:text="−" />

        <Button
            android:id="@+id/btnSignBigger"
            style="?attr/materialButtonOutlinedStyle"
            android:layout_width="0dp"
            android:layout_height="wrap_content"
            android:layout_weight="1"
            android:text="+" />

        <Button
            android:id="@+id/btnSignRotateLeft"
            style="?attr/materialButtonOutlinedStyle"
            android:layout_width="0dp"
            android:layout_height="wrap_content"
            android:layout_weight="1"
            android:text="@string/sign_rotate_left" />

        <Button
            android:id="@+id/btnSignRotateRight"
            style="?attr/materialButtonOutlinedStyle"
            android:layout_width="0dp"
            android:layout_height="wrap_content"
            android:layout_weight="1"
            android:text="@string/sign_rotate_right" />

        <Button
            android:id="@+id/btnSignRemove"
            style="?attr/materialButtonOutlinedStyle"
            android:layout_width="0dp"
            android:layout_height="wrap_content"
            android:layout_weight="1"
            android:text="@string/signature_remove" />
    </LinearLayout>
</LinearLayout>
```

`item_page.xml` stays unchanged; `PageRenderer` already composites the signature into the preview.

Signature picker and placement logic in `ReviewActivity`:
```kotlin
private val signatureLauncher = registerForActivityResult(
    androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
) { result ->
    val name = result.data?.getStringExtra(com.essa.scanpro.ui.signature.SignatureActivity.EXTRA_SIGNATURE_FILE)
    if (result.resultCode == RESULT_OK && name != null) applySignature(name)
}

private fun showSignaturePicker() {
    val files = app.paths.signaturesDir.listFiles()?.sortedByDescending { it.lastModified() }.orEmpty()
    val labels = files.map { it.name }.toMutableList()
    labels.add(0, getString(R.string.signature_new))
    androidx.appcompat.app.AlertDialog.Builder(this)
        .setTitle(R.string.signature_choose)
        .setItems(labels.toTypedArray()) { _, which ->
            if (which == 0) {
                signatureLauncher.launch(com.essa.scanpro.ui.signature.SignatureActivity.newIntent(this))
            } else {
                applySignature(files[which - 1].name)
            }
        }
        .show()
}

private fun applySignature(fileName: String) {
    val page = currentPage() ?: return
    val overlay = com.essa.scanpro.data.SignatureOverlayData(0.5f, 0.6f, 0.4f, 0f, fileName)
    lifecycleScope.launch {
        app.repository.updatePage(page.copy(signature = com.essa.scanpro.data.PageCodecs.encodeSignature(overlay)))
        reloadPages()
    }
}

private fun updateSignature(
    transform: (com.essa.scanpro.data.SignatureOverlayData) -> com.essa.scanpro.data.SignatureOverlayData
) {
    val page = currentPage() ?: return
    val overlay = com.essa.scanpro.data.PageCodecs.decodeSignature(page.signature)
    if (overlay == null) {
        android.widget.Toast.makeText(this, R.string.signature_choose, android.widget.Toast.LENGTH_SHORT).show()
        return
    }
    val updated = transform(overlay)
    lifecycleScope.launch {
        app.repository.updatePage(page.copy(signature = com.essa.scanpro.data.PageCodecs.encodeSignature(updated)))
        reloadPages()
    }
}

private fun nudgeSignature(dx: Float, dy: Float) {
    updateSignature { current ->
        val (x, y) = com.essa.scanpro.signature.OverlayMath.clampFractions(
            current.xFrac + dx,
            current.yFrac + dy
        )
        current.copy(xFrac = x, yFrac = y)
    }
}

private fun scaleSignature(delta: Float) {
    updateSignature { current ->
        current.copy(widthFrac = (current.widthFrac + delta).coerceIn(0.1f, 0.9f))
    }
}

private fun rotateSignature(delta: Float) {
    updateSignature { current -> current.copy(rotation = current.rotation + delta) }
}
```

Wire buttons:
```kotlin
binding.btnSignature.setOnClickListener { showSignaturePicker() }
binding.btnSignUp.setOnClickListener { nudgeSignature(0f, -0.03f) }
binding.btnSignDown.setOnClickListener { nudgeSignature(0f, 0.03f) }
binding.btnSignLeftMove.setOnClickListener { nudgeSignature(-0.03f, 0f) }
binding.btnSignRightMove.setOnClickListener { nudgeSignature(0.03f, 0f) }
binding.btnSignSmaller.setOnClickListener { scaleSignature(-0.05f) }
binding.btnSignBigger.setOnClickListener { scaleSignature(0.05f) }
binding.btnSignRotateLeft.setOnClickListener { rotateSignature(-15f) }
binding.btnSignRotateRight.setOnClickListener { rotateSignature(15f) }
binding.btnSignRemove.setOnClickListener {
    val page = currentPage() ?: return@setOnClickListener
    lifecycleScope.launch {
        app.repository.updatePage(page.copy(signature = null))
        reloadPages()
    }
}
```

Add a helper and call it at the end of `reloadPagesNow()` (after `adapter.submit(pages)`) so controls follow the current page:
```kotlin
private fun updateSignatureControls() {
    binding.signActions.visibility =
        if (currentPage()?.signature != null) android.view.View.VISIBLE else android.view.View.GONE
}
```
`currentPage()` reads `adapter.itemAt(binding.pager.currentItem)`, so also register a page-change callback in `onCreate` (a second callback is allowed alongside the one from Task 4):
```kotlin
binding.pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
    override fun onPageSelected(position: Int) {
        updateSignatureControls()
    }
})
```
And in `onCreate`, after the existing button wiring, add `binding.btnSignature.setOnClickListener { showSignaturePicker() }` and the eight placement-button listeners listed below.

- [ ] **Step 7: Run tests, build, and verify signature**

```bash
./gradlew :app:testDebugUnitTest --tests "com.essa.scanpro.signature.OverlayMathTest"
./gradlew :app:assembleDebug
```
Manual: draw a signature, apply it, move/scale/rotate it with the arrow and size buttons, export PDF, verify it appears in the same position in the PDF.

- [ ] **Step 8: Commit**

```bash
git add app/src/main/java/com/essa/scanpro/signature app/src/main/java/com/essa/scanpro/ui/signature app/src/test/java/com/essa/scanpro/signature app/src/main/java/com/essa/scanpro/imaging/PageRenderer.kt app/src/main/java/com/essa/scanpro/ui/review app/src/main/res/layout app/src/main/AndroidManifest.xml
git commit -m "feat: signature drawing and page overlay"
```

---

### Task 10: Sharing

**Files:**
- Create: `app/src/main/java/com/essa/scanpro/util/ShareUtils.kt`
- Modify: `ReviewActivity`, `OcrResultActivity`, layouts (share buttons)

**Interfaces:**
- Produces:
  - `ShareUtils.shareFile(context, file, mimeType)`
  - `ShareUtils.shareText(context, text)`

- [ ] **Step 1: Implement share helper**

`ShareUtils.kt`
```kotlin
package com.essa.scanpro.util

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

object ShareUtils {

    fun shareFile(context: Context, file: File, mimeType: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, null))
    }

    fun shareText(context: Context, text: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(intent, null))
    }
}
```

- [ ] **Step 2: Add share buttons and wire them**

`activity_review.xml`: add a `btnShare` button (`@string/share`) inside the `@+id/actionBar` row (append after `btnSignature`), using `android:layout_width="wrap_content"`, `android:layout_height="wrap_content"`, and `style="?attr/materialButtonOutlinedStyle"`.

`ReviewActivity`:
```kotlin
binding.btnShare.setOnClickListener { shareCurrentDocument() }
```

```kotlin
private fun shareCurrentDocument() {
    val progress = android.app.ProgressDialog.show(this, "", getString(R.string.exporting), true, false)
    lifecycleScope.launch {
        try {
            val output = java.io.File(app.paths.exportsDir, "share_${System.currentTimeMillis()}.pdf")
            com.essa.scanpro.pdf.PdfExporter.export(
                this@ReviewActivity,
                app.repository.pages(documentId),
                output,
                a4 = true,
                quality = 85,
                password = null
            )
            progress.dismiss()
            com.essa.scanpro.util.ShareUtils.shareFile(this@ReviewActivity, output, "application/pdf")
        } catch (error: Exception) {
            progress.dismiss()
            Toast.makeText(this@ReviewActivity, R.string.export_failed, Toast.LENGTH_LONG).show()
        }
    }
}
```

`activity_ocr_result.xml`: add a third button `btnShareText` (`@string/share_text`).
`OcrResultActivity`:
```kotlin
binding.btnShareText.setOnClickListener {
    com.essa.scanpro.util.ShareUtils.shareText(this, text)
}
```

- [ ] **Step 3: Build and verify sharing**

```bash
./gradlew :app:assembleDebug
```
Manual: share to WhatsApp/email; confirm the PDF attaches and opens; share OCR text.

- [ ] **Step 4: Commit**

```bash
git add app/src/main/java/com/essa/scanpro/util app/src/main/java/com/essa/scanpro/ui app/src/main/res/layout
git commit -m "feat: share PDF and OCR text"
```

---

### Task 11: English localization, settings, default quality

**Files:**
- Create: `app/src/main/res/values-en/strings.xml`
- Create: `app/src/main/java/com/essa/scanpro/ui/settings/SettingsActivity.kt`
- Create: `app/src/main/res/layout/activity_settings.xml`
- Modify: `AndroidManifest.xml` (settings activity + AppCompat locale service), `menu_main.xml`, `MainActivity`, `ReviewActivity` (default quality)

**Interfaces:**
- Produces: in-app language switch (Arabic/English/system), persistent default PDF quality preference, complete English resources.

- [ ] **Step 1: Write English strings (same keys as Arabic)**

`values-en/strings.xml`
```xml
<?xml version="1.0" encoding="utf-8"?>
<resources>
    <string name="app_name">ScanPro</string>
    <string name="scan_new">New scan</string>
    <string name="import_images">Import images</string>
    <string name="library">Library</string>
    <string name="search_hint">Search documents</string>
    <string name="search_no_results">No results</string>
    <string name="empty_library">No documents yet</string>
    <string name="empty_library_hint">Tap “New scan” or “Import images” to start</string>
    <string name="rename">Rename</string>
    <string name="delete">Delete</string>
    <string name="cancel">Cancel</string>
    <string name="save">Save</string>
    <string name="ok">OK</string>
    <string name="capture">Capture</string>
    <string name="done">Done</string>
    <string name="close">Close</string>
    <string name="flash">Flash</string>
    <string name="pages_count">%1$d pages</string>
    <string name="page_of">%1$d / %2$d</string>
    <string name="document_title">Document title</string>
    <string name="untitled">Untitled document</string>
    <string name="delete_title">Delete document</string>
    <string name="delete_message">This document and all its pages will be deleted permanently. Are you sure?</string>
    <string name="rename_title">New name</string>
    <string name="crop">Crop</string>
    <string name="apply">Apply</string>
    <string name="reset">Reset</string>
    <string name="rotate">Rotate</string>
    <string name="delete_page">Delete page</string>
    <string name="delete_page_message">This page will be deleted permanently. Continue?</string>
    <string name="add_page">Add page</string>
    <string name="filter">Filter</string>
    <string name="filter_original">Original</string>
    <string name="filter_auto">Enhance</string>
    <string name="filter_bw">Black &amp; white</string>
    <string name="filter_gray">Grayscale</string>
    <string name="filter_lighten">Lighten</string>
    <string name="export_pdf">Export PDF</string>
    <string name="export_title">Export PDF</string>
    <string name="file_name">File name</string>
    <string name="quality">Quality</string>
    <string name="quality_low">Low</string>
    <string name="quality_medium">Medium</string>
    <string name="quality_high">High</string>
    <string name="page_size">Page size</string>
    <string name="size_a4">A4</string>
    <string name="size_auto">Auto</string>
    <string name="password_optional">Password (optional)</string>
    <string name="password_hint">Leave empty for no protection</string>
    <string name="exporting">Exporting…</string>
    <string name="export_done">File created</string>
    <string name="export_failed">Export failed</string>
    <string name="open_pdf">Open</string>
    <string name="ocr">OCR</string>
    <string name="ocr_running">Extracting text…</string>
    <string name="ocr_result">Extracted text</string>
    <string name="ocr_empty">No text found on this page</string>
    <string name="copy_text">Copy</string>
    <string name="copied">Copied</string>
    <string name="save_txt">Save TXT</string>
    <string name="txt_saved">Text file saved</string>
    <string name="signature">Signature</string>
    <string name="signature_new">Draw new signature</string>
    <string name="signature_choose">Choose a signature</string>
    <string name="signature_none">No saved signatures</string>
    <string name="signature_clear">Clear</string>
    <string name="signature_saved">Signature saved</string>
    <string name="signature_remove">Remove signature</string>
    <string name="sign_rotate_left">Rotate left</string>
    <string name="sign_rotate_right">Rotate right</string>
    <string name="share">Share</string>
    <string name="share_pdf">Share PDF</string>
    <string name="share_text">Share text</string>
    <string name="settings">Settings</string>
    <string name="language">Language</string>
    <string name="language_system">System language</string>
    <string name="arabic">العربية</string>
    <string name="english">English</string>
    <string name="default_quality">Default PDF quality</string>
    <string name="about">About</string>
    <string name="version">Version</string>
    <string name="camera_permission">Camera permission is required</string>
    <string name="camera_unavailable">Camera is not available on this device</string>
    <string name="error_generic">Something went wrong, try again</string>
    <string name="no_pages">No pages</string>
    <string name="import_failed">Could not import images</string>
    <string name="doc_created">Document created</string>
    <string name="duplicate_page_limit">Page limit of 100 reached</string>
    <string name="saving">Saving…</string>
</resources>
```

- [ ] **Step 2: Implement `SettingsActivity`**

`activity_settings.xml`
```xml
<?xml version="1.0" encoding="utf-8"?>
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:orientation="vertical"
    android:padding="16dp">

    <com.google.android.material.appbar.MaterialToolbar
        android:id="@+id/toolbar"
        android:layout_width="match_parent"
        android:layout_height="?attr/actionBarSize"
        android:background="@color/brand_blue"
        android:title="@string/settings"
        android:titleTextColor="@color/white" />

    <TextView
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:layout_marginTop="16dp"
        android:text="@string/language"
        android:textSize="16sp"
        android:textStyle="bold" />

    <RadioGroup
        android:id="@+id/radioLanguage"
        android:layout_width="match_parent"
        android:layout_height="wrap_content">

        <RadioButton
            android:id="@+id/radioSystem"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:text="@string/language_system" />

        <RadioButton
            android:id="@+id/radioArabic"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:text="@string/arabic" />

        <RadioButton
            android:id="@+id/radioEnglish"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:text="@string/english" />
    </RadioGroup>

    <TextView
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:layout_marginTop="16dp"
        android:text="@string/default_quality"
        android:textSize="16sp"
        android:textStyle="bold" />

    <RadioGroup
        android:id="@+id/radioQuality"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:orientation="horizontal">

        <RadioButton
            android:id="@+id/radioLow"
            android:layout_width="wrap_content"
            android:layout_height="wrap_content"
            android:text="@string/quality_low" />

        <RadioButton
            android:id="@+id/radioMedium"
            android:layout_width="wrap_content"
            android:layout_height="wrap_content"
            android:text="@string/quality_medium" />

        <RadioButton
            android:id="@+id/radioHigh"
            android:layout_width="wrap_content"
            android:layout_height="wrap_content"
            android:text="@string/quality_high" />
    </RadioGroup>

    <TextView
        android:id="@+id/txtVersion"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:layout_marginTop="24dp" />
</LinearLayout>
```

`SettingsActivity.kt`
```kotlin
package com.essa.scanpro.ui.settings

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.essa.scanpro.R
import com.essa.scanpro.databinding.ActivitySettingsBinding

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val prefs = getSharedPreferences("settings", MODE_PRIVATE)

        when (prefs.getString("language", "ar")) {
            "en" -> binding.radioEnglish.isChecked = true
            "system" -> binding.radioSystem.isChecked = true
            else -> binding.radioArabic.isChecked = true
        }
        when (prefs.getInt("quality", 85)) {
            70 -> binding.radioLow.isChecked = true
            95 -> binding.radioHigh.isChecked = true
            else -> binding.radioMedium.isChecked = true
        }

        binding.radioLanguage.setOnCheckedChangeListener { _, checkedId ->
            when (checkedId) {
                R.id.radioEnglish -> {
                    prefs.edit().putString("language", "en").apply()
                    AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags("en"))
                }
                R.id.radioSystem -> {
                    prefs.edit().putString("language", "system").apply()
                    AppCompatDelegate.setApplicationLocales(LocaleListCompat.getEmptyLocaleList())
                }
                R.id.radioArabic -> {
                    prefs.edit().putString("language", "ar").apply()
                    AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags("ar"))
                }
            }
        }

        binding.radioQuality.setOnCheckedChangeListener { _, checkedId ->
            val quality = when (checkedId) {
                R.id.radioLow -> 70
                R.id.radioHigh -> 95
                else -> 85
            }
            prefs.edit().putInt("quality", quality).apply()
        }

        binding.txtVersion.text = "${getString(R.string.version)} ${BuildConfig.VERSION_NAME}"
    }
}
```
Ensure `BuildConfig` import: `com.essa.scanpro.BuildConfig`.

- [ ] **Step 3: Register settings, add menu entry, apply default quality**

Manifest (inside `<application>`):
```xml
<activity
    android:name=".ui.settings.SettingsActivity"
    android:exported="false" />

<service
    android:name="androidx.appcompat.app.AppLocalesMetadataHolderService"
    android:enabled="false"
    android:exported="false">
    <meta-data
        android:name="autoStoreLocales"
        android:value="true" />
</service>
```

`menu_main.xml`: add
```xml
<item
    android:id="@+id/action_settings"
    android:title="@string/settings"
    android:showAsAction="never" />
```

`MainActivity.toolbar` handler: add
```kotlin
R.id.action_settings -> {
    startActivity(Intent(this, com.essa.scanpro.ui.settings.SettingsActivity::class.java))
    true
}
```

`ReviewActivity.showExportDialog`: preselect quality from prefs:
```kotlin
val defaultQuality = getSharedPreferences("settings", MODE_PRIVATE).getInt("quality", 85)
when (defaultQuality) {
    70 -> dialogBinding.radioLow.isChecked = true
    95 -> dialogBinding.radioHigh.isChecked = true
    else -> dialogBinding.radioMedium.isChecked = true
}
```
`shareCurrentDocument` uses the same pref instead of hardcoded 85:
```kotlin
quality = getSharedPreferences("settings", MODE_PRIVATE).getInt("quality", 85)
```

- [ ] **Step 4: Build and verify localization**

```bash
./gradlew :app:assembleDebug
```
Manual: switch to English and back; confirm RTL layout in Arabic and LTR in English; restart app and confirm the language persisted; export honors default quality.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/res/values-en app/src/main/java/com/essa/scanpro/ui/settings app/src/main/res/layout app/src/main/res/menu app/src/main/java/com/essa/scanpro/ui/main/MainActivity.kt app/src/main/java/com/essa/scanpro/ui/review app/src/main/AndroidManifest.xml
git commit -m "feat: English localization and settings"
```

---

### Task 12: Release signing, device test, and delivery

**Files:**
- Create: `keystore/scanpro.jks` (generated), `keystore.properties`
- Modify: `app/build.gradle.kts` (signing config)
- Create: `docs/signing-sha1.txt`, `README.md`
- Output: Desktop `ScanPro-YYYY-MM-DD.apk`

**Interfaces:**
- Produces: signed release APK; recorded SHA-1 for the future Google Drive OAuth client.

- [ ] **Step 1: Generate signing key and properties**

```bash
mkdir -p keystore
"$JAVA_HOME/bin/keytool" -genkeypair -v \
  -keystore keystore/scanpro.jks \
  -alias scanpro \
  -keyalg RSA -keysize 2048 -validity 9125 \
  -storepass 'ScanPro2026!Key' -keypass 'ScanPro2026!Key' \
  -dname "CN=ScanPro, OU=Mobile, O=Essa, L=Bahrain, C=BH"
```

`keystore.properties`
```properties
storeFile=keystore/scanpro.jks
storePassword=ScanPro2026!Key
keyAlias=scanpro
keyPassword=ScanPro2026!Key
```

- [ ] **Step 2: Configure release signing**

Add before `android { }` in `app/build.gradle.kts`:
```kotlin
val keystoreProperties = java.util.Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}
```
Inside `android { }`:
```kotlin
signingConfigs {
    create("release") {
        if (keystoreProperties.isNotEmpty()) {
            storeFile = rootProject.file(keystoreProperties["storeFile"] as String)
            storePassword = keystoreProperties["storePassword"] as String
            keyAlias = keystoreProperties["keyAlias"] as String
            keyPassword = keystoreProperties["keyPassword"] as String
        }
    }
}
```
Update `buildTypes.release`:
```kotlin
release {
    isMinifyEnabled = false
    signingConfig = signingConfigs.getByName("release")
    proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
}
```

- [ ] **Step 3: Build and verify the release APK**

```bash
./gradlew :app:assembleRelease
"$ANDROID_HOME/build-tools/35.0.0/apksigner.bat" verify --print-certs app/build/outputs/apk/release/app-release.apk
```
Expected: `BUILD SUCCESSFUL` and `Verified using v1 scheme ... v2 scheme ...` with the ScanPro certificate.

- [ ] **Step 4: Record SHA-1 and copy the dated APK to Desktop**

```bash
"$JAVA_HOME/bin/keytool" -list -v -keystore keystore/scanpro.jks -alias scanpro -storepass 'ScanPro2026!Key' | grep -E "SHA1|SHA-1" > docs/signing-sha1.txt
cp app/build/outputs/apk/release/app-release.apk "$HOME/Desktop/ScanPro-$(date +%F).apk"
ls -l "$HOME/Desktop"/ScanPro-*.apk
```
Expected: one APK on the Desktop named `ScanPro-2026-12-13.apk` (or the current date), size under 60 MB.

- [ ] **Step 5: Install and run the acceptance checklist on the S119 tablet**

```bash
adb devices
adb install -r "$HOME/Desktop/ScanPro-$(date +%F).apk"
```
If a device is not connected, report that device verification is pending and give the user the APK path.

On the device verify:
1. Scan 3 pages → crop → filter → export PDF that opens in an external reader.
2. OCR on a clear Arabic printed page returns readable text.
3. Signature appears in the exported PDF at the placed position.
4. Share PDF to WhatsApp/email works.
5. Delete a document asks for confirmation and removes it from the library.
6. Language switch keeps the layout intact (Arabic RTL, English LTR).

- [ ] **Step 6: Write README**

`README.md`
```markdown
# ScanPro

ماسح مستندات مجاني لأندرويد — مسح، قص، فلاتر، PDF، OCR عربي/إنجليزي أوفلاين، توقيع، مشاركة.

## البناء
- JDK 17 و Android SDK 36.
- `./gradlew :app:assembleRelease`

## التثبيت
- ثبّت `ScanPro-<date>.apk` على أندرويد 7 أو أحدث.

## ملاحظات
- لا يحتوي التطبيق على إذن إنترنت ولا يجمع أي بيانات.
- Google Drive قادم في الإصدار 1.1 عبر تسجيل الدخول الرسمي (بدون كلمات مرور)، ويحتاج OAuth Client من Google Cloud (انظر `docs/signing-sha1.txt`).
```

- [ ] **Step 7: Commit final state**

```bash
git add app/build.gradle.kts docs/signing-sha1.txt README.md
git commit -m "chore: release signing and delivery notes"
```

---

## Plan Self-Review

- **Spec coverage:** library (Task 5), capture/import (Tasks 3, 5), crop/rotate (Task 4), filters (Task 6), PDF with password (Task 7), OCR (Task 8), signature (Task 9), share (Task 10), settings/localization (Task 11), privacy/no internet (Task 0), delivery/device test (Task 12), data model + limits (Task 2), Drive and conversions explicitly deferred to v1.1/v1.2 per the approved spec.
- **Placeholder scan:** all steps contain concrete code or commands; no TBD/TODO.
- **Type consistency:** `PageCodecs` fractions API used by `PageRenderer`/`CropView`; `OverlayMath` uses `SignatureOverlayData` defined in Task 2; `PageRenderer.render(context, page, maxDim)` signature is stable across Tasks 4/7/8/9; `DocumentRepository` method names match all call sites.
