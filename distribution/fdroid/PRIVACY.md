# MediaCore 2.2.1 — privatnost i podaci

Verzija dokumenta od 26. decembra 2026. Odnosi se na javni kod oznake v2.2.1 i paket rs.mediacore.mobile.

## Šta ostaje na uređaju

Aplikacija radi bez registracije. Biblioteka, plejliste, omiljene stavke, podešavanja, pozicije, istorija pretrage i statistika čuvaju se lokalno. Korisnik bira fajlove i foldere kroz Android. Prikaz talasa koristi zvuk iz plejera i ne koristi mikrofon. Aplikacija nema ugrađene oglase ni zaseban servis za analitiku korišćenja.

Privatno slušanje pauzira novo lokalno beleženje istorije, pozicija i statistike i upis zvuka u keš. Raniji zapisi ostaju. Audio-keš ima ciljnu granicu od 500 MB. Android može obrisati keš i ranije. Omoti mogu ostati u posebnom kešu.

## Kada se podaci šalju

- Pretraga i puštanje sa interneta šalju upit, adresu ili identifikator sadržaja izabranom izvoru i njegovim serverima za isporuku. Izvori uključuju YouTube, YouTube Music, SoundCloud, Bandcamp, PeerTube, Sepia Search, Radio Browser, Apple pretragu podkasta, RSS izvore i radio-stanice. Serveri vide IP adresu i tehničke podatke zahteva. Omoti se učitavaju sa servera koji ih čuvaju.
- Automatsko traženje teksta je početno uključeno. Kada su podaci dostupni, LRCLIB može dobiti naziv pesme i izvođača, uključujući za lokalne snimke. Opcija se gasi u Podešavanjima. Opciono preskakanje delova videa šalje SponsorBlock-u prefiks heša identifikatora videa.
- Praćenje izvora može pokrenuti periodične provere i izabrana preuzimanja u pozadini. Isključi praćenje na stranici izvora kada više nije potrebno.
- Spotify arhiva se obrađuje na uređaju. Nazivi i izvođači se mogu slati radi pronalaženja odgovarajućih snimaka. Pri otvaranju podržanog Spotify linka aplikacija može kontaktirati Spotify oEmbed.
- Zvanična verzija podrazumevano proverava najnovije izdanje na GitHubu jednom dnevno. Automatska provera se isključuje u Podešavanjima. Ručni izbor ažuriranja pokreće preuzimanje APK-a. Android odlučuje o instalaciji.

Privatno slušanje ne zaustavlja ove zahteve. Spoljni servisi primenjuju sopstvena pravila čuvanja podataka.

## Izvoz, brisanje i kontakt

Kada izvezeš rezervnu kopiju ili listu, aplikacija zapisuje podatke na mesto koje izabereš, uključujući eventualno skladište u oblaku. Kopija može sadržati nazive i adrese medija i podatke biblioteke. Čuvaj je privatno. Deljenje prosleđuje izabrani sadržaj aplikaciji koju odabereš.

U Android podešavanjima aplikacije možeš obrisati keš ili sve lokalne podatke. Brisanje podataka uklanja i lokalnu biblioteku. Posebno ukloni izvezene kopije i medije iz javnih foldera ako ih više ne želiš. Na Androidu 9 preuzimanja u privatnom folderu aplikacije mogu nestati pri deinstalaciji.

Za pitanja koristi [stranicu projekta](https://github.com/vlada2djokic-rgb/MediaCore/issues). Prijave su javne. Ne objavljuj rezervne kopije, privatne adrese, tokene ili lične podatke.
