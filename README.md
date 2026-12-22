# MediaCore 1.0.0

Android 9+, paket rs.mediacore.mobile, versionCode 10. Projekat koristi Kotlin, Jetpack Compose, Media3, Room i zaseban Java modul sa NewPipeExtractor-om.

## Instalacija

Koristi potpisani APK iz ZIP arhive i izaberi Ažuriraj preko privatne verzije 0.8 ili 0.9. Zadrži staru instalaciju ako Android prijavi sukob potpisa. Razvojni APK sa GitHub Actions koristi zaseban ključ. Pri prvom pokretanju postojeći indeks iz SharedPreferences prelazi u lokalnu Room bazu. Stari indeks ostaje za oporavak.

## Rad sa aplikacijom

- Početna nudi miks, preporuke Za tebe i probnu melodiju Aurora. Prevuci glavni sadržaj levo ili desno za promenu kartice. Kontrole možeš prebaciti na engleski. Deo dodatnih poruka ostaje na srpskom.
- Uvezi audio ili video ili u Biblioteci izaberi Skeniraj folder. Odobrenje čitanja se čuva za izabrane lokacije. Uvoz je ograničen na 20.000 stavki po folderu. Statistika prikazuje trajanje slušanja od verzije 1.0. Duplikati su kandidati sa podudarnim nazivima. Ništa se automatski ne briše.
- U Biblioteci možeš kreirati plejliste, birati aktivnu listu, spajati sadržaj M3U i izvoziti reference. Meni sa tri tačke služi za omiljene stavke, listu i izvoz MP3 iz lokalnih fajlova. Za konverziju su podržani ulazi koje Android dekodira u 16-bitni mono ili stereo PCM. Ne zatvaraj aplikaciju do završetka.
- Podešavanja nude Rezervnu kopiju i Spajanje iz kopije. JSON sadrži reference na fajlove, plejliste, omiljene i internet obeleživače. Čuvaj ga privatno. Ne kopira audio, video, preuzimanja, dozvole, istoriju ni ključeve. Obnova zadržava postojeće stavke. Za drugi telefon ponovo odobri pristup lokalnim folderima.
- Audio Studio nudi profile, ekvilajzer uređaja i opciono preklapanje lokalnih pesama od 2, 4 ili 6 sekundi pri normalnoj brzini. Sa isključenim preklapanjem Media3 preuzima kontinuitet između kompatibilnih zapisa. Red može sadržati do 300 stavki pri pokretanju iz biblioteke. Za tekst pesme uvezi svoj TXT ili LRC do 65.536 znakova. Tekst se prikazuje bez vremenske sinhronizacije.
- Pretraga nudi YouTube, SoundCloud i Bandcamp bez API ključa. Dodirni rezultat za opcije ili ＋ za kolekciju Sačuvano. Podržane su prva stranica i prvi odeljak kanala. Izbor Automatski preferira audio na ograničenoj mreži i adaptivni HLS na ostalim mrežama. Dostupnost strimova zavisi od izvora. Za HTTP 403 koristi originalni plejer. NewPipe ne garantuje dostupnost svih servisa. Za zvaničnu YouTube API pretragu opcioni ključ se koristi samo tokom sesije.
- Za lokalne snimke postoje kontrole punog ekrana, premotavanje dvostrukim dodirom i PiP. Radio i podcasti koriste HTTPS. Koristi samo dozvoljena preuzimanja. Android DownloadManager upravlja direktnim fajlovima, a otvaranje kartice Preuzeto registruje ih u biblioteci. Deinstalacija uklanja privatne fajlove aplikacije. Zaštiti izvoze sa privatnim linkovima. Android Auto zahteva podržano vozilo i odgovarajuće uslove distribucije.

## Ažuriranje i izrada

Opcionalno unesi pouzdani HTTPS URL JSON dokumenta sa poljima versionCode (broj) i url (HTTPS adresa na istom hostu). Provera se obavlja pri otvaranju jednom dnevno ili ručno. Za direktni .apk bez preusmerenja pre instalacije se proveravaju paket, verzija i sertifikat. Android traži potvrdu korisnika. Nema unapred podešenog servera ili automatskog objavljivanja potpisanih verzija. GitHub Actions jednom dnevno proverava izdanje NewPipeExtractor i izveštava u sažetku provere.

JDK 21, SDK 35, Gradle 8.10.2. Pokreni ./gradlew :provider:test assembleRelease (Windows gradlew.bat). JitPack se koristi samo za com.github.TeamNewPipe. Privatni ključ se ne nalazi u projektu. Android workflow testira modul, gradi APK i obavlja osnovne provere u emulatoru. Razvojni APK nije za nadogradnju potpisane verzije.

## Licence

MediaCore je dostupan pod GNU GPL v3 (LICENSE). Komponente zadržavaju svoje licence. NewPipeExtractor v0.27.2 je rad TeamNewPipe i saradnika, GPL v3 ili novija, https://github.com/TeamNewPipe/NewPipeExtractor/tree/v0.27.2 . MediaCore nije zvanična aplikacija projekta NewPipe. Jump3r 1.0.5 (The L.A.M.E. project i Sciss) je neizmenjena biblioteka pod LGPL 2.1 ili novijom. Izvor i licenca su u licenses. Možeš zameniti libs/jump3r.jar kompatibilnom bibliotekom i ponovo izgraditi aplikaciju. Izmene i obrnuti inženjering za proveru izmena su dozvoljeni u skladu sa LGPL.
