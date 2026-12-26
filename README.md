# MediaCore 1.2.0

Plejer i menadžer preuzimanja za Android 9+. Paket rs.mediacore.mobile, versionCode 13. Kotlin, Jetpack Compose (Material 3), Media3, Room i zaseban Java modul `provider` sa NewPipeExtractor-om.

## Instalacija

APK je u odeljku Releases.

- **MediaCore-x.y.z.apk** je potpisan stalnim ključem. Od verzije 1.1.1 svako sledeće izdanje se instalira preko prethodnog i podaci ostaju. Verzije 0.8–1.0 imaju stari ključ, pa se prelazi jednom, po koracima ispod.
- **MediaCore-x.y.z-test.apk** nastaje kad ključ nije podešen u repozitorijumu. Ima zaseban paket (rs.mediacore.mobile.test), pa se instalira pored postojeće aplikacije i ne vidi njene podatke. Prenesi ih kroz Podešavanja → Rezervna kopija i Vrati iz kopije. Foldere sa muzikom prvo ponovo dodaj, jer Android dozvolu daje posebno svakoj aplikaciji. Svako test izdanje ima drugi ključ, pa pre sledećeg ukloni prethodno.

### Prelazak sa verzija 0.8–1.0

1. U staroj aplikaciji: Podešavanja → Rezervna kopija. Sačuvaj fajl u Download ili na Drive.
2. Preko računara prekopiraj preuzete fajlove iz `Android/data/rs.mediacore.mobile/files/Download`. Android briše taj folder zajedno sa starom aplikacijom.
3. Deinstaliraj staru aplikaciju i instaliraj novu.
4. Dodaj foldere sa muzikom, pa izaberi Podešavanja → Vrati iz kopije.

## Rad sa aplikacijom

- **Početna**: nastavak slušanja, miks, nedavno slušano i preporuke.
- **Pretraga**: YouTube, SoundCloud, Bandcamp, radio, podcast i PeerTube. Dodir pušta zvuk, strelica otvara izbor formata za preuzimanje, a tri tačke ostale opcije. Možeš da nalepiš link ili da ga podeliš iz druge aplikacije. Link plejliste ili kanala otvara celu listu, a skrolovanje učitava nove rezultate.
- **Preuzimanja**: MP3, M4A/Opus ili video do najvećeg kvaliteta koji izvor nudi. Cela plejlista, kanal ili podcast preuzima se strelicom u zaglavlju liste: izabereš format i stavke, a već preuzete se preskaču. Preuzimanje radi u pozadini, može da se pauzira i nastavi i posle prekida mreže. Fajlovi su u Music/MediaCore i Movies/MediaCore (na Androidu 9 u folderu aplikacije, koji se briše deinstalacijom).
- **Biblioteka**: uvoz fajlova i foldera, pretraga bez kvačica, plejliste, M3U, istorija, statistika i mogući duplikati. Uklanjanje iz biblioteke može da se opozove. Brisanje preuzetog fajla traži potvrdu.
- **Plejer**: red, tekst pesme (TXT ili LRC sa vremenom), tajmer, brzina, ekvilajzer, ceo ekran i mali prozor. Snimci duži od 10 minuta nastavljaju tamo gde su stali. Ujednačena jačina meri glasnoću (LUFS) i smanjuje razliku između pesama.
- **Rezervna kopija** čuva reference, liste, omiljeno i obeleživače, ali ne i same fajlove. Čuvaj je privatno.

Dostupnost sadržaja zavisi od izvora. Zaštićen (DRM) sadržaj nije podržan i aplikacija ne zaobilazi provere izvora. Preuzimaj samo sadržaj za koji imaš dozvolu.

## Izrada

JDK 17 ili 21, SDK 35. `./gradlew :provider:test testDebugUnitTest assembleDebug` (Windows: `gradlew.bat`). Provera sa pravim izvorima: `./gradlew :provider:test -Plive`.

| Fajl | Uloga |
| --- | --- |
| `src/Hub.kt`, `Catalog.java` | stanje i Room baza |
| `src/Downloads.kt`, `Mux.kt`, `Convert.kt` | red preuzimanja, spajanje i MP3 |
| `src/Streams.kt`, `Playback.kt` | adrese strimova i servis za reprodukciju |
| `provider/.../Pipes.java`, `Fetch.java` | izvori i preuzimanje u delovima |
| `src/Leveler.kt`, `Updates.kt` | ujednačena jačina i ažuriranje |
| `src/Bulk.kt`, `Main.kt`, `Screens.kt`, `Search.kt`, `Player.kt`, `Sheets.kt` | interfejs |

### Izdanje

Tag `v1.2.3` pokreće `.github/workflows/release.yml`, koji testira, gradi i objavljuje APK. Za potpisano izdanje dodaj u Settings → Secrets and variables → Actions: `MEDIACORE_KEYSTORE_BASE64`, `MEDIACORE_STORE_PASSWORD`, `MEDIACORE_KEY_ALIAS` i `MEDIACORE_KEY_PASSWORD`. Privatni ključ nikada ne ide u repozitorijum. Čuvaj ga na još jednom mestu: bez njega nova verzija ne može da se instalira preko postojeće.

Aplikacija jednom dnevno, ili na zahtev, proverava poslednje izdanje na GitHub-u. To može da se isključi u Podešavanjima. Pre instalacije se proveravaju paket, verzija i sertifikat. Test izdanje (`-test`) nema ovu proveru.

## Licence

MediaCore je dostupan pod GNU GPL v3 (LICENSE). Komponente zadržavaju svoje licence. NewPipeExtractor v0.27.2 je rad TeamNewPipe i saradnika, GPL v3 ili novija, https://github.com/TeamNewPipe/NewPipeExtractor/tree/v0.27.2 . MediaCore nije zvanična aplikacija projekta NewPipe. Jump3r 1.0.5 (The L.A.M.E. project i Sciss) je neizmenjena biblioteka pod LGPL 2.1 ili novijom. Izvor i licenca su u licenses. Možeš zameniti libs/jump3r.jar kompatibilnom bibliotekom i ponovo izgraditi aplikaciju. Izmene i obrnuti inženjering za proveru izmena su dozvoljeni u skladu sa LGPL.
