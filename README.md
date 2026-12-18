# RotexDroid

**Roblox texture customization for Android.** RotexDroid is an Android Studio project for inspecting locally selected Roblox APK files, browsing assets under `assets/content/`, previewing supported image assets, staging replacement images, and exporting a portable `.rotexpack` texture pack.

> **Current status: MVP 0.1.0.** This first implementation imports/inspects APKs and exports replacement packs. It does **not** rebuild, re-sign, or install a modified Roblox package set. That is intentionally a later milestone requiring package/signature validation and device testing.

## What works in this MVP

- Detects the installed Roblox package (`com.roblox.client`) through Android `PackageManager` and attempts to copy the base APK and installed split APKs into RotexDroid's private workspace.
- Provides a file-picker fallback for importing `base.apk` and split APK files.
- Lists the top-level folders and files inside `assets/content/` in the base APK.
- Navigates folders and previews common image formats (PNG, JPEG, WebP, BMP, GIF) when Android can decode them.
- Stages a replacement image for a selected image asset.
- Exports staged replacements into a `.rotexpack` ZIP with a simple manifest.
- Includes GitHub Actions workflows for building a signed RotexDroid release and generating a signing identity.

## Not in this MVP

- Rebuilding a modified Roblox APK or split APK set.
- Installing modified Roblox packages.
- Decoding proprietary Roblox texture formats that Android's image decoder cannot read.
- Guaranteeing that custom assets will be accepted or used by Roblox.
- Bypassing Roblox integrity checks, anti-cheat, or other client protections.

## Open in Android Studio

1. Extract this repository.
2. Open the `RotexDroid` folder in Android Studio.
3. Configure Gradle 8.10.2 in Android Studio if it asks for a local Gradle distribution, and install Android SDK Platform 35.
4. Run the `app` configuration on an Android device or emulator running Android 8.0 (API 26) or newer.

The project uses JDK 17, Android Gradle Plugin 8.8.2, Kotlin 2.0.21, and Gradle 8.10.2. This source bundle does not include the Gradle Wrapper JAR; use Android Studio's configured Gradle distribution or install Gradle 8.10.2 and run `gradle :app:assembleDebug` from the project root. This environment did not have the Android SDK or Gradle installed, so a device-installable APK could not be built here.

## Using RotexDroid

1. Open the app.
2. Tap **Detect installed Roblox**. The app uses `PackageManager` to read `ApplicationInfo.sourceDir` and `splitSourceDirs`, then attempts to copy those APK files to its private workspace.
3. If Android blocks direct reading, tap **Import APK / split APK files** and select `base.apk` plus any split APKs you have access to.
4. Tap **Browse base APK assets**.
5. Navigate through `assets/content/` and select a supported image asset.
6. Choose a replacement image from the file picker.
7. Return to the home screen and export the `.rotexpack` file.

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
│   ├── ApkModels.kt
│   ├── MainActivity.kt
│   ├── TexturePackExporter.kt
│   └── WorkspaceManager.kt
├── app/src/test/java/com/rotexdroid/
│   └── ApkAssetRepositoryTest.kt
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
