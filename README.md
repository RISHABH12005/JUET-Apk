# JUET Student Portal

An independent Android student project with public university updates, optional Gmail access and saved job alerts. This is not an official JUET app.

## Using the app

- **Student:** open the official portal in your browser, or explore a clearly labelled demo. The private portal is not connected and live student records are not available in this app.
- **Updates:** browse, search and filter official announcements, academic calendars and university news. Tap a card to open its official source. The app checks once per minute while the page is open, with a GitHub snapshot or locally saved data if the website is unavailable.
- **Gmail:** explicitly authorize your university or personal Google account to see recent inbox subjects and senders. No automatic background reading or message sending. See [Gmail setup](GOOGLE_OAUTH_SETUP.md).
- **Job Alerts:** share or paste a job post, or save a suggested Gmail subject manually. Saved posts are stored locally.

The public snapshot is checked by GitHub Actions every five minutes (subject to GitHub scheduling); changes are published only when all public sources have been retrieved. The app displays status when data may be stale.

## Build

Open this project in Android Studio with Android SDK 35 and JDK 17. Sync Gradle, then build the debug APK; it appears in `app/build/outputs/apk/debug/app-debug.apk`.

For developer checks: `gradle testDebugUnitTest assembleDebug` and `python3 -m unittest discover -s tests -v`. Use `[skip apk release]` in a QA-only main push commit message to build and test without publishing or removing any releases.

Do not enter or share university credentials in this app. Gmail access requires Google OAuth registration matching the installed signing certificate and may be restricted by university policy.
