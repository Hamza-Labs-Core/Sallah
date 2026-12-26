# Google Play Release Checklist — Khaznah (`com.hamzalabs.khaznah`)

## 1. Play Store 2026 Technical Compliance
- **Target API:** `targetSdk = 36` (`compileSdk = 36`, `minSdk = 26`)
- **Format:** Signed Android App Bundle (`app-release.aab`) via `.\gradlew.bat bundleRelease`
- **Edge-to-Edge:** Enabled via `enableEdgeToEdge()` with full `WindowInsets` handling
- **Foldables / Large Screens:** Adaptive layout & `configChanges` support for Moto Razr 2026 Fold cover + inner screens and tablets
- **16 KB Page Size / 64-bit:** Pure Kotlin/Java (zero native `.so` libraries) — automatically compliant
- **Permissions:** Zero dangerous permissions, zero `INTERNET` permission, zero Accessibility Service

## 2. Generate Your Play Upload Keystore (One-Time)
```powershell
keytool -genkeypair -v `
  -keystore upload-keystore.jks `
  -keyalg RSA -keysize 2048 -validity 10000 `
  -alias upload
```
Keep `upload-keystore.jks` safe and backed up (never commit it to git). Configure signing in `app/build.gradle.kts` via environment variables or `keystore.properties`, then run:
```powershell
.\gradlew.bat bundleRelease
```
Upload `app\build\outputs\bundle\release\app-release.aab` in Google Play Console (Play App Signing enabled).

## 3. Google Play Data Safety Form Answers
- **Does your app collect or share any of the required user data types?** -> **No**
- **Privacy Policy URL:** Host `docs/privacy-policy.html` (e.g., GitHub Pages) and paste the HTTPS URL into **App content -> Privacy policy**.

## 4. Reviewer Notes (App Access / Store Listing Tip)
In Play Console **App Content -> App Access** (or release notes), you can note:
> "To test Share Menu copying: open Photos/Gallery -> tap Share -> choose Copy Image. You can also test directly inside the app via Pick Photo and the built-in Paste Test tab."
