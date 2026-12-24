# VYRAL AI (v0.1 core)
**Compilation has not been verified.**

## Build on GitHub
1. Create an empty repository.
2. Unzip, then inside `VyralAI` run: `git init -b main && git add . && git commit -m init && git remote add origin <URL> && git push -u origin main`
   (Web upload can skip the hidden `.github` folder.)
3. Actions > Build APK > latest run > Artifacts > `vyral-debug-apk`. Unzip and install.

Android Studio: open the folder, use JDK 17 and Gradle 8.9 (no wrapper is included).

## Works (untested on a device)
Channel add/edit/delete/switch, script templates and editing, projects, text sharing, voice record/import/play/delete, captioned MP4 export with gentle zoom, Google Trends link.

## Pending
AI script/topic/narration (all channel fields are stored for this), voice cloning/TTS, audio enhancement, audio in video, music/SFX, image and B-roll insertion, timeline, cuts/transitions, caption styling, preview, in-app trends and topic saving, TXT file export, separate Dashboard/Settings screens, encrypted storage (samples are in app-private storage).

## Adding AI later
Route calls through your own backend so API keys never ship in the APK. Replace `template()` in `MainActivity.kt` with that request and add the INTERNET permission.
