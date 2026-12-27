<p align="center">
  <img src="docs/store/icon-512.png" alt="Sallah App Icon" width="120" />
</p>

# Sallah (سلة)

**Share-menu image copy & private on-device image clipboard manager for Android.**

Built for Android devices (including foldables like the **Moto Razr 2026 Fold**) that lack a built-in **"Copy image"** action in the system Share Sheet. Share any photo from any app → tap **Copy Image** → paste anywhere (WhatsApp, Discord, Google Messages, Telegram, Instagram, Gmail, Gboard, Samsung Keyboard, etc.).

## Features
- **Instant Share-Sheet Copy:** Appears as **Copy Image** in Android's Share Menu (`ACTION_SEND` & `ACTION_SEND_MULTIPLE` for `image/*`) with a zero-flicker, foldable-safe translucent handler.
- **Universal Format Normalization:** Automatically sniffs magic bytes and JPEG EXIF orientation — keeps upright PNG/JPEG and animated GIFs intact while transcoding HEIC, HEIF, AVIF, WebP, BMP, EXIF-rotated camera photos, and oversized shots into universally pasteable PNG or upright JPEG.
- **Image Clipboard Manager UI (Jetpack Compose Material 3):**
  - Adaptive clipboard history grid (cover screen, unfolded phone, and tablet layouts with `NavigationBar` / `NavigationRail`).
  - 1-tap **Re-Copy**, **Pin / Unpin** (pinned items are never auto-pruned), and **Pick Photo** via Android's system Photo Picker (zero storage permissions).
  - Built-in **Paste Test** screen (`OnReceiveContentListener` + pre-API-31 `InputConnectionCompat`) to verify keyboard and clipboard image pasting on the spot.
  - **Privacy & Compatibility Controls:** Smart vs. Always PNG, Strip EXIF/GPS metadata (on by default), max resolution cap, and history retention controls.
- **100% Offline & Zero Permissions:** No `INTERNET` permission, no storage permissions, no Accessibility Service, no ads, no analytics.

## Tech Stack & Play Store Compliance
- **Package ID:** `com.hamzalabs.sallah`
- **SDK:** `compileSdk 36` / `targetSdk 36` / `minSdk 26` (Android 8.0–16+)
- **UI:** Jetpack Compose Material 3, mandatory Edge-to-Edge (`enableEdgeToEdge()`), adaptive foldable layout
- **Architecture:** Kotlin, Coroutines, strict read-only `ContentProvider` (`ImageClipboardFileProvider`) with deterministic image MIME types, rotating file-backed tracing (`FileTraceLogger`)

## Building & Testing
Requires **JDK 17** and Android SDK Platform 36.

```powershell
# Run all unit & Robolectric integration tests
.\gradlew.bat testDebugUnitTest

# Build release APK & Play Store AAB
.\gradlew.bat assembleRelease bundleRelease
```

See [docs/GOOGLE_PLAY_RELEASE.md](docs/GOOGLE_PLAY_RELEASE.md) for Play Console upload keystore signing and Data Safety details, and [docs/privacy-policy.html](docs/privacy-policy.html) for the standalone privacy policy page.
