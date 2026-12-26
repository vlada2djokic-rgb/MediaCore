# MediaCore 2.2.1-fdroid

Kandidat za centralni katalog. Prijava još nije poslata. Ova grana ne menja GitHub izdanje na main.

## Izgradnja

JDK 17 ili 21, Android SDK 35, Build Tools 35.0.0 i Python 3.10+. Postavi ANDROID_HOME i iz korena projekta pokreni sledeće komande. Na Windowsu koristi gradlew.bat.

```sh
./gradlew :provider:test testReleaseUnitTest assembleRelease assembleDebug
python3 distribution/fdroid/check.py
```

- Release koristi rs.mediacore.mobile, versionCode 19. APK je namerno nepotpisan. Potpisivanje je deo distribucije. Ne instaliraj ga direktno.
- Debug koristi rs.mediacore.mobile.fdroidtest i sopstvene podatke. Može se instalirati pored zvaničnog APK-a. Test na zasebnom Android emulatoru nakon instalacije pokreće se sa python3 ci/device.py.
- Ažuriranja ove grane vodi F-Droid klijent. MediaCore nema ugrađeni instalater niti preuzima APK sa GitHuba. Provera testira obe varijante, dozvolu instalatera, izostanak adrese za ažuriranje, integritet paketa, lokalizacije i rezultate testova.

## Dozvole

INTERNET i ACCESS_NETWORK_STATE služe za izvore i baferovanje. FOREGROUND_SERVICE, FOREGROUND_SERVICE_MEDIA_PLAYBACK i FOREGROUND_SERVICE_DATA_SYNC omogućavaju reprodukciju i preuzimanje u pozadini. POST_NOTIFICATIONS služi za obaveštenja, WAKE_LOCK održava aktivnu reprodukciju, MODIFY_AUDIO_SETTINGS omogućava audio efekte, a RECEIVE_BOOT_COMPLETED trajni raspored provera praćenih izvora. DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION je interna AndroidX zaštita prijemnika. Fajlove i foldere bira korisnik.

## Prijava i ograničenja

Predlog rs.mediacore.mobile.yml ide u metadata/ u projektu fdroiddata. Proveriti uz fdroid lint, fdroid scanner i fdroid build za rs.mediacore.mobile:19 pre prijave. Ne uključivati GitHub APK kao referencu za ponovljivu izgradnju jer koristi drugi kod. Za sledeća izdanja ažurirati reviziju, verziju, opis izmena i test paketa. Automatsko praćenje GitHub oznaka je isključeno da se ne izgradi druga grana.

Isti naziv paketa ne garantuje prelazak sa GitHub izdanja. Ne instalirati preko postojeće aplikacije bez provere potpisa i više verzije. Sačuvati rezervnu kopiju i zasebno medijske fajlove.

Pogledaj REVIEW.md, PRIVACY.md, PRIVACY.en.md i dependencies.txt. Inventar zavisnosti služi za proveru licenci. Prava na demo snimak, grafiku, korišćenje servisa i zavisnosti treba potvrditi pre slanja. Testovi ne zamenjuju zvaničnu proveru niti garantuju odsustvo sistemskih upozorenja.

[Pravila](https://f-droid.org/en/docs/Inclusion_Policy/) · [Prijava](https://f-droid.org/en/docs/Submitting_to_F-Droid_Quick_Start_Guide/)
