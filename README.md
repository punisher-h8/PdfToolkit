# PDF Toolkit — أدوات PDF (v2.0.0)

Offline Android app for editing, converting and protecting PDF files. Arabic and English (RTL), 8 colour themes, light/dark/AMOLED.
Developer: **Wisam Al-Kinany / وسام الكناني**

> **Status:** the project compiles (debug + minified release, lint clean). It has **not yet been tested on a device**: test every tool, especially in the release build (R8 is on).

## Tools
- **Organize**: drag-to-reorder page grid (rotate / duplicate / delete / blank page / insert another PDF / reverse), merge, split, extract, delete, rotate, crop.
- **Convert and scan**: camera/gallery scanner (manual 4-corner crop, colour/gray/B&W), images ⇄ PDF, extract text, **OCR** (Arabic + English, searchable PDF or .txt), **PDF → Word (.docx)**, **PDF → Excel (.xlsx)**.
- **Edit and sign**: signature (draw + place), annotate (pen, highlighter, free text), fill forms, **redaction** (page is flattened to an image, so hidden content is really removed), watermark, page numbers, header/footer.
- **New**: 2/4 pages per sheet, resize to A4, remove blank pages, extract images, text to PDF. Home screen with search, category filter and favorites.
- **Optimize and secure**: compress (light / strong), grayscale / black-and-white, password protect / unlock, document info, clean metadata.
- **More**: compare two PDFs (text + visual, PDF report), batch processing, recent files, biometric / screen-lock app lock (with screenshots blocked).

## Honest limitations
- OCR accuracy depends on the scan; handwriting is not recognized. It is slow on big files.
- Word/Excel export converts **text only** (no layout, images or fonts). Complex tables need manual fixing.
- Strong compression, grayscale and redaction turn pages into images (text is no longer selectable).
- The scanner detects page edges automatically; busy backgrounds or hidden corners may need manual correction.
- Form flattening is refused when an answer cannot be drawn by the form font (e.g. Arabic); fill without flattening instead.

## Build
1. Open the folder in Android Studio (Koala or newer, JDK 17), let Gradle sync, press Run. Or `./gradlew assembleRelease`.
2. Or push to GitHub: `.github/workflows/build-apk.yml` builds the APK and uploads it as an artifact.
3. The app needs the JitPack repository (already in `settings.gradle.kts`) for Tesseract4Android.
4. Release signing: put `storeFile`, `storePassword`, `keyAlias`, `keyPassword` in a git-ignored `keystore.properties` at the project root, or set `KEYSTORE_FILE`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`. In GitHub add the secrets `KEYSTORE_BASE64` (base64 of the .jks), `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`. Without them the build is signed with the debug key (Google Play rejects it).
5. The release APK is about 27 MB (the AAB is 20 MB; Play delivers only the ABI each phone needs) because it bundles OCR models (~5.5 MB) and native OCR libraries for arm64-v8a and armeabi-v7a.
6. CI runs lint and unit tests, builds the APK and the AAB (for Google Play), and keeps `mapping.txt` (needed to read crash stack traces from the minified build). Pushing a tag like `v2.1.0` publishes a GitHub Release.

## Project notes
- Strings live in one table: `tools/gen_strings.py` generates `values/strings.xml` and `values-ar/strings.xml` and cross-checks the keys used in code. Run it after editing the table.
- Libraries: PdfBox-Android (Apache 2.0), Tesseract4Android + Tesseract (Apache 2.0), tessdata (Apache 2.0), Amiri font (SIL OFL), AndroidX / Compose.
