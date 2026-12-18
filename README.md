# RotexDroid

**Roblox asset customization for Android.** RotexDroid inspects locally selected Roblox APK files, browses assets under `assets/content/`, previews supported images, fonts and text/config assets, stages replacements, exports `.rotexpack` files, and builds asset-patched APK output.

> **Current status: MVP 0.3.1.** The APK Patch Builder rewrites only staged files under `assets/content/`, preserves other ZIP entries, validates the selected Roblox package/version set by parsing each APK binary manifest directly (including configuration splits), and signs rebuilt APKs with APK Signature Scheme v2 using a device-local Android Keystore key. It does not change DEX/code, manifests, or integrity checks.

## What works in this MVP

- Detects the installed Roblox package (`com.roblox.client`) through Android `PackageManager` and attempts to copy the base APK and installed split APKs into RotexDroid's private workspace.
- Provides a file-picker fallback for importing `base.apk` and split APK files.
- Lists the top-level folders and files inside `assets/content/` in the base APK.
- Navigates folders and previews common image formats (PNG, JPEG, WebP, BMP, GIF) when Android can decode them.
- Previews `.ttf`, `.otf`, and `.ttc` fonts using a live specimen rendered with the selected font.
- Shows readable text for common asset/config formats such as `.txt`, `.json`, `.xml`, `.lua`, `.cfg`, `.ini`, `.fnt`, `.svg`, `.obj`, and `.mtl`.
- Stages an individual image or font replacement.
- Provides **Replace all fonts**, which finds `.ttf`, `.otf`, and `.ttc` assets recursively under `assets/content/` in the base APK and stages one chosen font for every match.
- Exports staged replacements into a `.rotexpack` ZIP with a manifest. The pack can contain mixed asset types, not only textures.
- **APK Patch Builder:** applies staged asset bytes to their exact original `assets/content/` entry paths, removes obsolete APK signature metadata, preserves untouched entries, aligns stored native libraries, and writes a v2-signed output APK.
- For split installs, rebuilds every imported APK split with the same device-local signing identity and packages the set in a ZIP with installation notes. Split metadata is read from each binary `AndroidManifest.xml`; RotexDroid does not rely on `PackageManager.getPackageArchiveInfo()` for split APKs, since that archive API can return null for configuration splits.
- Validates that selected inputs are Roblox APKs from the same package version and that exactly one base APK is selected.
- Includes GitHub Actions workflows for building a signed RotexDroid release and generating a signing identity.

## Not in this MVP

- Installing the built APK from inside RotexDroid. The app exports the patched APK or split set for the user to install separately.
- Rewriting executable code, app manifests, DEX files, or bypassing Roblox client integrity checks.
- Installing modified Roblox packages.
- Decoding proprietary Roblox texture formats that Android's image decoder cannot read.
- Guaranteeing that custom assets will be accepted or used by Roblox.
- Bypassing Roblox integrity checks, anti-cheat, or other client protections.

## Open in Android Studio

1. Extract this repository.
2. Open the `RotexDroid` folder in Android Studio.
3. Configure Gradle 8.10.2 in Android Studio if it asks for a local Gradle distribution, and install Android SDK Platform 35.
4. Run the `app` configuration on an Android device or emulator running Android 8.0 (API 26) or newer.

The project uses JDK 17, Android Gradle Plugin 8.8.2, Kotlin 2.0.21, and Gradle 8.10.2. This source bundle does not include the Gradle Wrapper JAR; use Android Studio's configured Gradle distribution or install Gradle 8.10.2 and run `gradle :app:assembleDebug` from the project root. The APK rewrite/signature core was smoke-tested against synthetic single-APK and split-APK fixtures, including v2 digest/signature verification and stored-entry alignment. This environment did not have the Android SDK or Gradle installed, so the full Android app build and on-device installation still need to be verified through Android Studio or GitHub Actions.

## Using RotexDroid

1. Open the app.
2. Tap **Detect installed Roblox**. The app uses `PackageManager` to read `ApplicationInfo.sourceDir` and `splitSourceDirs`, then attempts to copy those APK files to its private workspace.
3. If Android blocks direct reading, tap **Import APK / split APK files** and select `base.apk` plus any split APKs you have access to.
4. Tap **Browse base APK assets**.
5. Navigate through `assets/content/`. Open an image to preview it, open a `.ttf`/`.otf`/`.ttc` to see a font specimen, or open a supported text/config file to inspect its contents.
6. Use **Choose replacement image** or **Choose replacement font** for individual assets. Use **Replace all fonts** at the top of the browser to apply one selected font file to every font found in the base APK content folder.
7. Return to the home screen. Use **Export .rotexpack** to save a portable patch, or use **Build patched APK** to create an installable output.
8. For one APK, RotexDroid saves a signed `.apk`. For a split package, it saves a ZIP containing all rebuilt APK splits and `INSTALL.txt`. Extract the ZIP and install all APKs together (for example, with Android platform-tools: `adb install-multiple *.apk`). Do not install only `base.apk` when the package uses splits.
9. The output is signed with a new RotexDroid key. Uninstall the official Roblox app before installing the patched build. Roblox services may still reject a modified client; RotexDroid does not bypass those checks.

### APK patching and signing notes

- Only entries whose paths start with `assets/content/` can be changed. Executable code and Android manifests are not modified.
- Android Keystore creates and retains a non-exportable RSA signing key on the device. Do not uninstall RotexDroid or clear its app data if you need to keep using the same signing identity. Losing the key means future patched builds cannot update an already installed build signed with that key.
- Split APK inputs must all belong to `com.roblox.client`, have matching version codes, and include exactly one base APK.
- The builder writes APK Signature Scheme v2 signatures. APK v2 signatures are supported from Android 7.0 onward; the Android package manager still validates package signatures during installation. See the [Android APK signing documentation](https://source.android.com/docs/security/features/apksigning) and [v2 scheme format](https://source.android.com/docs/security/features/apksigning/v2).
- Roblox may reject modified clients even when Android accepts the APK signature. No client integrity or anti-cheat checks are bypassed.

The app does not request broad storage access or root. Installed-APK path discovery and file readability are separate: `PackageManager` can report paths, while filesystem permissions still decide whether RotexDroid can read them. The file-picker fallback is expected and intentional.

## GitHub Actions signing setup

The build workflow is `.github/workflows/build.yml`.

- Pull requests build a **debug** APK without access to signing secrets.
- Pushes to `main`, version tags, and manual runs build a **signed release** APK.
- The release workflow requires exactly two GitHub repository secrets:
  - `ANDROID_KEYSTORE_BASE64`: Base64-encoded PKCS12 keystore.
  - `ANDROID_KEYSTORE_PASSWORD`: keystore password.
- The signing alias is fixed to `rotexdroid`, and the key password is the same as the keystore password.

### Generate the signing identity

Preferred: generate it locally using `scripts/generate-signing-key-local.sh` on a machine with OpenSSL and JDK `keytool` installed. The script writes the Base64 keystore and password into a local `signing-setup/` folder, which is ignored by Git.

Alternatively, run **Actions → Generate RotexDroid signing identity → Run workflow**. It creates a one-day private Actions artifact containing the keystore data and password. This is sensitive material: use this convenience workflow only in a private repository, restrict repository access, download it securely, add the two values as repository secrets, and delete the artifact/run afterward. The workflow cannot set repository secrets automatically without adding another privileged credential, which would violate the two-secret design.

**Back up the signing key securely.** If it is lost, future RotexDroid releases cannot update installations signed with that key.

### Build workflow outputs

- Pull request: `rotexdroid-debug` artifact.
- Main/tag/manual build: `rotexdroid-release` artifact.

## Project layout

```text
RotexDroid/
├── .github/workflows/
│   ├── build.yml
│   └── generate-signature.yml
├── app/src/main/java/com/rotexdroid/
│   ├── ApkAssetRepository.kt
│   ├── AndroidManifestMetadata.kt
│   ├── ApkModels.kt
│   ├── MainActivity.kt
│   ├── TexturePackExporter.kt
│   ├── ApkPatchBuilder.kt
│   ├── ApkV2Signer.kt
│   ├── ApkSigningIdentity.kt
│   └── WorkspaceManager.kt
├── app/src/test/java/com/rotexdroid/
│   ├── ApkAssetRepositoryTest.kt
│   └── AndroidManifestMetadataTest.kt
├── scripts/
│   └── generate-signing-key-local.sh
├── app/build.gradle.kts
├── build.gradle.kts
└── settings.gradle.kts
```

## Technical references

- Android `ApplicationInfo`: `sourceDir` is the base APK path; `splitSourceDirs` contains installed split APK paths. https://developer.android.com/reference/android/content/pm/ApplicationInfo
- Android `PackageInstaller`: supports a single APK or a set of split APKs; split package sets must have matching package names, version codes, and signing certificates. https://developer.android.com/reference/android/content/pm/PackageInstaller
- Gradle GitHub Actions setup: https://docs.gradle.org/current/userguide/github-actions.html

## License

This project scaffold is provided under the MIT License. It is not affiliated with or endorsed by Roblox Corporation. Roblox and related marks belong to their respective owners. Do not redistribute Roblox application files or proprietary assets.
