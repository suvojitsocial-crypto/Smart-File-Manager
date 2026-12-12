# How to Build & Install SmartFiles AI (.apk) on Your Android Phone

## Option 1: Build APK Online (No PC / No Android Studio Needed!)
You can compile the installable `.apk` for free using GitHub Actions directly from your phone or browser:

1. Create a free account on [GitHub.com](https://github.com) and create a **New Repository** (e.g., `SmartFilesAI`).
2. Extract `SmartFilesAI_Android_Project.zip` and upload all files (including the `.github` folder) into that repository.
3. Open the **Actions** tab in your GitHub repository -> click **Build SmartFiles AI Android APK** -> click **Run workflow**.
4. Wait ~2-3 minutes for the green checkmark.
5. Scroll to **Artifacts** and download **`SmartFilesAI-APK`**.
6. Unzip it, tap **`app-debug.apk`** on your Android phone, allow *"Install from unknown sources"*, and install!

---

## Option 2: Build & Install via Android Studio (PC / Mac)
1. Install **Android Studio** (Koala / Ladybug or newer).
2. Extract `SmartFilesAI_Android_Project.zip`.
3. Open Android Studio -> **Open** -> select the extracted folder.
4. Wait for Gradle Sync to finish.
5. Connect your Android phone with USB Debugging enabled and click **Run**, OR go to:
   **Build -> Build Bundle(s) / APK(s) -> Build APK(s)** to generate `app-debug.apk` and copy it to your phone.

---

## Included Features
- **One-Click Smart Sort** with Undo (Documents, Photos, Music, Videos, Compressed, Others)
- **On-Device Face AI** (Google ML Kit) with **Zero-Duplication Group Photo Linking** & multi-person Face Search
- **Speak & Write AI Chat Box** (Android Voice Recognition + natural language + OCR search, excluding locked/vault files)
- **AES-256-GCM Private Vault** + Biometric Unlock + **12-Word Password Recovery Key** (Default Demo PIN: `1234`)
- **Folder-Wise Password Lock**, **Hide Folder (`.nomedia`)**, and **Recycle Bin** with 1-tap restore
- **External Storage (SD/USB)** detection & **Network/Cloud Storage** profile manager
