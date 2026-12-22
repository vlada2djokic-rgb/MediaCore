# MediaCore 0.8.0 Beta

Android 9 ili noviji • rs.mediacore.mobile • Kotlin, Compose, Media3.
Ovo izdanje ima drugi identifikator i novi potpis. Prethodna aplikacija ostaje instalirana i njeni privatni podaci se ne prenose automatski.

## Prvi koraci

1. Na početnom ekranu pusti probnu melodiju Aurora. Dodir mini-plejera otvara komande. Dvostruki dodir leva ili desna polovina videa pomera za 10 s.
2. Dugme Uvezi otvara Android birač fajlova. Biblioteka → Skeniraj folder prolazi i kroz podfoldere, do 20.000 audio i video stavki po izboru. Telefonska dozvola se čuva samo za odabrane lokacije.
3. Pretraga filtrira lokalne naslove, izvođače, albume i žanrove. Za internet pritisni dugme servisa. Radio možeš pretražiti i bez pojma. Dodir naziva stanice ili epizode je čuva i pušta. RSS traži direktnu HTTPS adresu. Podržani su RSS item/enclosure audio izvori.
4. Iz YouTube aplikacije izaberi Podeli → MediaCore i pritisni Gledaj. Video se otvara kroz zvanični ugrađeni plejer kada vlasnik i servis dozvoljavaju. Alternativno nalepi link u Pretragu. Pretraga YouTube naslova bez sopstvenog YouTube Data API v3 ključa ide na zvanični servis. Opcioni ključ unosi se u Podešavanja za tu sesiju. SoundCloud, Bandcamp, YT Music i Spotify koriste spoljne linkove. Rezultati PeerTube vode na originalnu instancu.
5. Biblioteka → Plejlista bira aktivnu listu. Meni ••• dodaje pesmu. M3U sadrži reference, bez kopija muzike. Lokalne URI adrese rade samo uz pristup tim fajlovima. Ne deli listu koja sadrži privatne adrese. Red reprodukcije ima najviše 300 stavki pri pokretanju iz velike kolekcije. Strelicom se stavka pomera naviše.
6. Preuzeto koristi sistemski DownloadManager i direktne HTTPS fajlove. Otvori karticu posle završetka radi upisa u biblioteku. Wi-Fi opcija važi za nove zadatke. Ponovi kreće iz početka. Privatna preuzimanja se brišu deinstalacijom. Koristi sadržaj za koji imaš dozvolu.
7. Za lokalni fajl izaberi ••• → Sačuvaj kao MP3. Izaberi brzinu i odredište. Ne zatvaraj aplikaciju do kraja. Podržani su ulazi koje Android uspešno dekodira u mono ili stereo PCM 16-bit. Brzina zavisi od uzorkovanja. Ako konverzija ne uspe, ukloni nepotpun izlaz. Original ostaje neizmenjen.
8. Pokreni muziku pa otvori Audio Studio. Broj opsega zavisi od telefona. Režim vožnje ima veće tastere. Podesi ga dok je vozilo zaustavljeno. Android Auto integracija zahteva zasebnu proveru u vozilu i u skladu sa uslovima distribucije.
9. Za sopstveni kanal izdanja unesi adresu JSON dokumenta sa poljima versionCode (ceo broj) i url (HTTPS stranica izdanja na istom domenu). Provera je pri pokretanju jednom dnevno ili ručno. Nema unapred podešenog servera. Instalaciju potvrđuje korisnik. Ne koristi nepoznate izvore.

## Granice i provera

Beta nije testirana na fizičkom uređaju ili emulatoru. Proveriti uvoz i ponovno otvaranje, zaključan ekran, prekide pozivom, Bluetooth, video, PiP, Android Auto, preuzimanje, MP3 izvoz i mrežne servise. Aplikacija koristi lokalni SharedPreferences indeks. Nema Room migracije, NewPipeExtractor-a, uklanjanja YouTube reklama, YouTube preuzimanja, konverzije zaštićenih strimova, crossfade-a, sinhronizovanih tekstova, kompletnog upravljanja tagovima, ni svih planiranih tema i prevoda. Internet servisi primaju upit tek pri izboru izvora. Reprodukcija i automatska provera izdanja pristupaju odabranim adresama.

## Izrada

Android Studio, JDK 21, SDK 35. Gradle 8.10.2. Pokreni gradlew.bat assembleDebug na Windowsu ili ./gradlew assembleDebug na Linuxu. Za nepotpisani paket koristi assembleRelease. Kod je u src, resursi u res. Privatni ključ nije uključen. Lokalna izrada koristi sopstveni potpis.
MP3 koristi neizmenjen Jump3r 1.0.5 (Java port LAME, The L.A.M.E. project i Sciss, LGPL 2.1 ili novija). Licenca i odgovarajući izvorni kod biblioteke su u licenses. Možeš zameniti libs/jump3r.jar kompatibilnom izmenjenom bibliotekom i ponovo izgraditi aplikaciju. Za testiranje izmenjene biblioteke dozvoljeni su izmena i obrnuti inženjering u skladu sa LGPL.
