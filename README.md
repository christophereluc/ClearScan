# ClearScan

A 100% on-device, watermark-free, zero-subscription Android document scanner built with Kotlin and Jetpack Compose.

ClearScan recreates the core workflow of document scanning apps like CamScanner while eliminating watermarks, recurring subscriptions, ads, cloud lock-in, and bloated third-party SDKs.

## Privacy-First Guarantees

- **Zero watermarks** on exported PDFs or JPEG images.
- **Zero ads, paywalls, subscriptions, or analytics SDKs.**
- **Zero network permissions** — `android.permission.INTERNET` and `android.permission.ACCESS_NETWORK_STATE` are explicitly stripped via `tools:node="remove"` in `app/src/main/AndroidManifest.xml`.
- **Local-only storage** — all scans, folders, and OCR text stay on your device.
- **Optional biometric lock** — protect saved documents with fingerprint, face, or device PIN via `BiometricPrompt`.

## Features

- **CameraX Capture & Photo Picker Import**
  - Single-page and batch multi-page capture modes.
  - Flash toggle (`Auto`, `On`, `Off`) and 3×3 alignment grid overlay with framing brackets.
  - Multi-image import via the scoped Android Photo Picker (no broad storage permissions required).
- **Auto Edge Detection & Perspective Cropper**
  - Automatic 4-corner document edge detection on capture or import.
  - Interactive draggable corner handles and edge midpoints with a live magnifying loupe.
  - Convex-quad validation and 90° clockwise / counter-clockwise rotation.
- **On-Device Enhancement Studio**
  - Native perspective deskew using `Matrix.setPolyToPoly`.
  - Five on-device filters: **Magic Color**, adaptive shadow-removing **Doc B&W**, **Grayscale**, **Lighten**, and **Original**.
  - Fine-tune Brightness and Contrast sliders.
  - **Non-destructive editing:** untouched raw images are preserved so any saved page can be re-cropped, rotated, or re-filtered at any time.
- **Offline OCR & Full-Text Search**
  - Bundled on-device ML Kit Latin text recognition (`com.google.mlkit:text-recognition`) — works completely offline.
  - Edit, copy, share, or re-run extracted text per page.
  - Instant library search across document titles, folder names, and indexed OCR text.
- **Multi-Page Documents & Folders**
  - Pinch-to-zoom and double-tap zoom multi-page viewer.
  - Thumbnail filmstrip with page reordering and add-page actions (camera or photo import).
  - Color-coded folders, grid/list layout toggle, and sorting (`Newest first`, `Oldest first`, `Name (A–Z)`, `Most pages`).
- **Watermark-Free PDF & JPEG Export**
  - Native Android `PdfDocument` generator with page size options (`Auto Fit`, `A4`, `US Letter` — auto-oriented for landscape scans).
  - Quality & file size presets (`Original`, `Balanced`, `Compact`).
  - Save directly to device via the Storage Access Framework (SAF) or share via `FileProvider` (PDF or current page as JPEG).

## Tech Stack

| Layer | Technology |
| :--- | :--- |
| Language & UI | Kotlin 2.3, Jetpack Compose, Material 3 |
| Navigation | AndroidX Navigation 3 |
| Camera | CameraX (`camera-core`, `camera-camera2`, `camera-lifecycle`, `camera-view`) |
| Image Processing | Native Android `Matrix`, `Canvas`, `ColorMatrix`, integral-image adaptive thresholding, `ExifInterface` |
| OCR | Bundled ML Kit Text Recognition (`com.google.mlkit:text-recognition`) |
| PDF Export | Android `PdfDocument` |
| Persistence & Cache | SQLite (`ClearScanDatabase`), `SharedPreferences`, version-keyed `LruCache` (`PageBitmapCache`) |
| Security | AndroidX `BiometricPrompt` + `FileProvider` |

## Project Structure

```text
app/src/
├── main/kotlin/com/clearscan/app/
│   ├── ClearScanApp.kt              # Application wiring
│   ├── MainActivity.kt              # Edge-to-edge host + optional biometric lock
│   ├── Navigation.kt / NavigationKeys.kt
│   ├── data/
│   │   ├── ClearScanDatabase.kt     # Local SQLite schema (folders, documents, pages)
│   │   ├── DocumentRepository.kt    # Capture staging, CRUD, reordering, OCR & export orchestration
│   │   ├── PageBitmapCache.kt       # Memory-safe, version-keyed LRU bitmap cache
│   │   ├── PreferencesManager.kt    # Default filter, PDF size/quality, view & lock settings
│   │   ├── ScanModels.kt            # Models & enums
│   │   └── StorageManager.kt        # App-private file & export cache management
│   ├── engine/
│   │   ├── ImageProcessor.kt        # Edge detection, perspective warp, rotation & filters
│   │   ├── OcrEngine.kt             # Offline bundled ML Kit text extraction
│   │   └── PdfExporter.kt           # Watermark-free multi-page PDF generator
│   └── ui/
│       ├── components/              # Shared composables (LocalScanImage)
│       ├── library/                 # Document grid/list, search, sort & folder management
│       ├── scanner/                 # CameraX viewfinder & batch capture flow
│       ├── editor/                  # Perspective cropper (with loupe) & filter studio
│       ├── detail/                  # Multi-page viewer, OCR sheet & PDF export sheet
│       ├── settings/                # Privacy guarantee, lock, defaults & storage readout
│       └── theme/                   # Material 3 light & dark color schemes
└── test/kotlin/com/clearscan/app/
    └── engine/ScanEngineUnitTest.kt # Quad math, rotation, convexity & PDF sizing tests
```

## Requirements & Building

- **Android Studio** (JDK 17+)
- **Android SDK 37** (`minSdk = 26` / Android 8.0+)

Open the repository directly in Android Studio, or build and test from the command line:

```bash
# Build the debug APK
./gradlew assembleDebug

# Run local unit tests
./gradlew testDebugUnitTest
```

---

*Created using Gemini*
