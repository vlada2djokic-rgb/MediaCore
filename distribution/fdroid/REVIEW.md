# MediaCore · request for packaging review

[Source at v2.2.1](https://github.com/vlada2djokic-rgb/MediaCore/tree/v2.2.1) · [Release](https://github.com/vlada2djokic-rgb/MediaCore/releases/tag/v2.2.1) · rs.mediacore.mobile · 19 · minSdk 28 · targetSdk 35

MediaCore plays user-selected local files, radio, podcasts and online services. It supports playlist rules, background playback, recording downloads, audio conversion and caching. Please review the network services, download permissions, licenses and existing GitHub updater before considering inclusion. No functionality has been disabled for this candidate.

## Review points

* NonFreeNet is proposed for proprietary online services. Automatic lyrics lookup, feed refresh, artwork, streaming, update checks and optional SponsorBlock are documented in PRIVACY.en.md. Assess any further anti-features with the maintainers.
* GitHub checks default to on. The APK is fetched on user action. The current UI does not explicitly explain that direct updates bypass F-Droid review. Please assess this against the opt-in rule. No claim of an exemption.
* The project ships a GPLv3 license. Confirm the SPDX choice with the author, rights to the bundled Aurora demo, imagery, and third-party service and download terms. Onest is covered by licenses/Onest-OFL.txt. Jump3r is LGPL 2.1 or later. The repository has its sources and license. Its v1.0.5 JAR matches Maven Central byte for byte. NewPipeExtractor v0.27.2 is GPLv3 or later. Review the complete dependency list, including JitPack artifacts, and any runtime script processing. Build-time scanner exceptions are not requested.
* The metadata targets the published release. Fastlane assets must be included upstream before submission. Screenshots show existing Serbian screens from the 2.x series. Retake if a screen changes.
* A local build compared equal for all uncompressed entries outside META-INF. This is not proof of reproducibility. Verify on fdroidserver with the signed upstream APK before enabling Binaries and AllowedAPKSigningKeys. Avoid replacing existing installations with a differently signed build.

## Smoke test

Launch without an account, play Aurora, open the player and cycle all waveform modes. Seek, pause, resume and send the app to the background. Check notification controls. Add an authorized local file through the Android picker, create a playlist, relaunch and confirm persistence. With an authorized online source, check buffered shading, network interruption and recovery. Test consent before any update download. Verify no private data is included in public issue reports.
