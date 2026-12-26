# MediaCore 2.2.1-fdroid

Request for packaging review of rs.mediacore.mobile, versionCode 19, minSdk 28, targetSdk 35. The repository branch is f-droid. Build from the commit in rs.mediacore.mobile.yml. Use assembleRelease. The debug package is for local testing only.

The app plays local and online media and supports caching, downloading recordings, audio conversion and subscription checks. NonFreeNet is proposed due to optional proprietary services including YouTube. Please review online sources, content rights, artwork, the demo track, licensing and any additional anti-features. See PRIVACY.en.md for automatic lyrics requests, update handling and network use.

This branch removes the GitHub updater, package installer permission and APK provider. No upstream APK signing is configured. The F-Droid client manages updates. The separate GitHub distribution uses the same production package and a different build. Do not use its APK as a reproducibility reference or assume cross-signature upgrades work.

Jump3r is resolved from Maven Central. Project licensing is GPLv3. Check licenses/ for Onest and Jump3r terms, and dependencies.txt for the runtime inventory, including the JitPack dependencies. No scanner bypasses are requested.

Test without signing in. Play Aurora, try the waveform controls, switch to another app and return. Test a local playlist, a permitted download and recovery from interrupted streaming. Check Settings for the F-Droid update notice.
