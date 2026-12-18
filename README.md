# RotexDroid

**Roblox asset customization for Android.** RotexDroid inspects locally selected Roblox APK files, browses assets under `assets/content/`, previews supported images, fonts and text/config assets, stages replacements, exports `.rotexpack` files, and builds asset-patched APK output.

> **Current status: 0.5.0.** The APK Patch Builder applies replacements, adds imported assets, and removes staged deletions under `assets/content/`. It preserves untouched ZIP entries, validates the selected Roblox package/version set by parsing each APK binary manifest directly (including configuration splits), and signs rebuilt APKs with APK Signature Scheme v2 using a device-local Android Keystore key. It does not change DEX/code, manifests, or integrity checks.

## What works in 0.5.0

- Detects the installed Roblox package (`com.roblox.client`) through Android `PackageManager` and attempts to copy the base APK and installed split APKs into RotexDroid's private workspace.
- Provides a file-picker fallback for importing `base.apk` and split APK files.
- Lists the top-level folders and files inside `assets/content/` in the base APK, with global filename/path search across the full content tree.
- Filters assets by Images, Fonts, Text, Models, Audio, or Other, and sorts listings by name or size.
- Previews standard Android image formats (PNG, JPEG, WebP, BMP, GIF) plus custom-decoded TGA, QOI, PPM, PGM/PNM, and supported KTX/KTX2 textures. Additional texture/image containers such as ASTC, Basis, PVR, HDR, EXR, HEIF/HEIC, AVIF, and JPEG 2000 are classified as images and receive the fallback byte visual when this build cannot decode their payload.
- **DDS preview:** decodes BC1/DXT1, BC2/DXT3, BC3/DXT5, BC4, BC5, and uncompressed RGB(A) data. BC5 previews reconstruct a normal-map blue channel for easier inspection.
- Previews `.ttf`, `.otf`, and `.ttc` fonts using a live specimen rendered with the selected font.
- Shows readable source for text/config formats such as `.txt`, `.json`, `.xml`, `.lua`, `.cfg`, `.ini`, `.fnt`, `.svg`, `.obj`, `.mtl`, `.gltf`, `.vert`, `.frag`, `.glsl`, `.md`, `.csv`, `.yaml`, `.yml`, `.toml`, `.html`, `.css`, and JavaScript/TypeScript files.
- Shows a **raw-data visual** for binary files when a real decoder is unavailable. This provides a visible file preview and format details, and is explicitly labelled as a byte visualization rather than a decoded texture render.
- Shows basic container/header details for supported binary assets, including GLB/FBX model headers and WAV audio metadata.
- Imports one or more arbitrary assets into the currently open `assets/content/` folder. Existing paths become replacements; new paths are added to the APK during patch building.
- Replaces any existing asset with another file of the same extension, and allows staged replacements/imports to be undone.
- Marks existing assets for deletion from the patched APK, with restore support. Original imported APK files are never modified.
- Provides **Replace all fonts**, which finds `.ttf`, `.otf`, and `.ttc` assets recursively under `assets/content/` in the base APK and stages one chosen font for every match.
- Displays the number of staged changes and provides a confirmation-protected **Clear all staged changes** action.
- Imports `.rotexpack` and `.rotexpacks` ZIP archives and exports `.rotexpack` archives. Format 3 packs can contain replacements, additions, and deletions; the importer also accepts legacy Format 2 packs.
- **APK Patch Builder:** applies staged replacements, adds new files to `assets/content/` in the base APK, removes staged entries, removes obsolete APK signature metadata, preserves untouched entries, aligns stored native libraries, and writes a v2-signed output APK.
- For split installs, rebuilds every imported APK split with the same device-local signing identity and packages the set in a ZIP with installation notes. Split metadata is read from each binary `AndroidManifest.xml`; RotexDroid does not rely on `PackageManager.getPackageArchiveInfo()` for split APKs, since that archive API can return null for configuration splits.
- Validates that selected inputs are Roblox APKs from the same package version and that exactly one base APK is selected.
- Includes GitHub Actions workflows for building a signed RotexDroid release and generating a signing identity.

## Not included

- Installing the built APK from inside RotexDroid. The app exports the patched APK or split set for the user to install separately.
- Rewriting executable code, app manifests, DEX files, or changing client integrity behavior.
- Installing modified Roblox packages or bypassing Roblox integrity checks/anti-cheat.
- Guaranteeing that custom assets will be accepted or used by Roblox.

## Preview limitations

- DDS support covers BC1 through BC5 and uncompressed RGB(A). BC6H, BC7, signed BC formats, and unusual legacy pixel layouts are not decoded yet; unsupported files show a raw-data visual plus available format/header details, not a true rendered texture.
- KTX/KTX2 previews currently support uncompressed 2D RGB/RGBA/BGRA data. GPU-compressed or supercompressed KTX payloads (including Basis and ASTC payloads) are not decoded and instead use the raw-data visual.
- OBJ/MTL/glTF/FBX files are shown as source or metadata; RotexDroid does not render interactive 3D scenes.
- WAV files show basic metadata only; audio playback and waveform visualization are not included.
- SVG files show their source markup rather than a rendered vector preview.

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
5. Navigate through `assets/content/`, or use **Search all assets** to find a file anywhere in the content tree. Filter by type and sort by name or size.
6. Open an image/texture for a decoded preview where supported. Unsupported binary files show a labelled raw-data visual and any available header metadata. Open font files for a live specimen, or text/config files for source.
7. Use **Add assets** to import files into the current folder. Open an existing asset to import a same-extension replacement or mark it for deletion. Deleted entries can be restored before building. Use **Replace all** in the compact font tools row to apply one selected font to every font found in the base APK content folder.
8. Import a `.rotexpack` or `.rotexpacks` archive from the home screen or asset browser to apply an existing patch. Export staged replacements, additions, and deletions into a portable pack, or use **Build patched APK** to create installable output.
9. For one APK, RotexDroid saves a signed `.apk`. For a split package, it saves a ZIP containing all rebuilt APK splits and `INSTALL.txt`. Extract the ZIP and install all APKs together (for example, with Android platform-tools: `adb install-multiple *.apk`). Do not install only `base.apk` when the package uses splits.
10. The output is signed with a new RotexDroid key. Uninstall the official Roblox app before installing the patched build. Roblox services may still reject a modified client; RotexDroid does not bypass those checks.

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
│   ├── AssetPreviewDecoder.kt
│   ├── AndroidManifestMetadata.kt
│   ├── ApkModels.kt
│   ├── MainActivity.kt
│   ├── TexturePackExporter.kt
│   ├── TexturePackImporter.kt
│   ├── ApkPatchBuilder.kt
│   ├── ApkV2Signer.kt
│   ├── ApkSigningIdentity.kt
│   └── WorkspaceManager.kt
├── app/src/test/java/com/rotexdroid/
│   ├── ApkAssetRepositoryTest.kt
│   ├── AssetPreviewDecoderTest.kt
│   ├── TexturePackImporterTest.kt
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
