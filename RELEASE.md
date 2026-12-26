## MediaCore 2.2.1

### Stabilnije slušanje onlajn

- Na netarifiranoj Wi-Fi vezi plejer pokušava da učita do **180 sekundi** muzike unapred. Na mobilnoj mreži i tarifiranom Wi-Fi-ju cilj je **90 sekundi**.
- Za početak reprodukcije plejer obično čeka 2,5 sekundi zvuka. Ako se bafer isprazni, nastavak kreće kada se učita oko 8 sekundi zvuka.
- Kada je trenutna pesma dovoljno učitana, plejer priprema oko 15 sekundi sledeće onlajn pesme u redu.
- Sva četiri prikaza talasa pokazuju dokle je pesma učitana. Boja teme označava odsvirani deo, svetlosiva učitani deo, a tamnosiva deo koji tek treba učitati.

Stvarna količina učitanog zvuka zavisi od veze, izvora i raspoložive memorije. Radio uživo, video, podkasti i lokalni fajlovi zadržavaju dosadašnje postavke.

### Keš i privatnost

Plejer čuva do 500 MB zvuka i prvo uklanja delove koji se najduže nisu koristili. Privatno slušanje isključuje upis zvuka u keš. Za pouzdano slušanje bez interneta koristi **Preuzimanja**.

### Nadogradnja

Za Android 9 i noviji preuzmi **MediaCore-2.2.1.apk** i instaliraj ga preko zvanične verzije 2.2.0. **Nemoj deinstalirati postojeću aplikaciju.** U Podešavanjima možeš da sačuvaš rezervnu kopiju biblioteke. Kopija ne sadrži same medijske fajlove.

Testna verzija sa oznakom `-test` ima zasebne podatke. Za prenos biblioteke iz testne verzije ili prelazak sa izdanja pre 1.2.0 pogledaj [uputstvo za instalaciju](https://github.com/vlada2djokic-rgb/MediaCore/blob/v2.2.1/README.md#instalacija).
