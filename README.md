# Prasna rain — Android App (GitHub Actions APK Builder)

## How to Build the Android APK on GitHub (No Android Studio Needed)
1. Create a new repository on GitHub (e.g., `prasna-rain-android`).
2. Extract this ZIP and upload all files (including the `.github` folder) to the repository.
3. Open the **Actions** tab on GitHub → click **Build Prasna rain Android APK** → **Run workflow** (or it runs automatically on push).
4. Once green, download **Prasna-rain-android-apk** from the Artifacts section and install `Prasna-rain-android.apk` on your Android phone.

## Auto-Sync with `Download/PrasnaRain/`
- **On Exit / Background:** Automatically writes every chapter as `chapter-<code>.json` plus `progress.json` into `Download/PrasnaRain/`.
- **On Launch & Chapter Practice:** Fetches chapter data directly from `Download/PrasnaRain/`.
- **Optional Folder Link (Android 11+):** Open **More → Link Download/PrasnaRain Folder** once if you also copy `.json` files manually from Telegram into `Download/PrasnaRain/` so the app can read externally added files too.
