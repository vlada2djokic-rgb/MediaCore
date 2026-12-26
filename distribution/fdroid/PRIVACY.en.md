# MediaCore 2.2.1 privacy notice

26 December 2026 · rs.mediacore.mobile · v2.2.1

MediaCore requires no account. The library, playlists, favorites, preferences, searches, positions and listening statistics are stored on the device. Android lets you choose files and folders. The waveform uses player audio without microphone access. The app includes no advertising or standalone usage analytics service.

Private listening pauses new history, position and statistics records and audio cache writes. It does not erase existing records or prevent network requests. The audio cache targets 500 MB. Android can evict cached files sooner. Artwork can be cached separately.

## External requests

Search, streaming and downloads can send search terms, URLs and identifiers to the selected service and delivery servers. These include YouTube, YouTube Music, SoundCloud, Bandcamp, PeerTube, Sepia Search, Radio Browser, Apple podcast search, feeds, stations and artwork hosts. They see IP addresses and request details. Their own retention policies apply. Following channels can trigger periodic background requests and selected downloads until you unfollow.

Automatic lyrics lookup is enabled initially. Opening the player can send the artist and title, including for local music, to LRCLIB. Disable lookup in Settings. Optional SponsorBlock requests include a prefix of a hashed video identifier. Spotify archives are read locally. Matching can send track names and artists to search providers. Supported links can be sent to Spotify oEmbed.

By default the official app checks GitHub daily for releases. Turn off automatic checks in Settings. Choosing to update downloads an APK and invokes the Android installer.

## Your controls

Sharing sends selected information to the app you choose. Exports and backups can contain library information and media URLs. Keep them private, including when choosing cloud storage. Clear cache or app storage in Android settings to remove cached or local app data. Clearing storage removes the library. Delete exports and downloads from shared folders separately. On Android 9, uninstalling can remove downloads in app storage.

Contact the [project issue tracker](https://github.com/vlada2djokic-rgb/MediaCore/issues). Reports are public. Do not post personal data, tokens, backups or private URLs.
