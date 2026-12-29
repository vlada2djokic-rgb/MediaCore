# MediaCore 2.3.0

Plejer i menadžer preuzimanja za Android 9+. Paket rs.mediacore.mobile, versionCode 23. Kotlin, Jetpack Compose (Material 3), Media3, Room i zaseban Java modul `provider` sa NewPipeExtractor-om.

## Bafer za onlajn pesme

Na Wi-Fi vezi bez ograničenja plejer pokušava da učita 180 sekundi unapred. Na mobilnoj mreži i tarifiranim vezama cilj je 90 sekundi. Za pokretanje je dovoljno 2,5 sekundi zvuka, a posle pražnjenja bafera plejer čeka 8 sekundi. Kada ima dovoljno zvuka, priprema oko 15 sekundi sledeće onlajn pesme u redu. Količina zavisi od izvora, veličine segmenata, raspoložive memorije i veze. Radio uživo, video, podkasti i lokalni fajlovi zadržavaju standardno baferovanje.

Na talasu boja teme označava odsvirani deo, svetlosiva učitani deo ispred trenutne pozicije, a tamnosiva deo koji tek treba učitati. Prikaz prati bafer trenutne pesme u plejeru.

Plejer čuva do 500 MB audio-podataka u kešu aplikacije. Najduže nekorišćeni delovi se prvi uklanjaju. Privatno slušanje isključuje upis audio-podataka u keš. Android može da oslobodi keš kada mu zatreba prostor. Za pouzdano slušanje bez interneta koristi Preuzimanja.

## Novo u verziji 2.3

„Pusti na TV-u“ šalje YouTube snimak na televizor sa aplikacijom [MediaCore TV](https://github.com/vlada2djokic-rgb/MediaCore-TV). Povezuje se jednom, skeniranjem koda iz njenih Podešavanja. Telefon se obraća TV-u direktno na kućnoj mreži. Svaka komanda i svaki odgovor imaju potpis napravljen ključem iz koda, a ključ se ne šalje. Sadržaj komandi nije šifrovan. Kad TV dobije drugu adresu, telefon ga sam pronalazi.

## Novo u verziji 2.2

U plejeru dodirni naziv režima ispod trake za premotavanje da ga promeniš. U Podešavanjima, u odeljku „Talas u plejeru“, možeš da izabereš režim direktno i podesiš 30 ili 60 FPS. Izbor se pamti na uređaju.

- **Dynamic Wave** je početni režim. Oblik pesme pulsira uz jačinu zvuka i promene u frekvencijama.
- **Spectrum** prikazuje frekvencije od niskih ka visokim.
- **Mirror** preslikava spektar oko sredine trake.
- **Statični talas** zadržava prikaz iz verzije 2.1.

Početno ograničenje je 30 FPS. Analiza spektra koristi zvuk plejera bez mikrofona. Zaustavlja se na pauzi, kada plejer nije vidljiv i kada Android štedi bateriju. U režimu štednje prikazuje se statični talas. Kada isključiš štednju, vraća se tvoj izbor.

## Novo u verziji 2.1

- Podešavanja → Format preuzimanja. Izbor važi za strelice uz rezultate, izabrane stavke i liste. Ponuđeni su MP3 192 kbps, M4A, Opus i video 480p, 720p ili 1080p. Početni izbor je raniji format za grupe, odnosno MP3 na novoj instalaciji. Izvorni MP3 se ne kodira ponovo. Kad nema traženog kvaliteta ili kodeka koristi se dostupan format. Audio izvori bez videa daju zvuk. Direktni fajlovi i podkasti zadržavaju izvorni format. Tri tačke nude ručni izbor. Za praćene kanale postoji i opcija „Podrazumevano“ uz posebne izbore po kanalu.
- Talas prikazuje izmerenu jačinu dekodiranog zvuka kroz vreme. Tačke prikazuju još neobrađene delove. Za lokalne pesme do 15 minuta otvoren plejer može unapred da izračuna ceo talas i zadrži ga u memoriji. U režimu štednje baterije, na mreži, za video i duge snimke prikaz se popunjava tokom reprodukcije. Za radio se prikazuje poslednjih nekoliko sekundi. Mikrofon se ne koristi.
- Reprodukcija lokalnih fajlova ne drži Wi-Fi aktivnim. Napredak na ekranu se ne osvežava kad aplikacija nije vidljiva. Red čeka obaveštenje Androida o povratku mreže, a periodična provera kanala se odlaže kad je baterija pri kraju.

## Novo u verziji 2.0

Sve opcije su besplatne. Kod je razvijan na grani `Dizajn4MediaCore`.

- Na početnoj su prečice za pametne liste, radio, podkaste i statistiku. U plejeru prevuci omot za promenu pesme, dodirni izvođača za albume u biblioteci ili prevuci po traci za premotavanje.
- Biblioteka → Pametne. Napravi listu ili prilagodi predlog. Svi izabrani uslovi važe zajedno. „Nikad“ bira stavke bez zabeleženog slušanja, a „90+ dana“ prethodno slušane stavke. Lista se preračunava pri otvaranju i izmenama. Red koji već svira se ne menja. Ikona olovke otvara izmenu ili brisanje pravila. Rezervna kopija uključuje pravila. Pri vraćanju prednost ima istoimeno pravilo na telefonu.
- Za grupnu izmenu oznaka dugo pritisni stavku, izaberi ostale, pa Još → Uredi oznake. Menjaju se samo podaci u biblioteci.
- Statistika prikazuje poslednjih sedam dana ili dvanaest meseci, od instalacije verzije 2.0. Dodirni stubić za trajanje. Ukupno vreme i najčešće slušani izvođači obuhvataju i starija slušanja.
- U Podešavanjima izaberi boju, uključi boje omota ili privatno slušanje. Privatno slušanje pauzira lokalno beleženje pretraga, slušanja i pozicija. Mrežni servisi i dalje dobijaju zahteve za sadržaj.

## Instalacija

APK je u odeljku Releases.

- **MediaCore-x.y.z.apk** je potpisan stalnim ključem. Od verzije 1.2.0 svako sledeće izdanje se instalira preko prethodnog i podaci ostaju. Starije verzije imaju drugi ključ, pa se prelazi jednom, po koracima ispod.
- **MediaCore-x.y.z-test.apk** nastaje kad ključ nije podešen u repozitorijumu. Ima zaseban paket (rs.mediacore.mobile.test), pa se instalira pored postojeće aplikacije i ne vidi njene podatke. Prenesi ih kroz Podešavanja → Rezervna kopija i Vrati iz kopije. Foldere sa muzikom prvo ponovo dodaj, jer Android dozvolu daje posebno svakoj aplikaciji. Testna izdanja sa istim potpisom mogu da se nadograde jedno preko drugog. Ako je potpis drugačiji, sačuvaj rezervnu kopiju pre uklanjanja stare testne verzije.

### Prelazak sa verzija pre 1.2.0

1. U staroj aplikaciji: Podešavanja → Rezervna kopija. Sačuvaj fajl u Download ili na Drive.
2. Samo za verzije 0.8–1.0: preko računara prekopiraj preuzete fajlove iz `Android/data/rs.mediacore.mobile/files/Download`. Android briše taj folder zajedno sa starom aplikacijom.
3. Deinstaliraj staru aplikaciju i instaliraj novu.
4. Dodaj foldere sa muzikom, pa izaberi Podešavanja → Vrati iz kopije.

## Rad sa aplikacijom

- **Početna**: nastavak slušanja, prečice (Omiljeno, Tvoj miks, Preuzeto, Započeto), nedavno slušano i preporuke.
- **Izbor više stavki**: dug pritisak na stavku, pa dodir za ostale. Drugi dug pritisak bira sve između. Radi u pretrazi, biblioteci, preuzimanjima i na početnoj. Izabrano se odjednom preuzima, pušta, deli, dodaje u plejlistu ili briše.
- **Pretraga**: YouTube, YouTube Music (samo zvanične pesme), SoundCloud, Bandcamp, radio, podcast i PeerTube. Dodir pušta zvuk, strelica odmah preuzima u podešenom formatu, a tri tačke otvaraju dodatne opcije. Možeš da nalepiš link ili da ga podeliš iz druge aplikacije. Link plejliste ili kanala otvara celu listu, a skrolovanje učitava nove rezultate. Zvonce u zaglavlju kanala ili podcasta uključuje praćenje: Android nekoliko puta dnevno proverava ima li nečeg novog, a novo može i samo da se preuzme.
- **Preuzimanja**: MP3, M4A/Opus ili video do najvećeg kvaliteta koji izvor nudi. Strelica u zaglavlju preuzima plejlistu do 500 stavki, odnosno učitane snimke kanala ili epizode podkasta. Za plejliste čiji kraj nije učitan i za više od 30 stavki traži potvrdu. Već preuzete stavke istog formata se preskaču. Za ručni izbor koristi tri tačke. U „Dodaj link“ može da se nalepi više linkova. Preuzimanje radi u pozadini, može da se pauzira i nastavi i posle prekida mreže. Fajlovi su u Music/MediaCore i Movies/MediaCore (na Androidu 9 u folderu aplikacije, koji se briše deinstalacijom).
- **Biblioteka**: kartice Sve, Plejliste, Video i Preuzeto. Pod „Još“ su istorija, statistika, mogući duplikati i ostale liste. Znak plus dodaje foldere, fajlove i plejliste (M3U, Spotify). Svaka plejlista ima svoju stranicu, a izvoz i brisanje su u njenim opcijama. Pretraga radi i bez kvačica. Uklanjanje iz biblioteke može da se opozove. Brisanje preuzetog fajla traži potvrdu.
- **Plejer**: boja prati omot. Prevlačenje malog plejera levo ili desno menja pesmu. Tu su red, tekst pesme (automatski sa servisa LRCLIB, ili TXT i LRC fajl), titlovi za video, tajmer, brzina, ekvilajzer, ceo ekran i mali prozor. Snimci duži od 10 minuta nastavljaju tamo gde su stali. Ujednačena jačina meri glasnoću (LUFS) i smanjuje razliku između pesama.
- **Izgled**: tamna ili svetla tema, ili kao na telefonu. Bira se u Podešavanjima.
- **Preskakanje sponzorisanih delova** na YouTube-u uključuje se u Podešavanjima.
- **Rezervna kopija** čuva reference, podatke o pesmama, liste, omiljeno, praćene kanale i obeleživače, ali ne i same fajlove. Čuvaj je privatno.

### Spotify

MediaCore ne pušta i ne preuzima sadržaj sa Spotify-ja, jer je on zaštićen, a uslovi zabranjuju zaobilaženje reklama i ograničenja. Umesto toga može da prenese tvoje plejliste:

1. Na Spotify nalogu, u delu Privacy, zatraži „Account data“. ZIP stiže mejlom.
2. U MediaCore-u izaberi Podešavanja → Uvezi sa Spotify-ja, pa taj fajl. Rade i CSV iz drugih alata i TXT sa redovima „Izvođač - Pesma“.
3. Izaberi plejliste. Aplikacija traži iste pesme na YouTube Music-u i pravi plejliste u biblioteci. Pesme koje ne nađe sa sigurnošću navodi posebno.

Iz ZIP-a se čitaju samo plejliste i sačuvane pesme, i to na telefonu.

### Servisi

Kad je otvoren plejer, LRCLIB dobija naziv i izvođača pesme, da bi se prikazao tekst (može da se isključi). SponsorBlock dobija samo prva četiri znaka heša, pa ne zna koji se video pušta. Podaci SponsorBlock-a su pod licencom CC BY-NC-SA 4.0, https://sponsor.ajay.app .

Dostupnost sadržaja zavisi od izvora. Zaštićen (DRM) sadržaj nije podržan i aplikacija ne zaobilazi provere izvora. Preuzimaj samo sadržaj za koji imaš dozvolu.

## Izrada

JDK 17 ili 21, SDK 35. `./gradlew :provider:test testDebugUnitTest assembleDebug` (Windows: `gradlew.bat`). Provera sa pravim izvorima: `./gradlew :provider:test -Plive`.

| Fajl | Uloga |
| --- | --- |
| `src/Hub.kt`, `Catalog.java` | stanje i Room baza |
| `src/Downloads.kt`, `Mux.kt`, `Convert.kt` | red preuzimanja, spajanje i MP3 |
| `src/Streams.kt`, `Playback.kt` | adrese strimova i servis za reprodukciju |
| `src/OnlineAudio.kt`, `SongBuffer.kt`, `SongRanges.kt`, `NetworkPlayback.kt` | bafer, keš i nastavak posle prekida mreže |
| `src/Waveform.kt`, `Spectrum.kt`, `WaveControls.kt` | talas u plejeru |
| `src/Smart.kt`, `Studio.kt`, `Artists.kt`, `QuickSave.kt` | pametne liste, statistika, izvođači i brzo preuzimanje |
| `provider/.../Pipes.java`, `Fetch.java` | izvori i preuzimanje u delovima |
| `src/Pick.kt`, `Follow.kt` | izbor više stavki i praćenje |
| `src/Words.kt`, `Import.kt` | tekst, titlovi, preskakanje, uređivanje i uvoz lista |
| `src/Design.kt`, `Mood.kt` | teme, font i boja omota |
| `src/Leveler.kt`, `Updates.kt` | ujednačena jačina i ažuriranje |
| `src/Bulk.kt`, `Main.kt`, `Screens.kt`, `Shelf.kt`, `Search.kt`, `Player.kt`, `Sheets.kt` | interfejs |

### Izdanje

Tag `v1.2.3` pokreće `.github/workflows/release.yml`, koji testira, proverava plejer na emulatoru, gradi i objavljuje APK. Kada provera ne prođe, izdanje se ne objavljuje. Za potpisano izdanje dodaj u Settings → Secrets and variables → Actions: `MEDIACORE_KEYSTORE_BASE64`, `MEDIACORE_STORE_PASSWORD`, `MEDIACORE_KEY_ALIAS` i `MEDIACORE_KEY_PASSWORD`. Privatni ključ nikada ne ide u repozitorijum. Čuvaj ga na još jednom mestu: bez njega nova verzija ne može da se instalira preko postojeće.

Aplikacija jednom dnevno, ili na zahtev, proverava poslednje izdanje na GitHub-u. To može da se isključi u Podešavanjima. Pre instalacije se proveravaju paket, verzija i sertifikat. Test izdanje (`-test`) nema ovu proveru.

## Licence

MediaCore je dostupan pod GNU GPL v3 (LICENSE). Komponente zadržavaju svoje licence. NewPipeExtractor v0.27.2 je rad TeamNewPipe i saradnika, GPL v3 ili novija, https://github.com/TeamNewPipe/NewPipeExtractor/tree/v0.27.2 . MediaCore nije zvanična aplikacija projekta NewPipe. Jump3r 1.0.5 (The L.A.M.E. project i Sciss) je neizmenjena biblioteka pod LGPL 2.1 ili novijom. Izvor i licenca su u licenses. Možeš zameniti libs/jump3r.jar kompatibilnom bibliotekom i ponovo izgraditi aplikaciju. Izmene i obrnuti inženjering za proveru izmena su dozvoljeni u skladu sa LGPL.
