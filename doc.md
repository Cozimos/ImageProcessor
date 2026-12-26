# Image Processor 32-bit (Android 8+)

A small native Kotlin image utility for Android 8.0/API 26 and 32-bit ARM (`armeabi-v7a`). No image-processing library is used; it relies on Android `BitmapFactory` and `Bitmap`.

## Features
- Pick an image through Android's Storage Access Framework (no broad storage permission).
- Optional crop rectangle (X, Y, width, height).
- Aspect-ratio-preserving resize with maximum width and height.
- JPEG, WEBP, or PNG output.
- Quality setting for JPEG/WEBP (PNG is lossless; Android ignores quality for PNG).
- Decode sampling and RGB_565 to reduce working memory.
- Save through the system file picker.

## Build with GitHub Actions
1. Create a GitHub repository and upload the contents of this ZIP to its root.
2. Push to `main` (or `master`) or open **Actions → Android 32-bit APK → Run workflow**.
3. Download the `image-processor-android8-armv7` artifact from the completed workflow run.
4. Install the `app-release.apk` on Android 8+ 32-bit ARM.

The workflow builds both debug and release. Release has R8 minification and resource shrinking enabled. `abiFilters` intentionally includes only `armeabi-v7a`.

## Crop coordinate note
The crop fields are source-image pixel coordinates. To keep memory use low, large images are decoded with `inSampleSize`; crop coordinates are divided by that sample factor before cropping. This is suitable for practical crops but can be approximate for large sampled images. For exact pixel coordinates, increase the decode target / lower the image dimensions before cropping.

## Memory / format notes
- The input stream is read into a byte array before decoding. This keeps the implementation simple but means very large compressed source files also consume memory. For very large files, replace this with a seekable file descriptor or a two-pass URI decode.
- `RGB_565` halves bitmap pixel memory compared with ARGB_8888, but may reduce color precision. It is appropriate for photo-oriented output; PNG transparency is not preserved by this configuration.
- JPEG does not preserve transparency. Choose PNG if transparency matters. WEBP support is built into Android 8.
- Quality applies to JPEG and WEBP; PNG is lossless.
- The app requests no legacy external-storage permission; Android's document picker grants access to the selected source and destination.

## Project settings
- minSdk 26 (Android 8.0)
- targetSdk 28
- compileSdk 35
- Java 17 / Kotlin 2.0.21 / AGP 8.7.3
- ABI: `armeabi-v7a` only
