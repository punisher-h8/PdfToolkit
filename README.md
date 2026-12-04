# PDF Toolkit — أدوات PDF (v2.0.0)

Offline Android app for editing, converting and protecting PDF files. Arabic and English (RTL), 8 colour themes, light/dark/AMOLED.
Developer: **Wisam Al-Kinany / وسام الكناني**

> **Status:** the source has been written and checked for syntax, but it has **never been compiled or run on a device**
> (no Android SDK was available where it was written). Expect to fix a few compile errors on the first build, and test every tool.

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
4. Release builds are signed with the debug key unless you set `KEYSTORE_FILE`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.
5. APK size is about 30–40 MB because it bundles OCR models (~5.5 MB) and native OCR libraries for arm64-v8a and armeabi-v7a.

## Project notes
- Strings live in one table: `tools/gen_strings.py` generates `values/strings.xml` and `values-ar/strings.xml` and cross-checks the keys used in code. Run it after editing the table.
- Libraries: PdfBox-Android (Apache 2.0), Tesseract4Android + Tesseract (Apache 2.0), tessdata (Apache 2.0), Amiri font (SIL OFL), AndroidX / Compose.
