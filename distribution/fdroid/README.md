# MediaCore 2.2.1 — priprema za F-Droid

**Status • lokalno proverena priprema za pregled. Prijava još nije poslata.** Zvanični APK, izvorni kod aplikacije, dizajn, funkcije i potpis ostaju nepromenjeni.

## Sadržaj

- PRIVACY.md i PRIVACY.en.md opisuju podatke, spoljne servise i brisanje.
- REVIEW.md je nacrt na engleskom za održavaoce. rs.mediacore.mobile.yml je predlog za fdroiddata. Fastlane sadrži opise, beleške izdanja, ikonu i četiri snimka postojećeg interfejsa za oba jezika.
- dependencies.txt navodi 81 komponentu razrešenu za releaseRuntimeClasspath, uključujući lokalni modul. To je inventar, bez garancije o svim licencama ili ranjivostima.
- check.py i checks.txt sadrže ponovljive lokalne provere i zabeleženi rezultat. Izvorni README na oznaci v2.2.1 je korisničko i razvojno uputstvo.

## Provera od 26. decembra 2026.

Na oznaci v2.2.1 pokrenuti su :provider:test i testReleaseUnitTest. Od 65 testova prošao je 61. Četiri testa koji traže žive servise su preskočena. Nema grešaka. Na odvojenoj kopiji izgrađen je nepotpisan APK pomoću assembleRelease, uz signingConfig null i Jump3r sa Maven Centrala. Gradle 8.10.2, AGP 8.8.2, Android SDK 35. U probnoj kopiji JAR arhive nisu korišćene kao zavisnost. Recept ih dodatno uklanja pre skeniranja. YAML je pročitan lokalnim parserom i proverene su obe sed zamene. Nije pokrenut zvanični F-Droid build server.

Kandidat i zvanični APK imaju isti paket, verziju 19, dozvole i bajtove svih raspakovanih datoteka van META-INF. Potpis i SHA-256 provereni su na zvaničnom APK-u. Nepotpisani APK služi samo za poređenje. Nije za instalaciju.

Za ponavljanje u korenu projekta postavi ANDROID_HOME i instaliraj Build Tools 35.0.0. Pokreni:

```sh
./gradlew :provider:test testReleaseUnitTest
python3 distribution/fdroid/check.py original.apk candidate-unsigned.apk
```

Za candidate-unsigned.apk koristi zasebnu kopiju navedene revizije, primeni rm i prebuild iz YAML-a samo u toj kopiji i pokreni ./gradlew assembleRelease. Za službeni pregled u fdroiddata proveri recept alatima fdroid lint, fdroid scanner i fdroid build za rs.mediacore.mobile:19. Pre prihvatanja proveri i ponovljivost sa potpisanim izdanjem. Testiranje na dodatnim Android verzijama, merenje baterije na fizičkom uređaju i antivirusna analiza nisu deo ovog izveštaja.

## Dozvole zvaničnog APK-a

| Android dozvola | Namena |
|---|---|
| INTERNET | Pretraga, mediji, omoti, tekstovi, praćenje i provera izdanja |
| ACCESS_NETWORK_STATE | Tip veze, planiranje bafera i nastavak preuzimanja |
| FOREGROUND_SERVICE | Aktivni servisi sa obaveštenjem |
| FOREGROUND_SERVICE_MEDIA_PLAYBACK | Reprodukcija u pozadini |
| FOREGROUND_SERVICE_DATA_SYNC | Preuzimanja u pozadini |
| POST_NOTIFICATIONS | Prikaz obaveštenja |
| WAKE_LOCK | Održavanje rada tokom reprodukcije |
| MODIFY_AUDIO_SETTINGS | Audio efekti i ekvilajzer |
| REQUEST_INSTALL_PACKAGES | Zahtev Android instalateru za ručno izabrano ažuriranje sa GitHuba |
| RECEIVE_BOOT_COMPLETED | Trajno zakazivanje provere praćenih izvora |
| rs.mediacore.mobile.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION | Interna zaštita dinamičkih prijemnika |

## Pre prijave

1. Potvrditi licencu projekta, prava na demo snimak i grafiku, licence zavisnosti i uslove izvora. Kontakt u tekstu vodi na javni GitHub Issues. Potvrditi da odgovara održavaocu.
2. Sa održavaocima proveriti GitHub updater. F-Droid zahteva informisan pristanak za preuzimanje izvršnih fajlova mimo njihove kontrole. Sadašnji ekran ne objašnjava taj rizik. Ako zahtevaju promenu, prvo je potrebno odobrenje vlasnika. Sam dokument ne menja ponašanje aplikacije.
3. Objaviti Fastlane metapodatke u izvornom repozitorijumu i uskladiti reviziju u receptu sa dostupnim metapodacima. Sačuvati postojeću oznaku v2.2.1. Predlog recepta ide u poseban repozitorijum fdroiddata pod metadata/. Ne objavljivati privatne ključeve.
4. Za prelazak sa GitHub verzije prvo potvrditi potpis. Različiti potpisi sprečavaju uobičajenu nadogradnju. Ne deinstalirati bez rezervne kopije. Android i Play Protect samostalno odlučuju o proverama i upozorenjima. Ne isključivati zaštitu.

[Pravila prijema](https://f-droid.org/en/docs/Inclusion_Policy/) · [Vodič za prijavu](https://f-droid.org/en/docs/Submitting_to_F-Droid_Quick_Start_Guide/) · [Metapodaci](https://f-droid.org/en/docs/Build_Metadata_Reference/) · [Ponovljivost](https://f-droid.org/en/docs/Reproducible_Builds/) · [Izvor i uputstvo](https://github.com/vlada2djokic-rgb/MediaCore/tree/v2.2.1)
