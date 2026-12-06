# Changelog autonome ontwikkeling

Branch `feature/enigmacast-autonomous-innovation`. Versienummer van de app is niet verhoogd (nog geen sideload-release).

## 2026-12-06

### Leeftijdsgrens per profiel (`24bd2ce`)

Op het profiel, standaard uit. De grens gebruikt de TMDB-keuring die de titel al heeft en de pincode die het profiel al heeft. Titels blijven in de lijsten. Kijken op Home, en afspelen van een IPTV- of torrenttitel met die keuring, toont eerst de bestaande PIN-stap. Zonder pincode wordt er niets geblokkeerd. Een onbekende keuring telt niet. Hotelmodus vraagt deze stap niet en de hotel-PIN blijft zoals die was. De pincode wissen zet de grens uit.

### Dubbelprogramma uit Verder kijken (`f368f1d`)

Onder dezelfde klok als de wind-downrij (afbouwtijd of een lopende slaaptimer). Twee onafgekezen titels uit Verder kijken waarvan de resterende tijd samen vóór de klok past. De regel staat op de wind-downrij als die er is, anders onder Vanavond of Nu. Er komt geen tweede rij. Staat de klok uit, dan verschijnt de regel niet. Het dubbelprogramma uit de gids blijft staan.

### Providerregel (`d88fe55`)

Onder elke provider, en op de statusregel: hoe oud de opgeslagen playlistverversing is (zojuist, minuten, uren, dagen). De laatste fout van die lading (HTTP, onbereikbaar, leeg, login, niet ingesteld) staat op de providerregel. Geen extra netwerkverzoek. Zonder opgeslagen tijdstip blijft de regel zoals die was.

### Gisteren om deze tijd (`5215c41`)

Boven de programmalijst van een IPTV-zender, alleen als de bestaande catch-up dat programma kan afspelen. OK gebruikt dezelfde archiefstart. Zonder archief verschijnt de regel niet.

### Audiotaal per serie (`b85774c`)

De taal die je op een aflevering kiest geldt voor de volgende aflevering van die serie, op dit toestel. Niets wordt gesynchroniseerd. Zolang er voor die serie niets is gekozen, blijft de audio zoals die was.

### Testbeeld (`72c9f10`)

Settings › Playback › Beeld › Testbeeld. De app tekent zelf kleurbalken (wit, geel, cyaan, groen, magenta, rood, blauw, zwart) en daaronder een grijstrap. Geen afbeelding en geen nieuwe dependency. Terug sluit het scherm.

### Grote OSD-tekst (`7b85717`, `80f3876`)

Settings › Appearance › OSD-tekst: Normaal of Groot. Standaard Normaal. De stap geldt voor de zenderbanner en de speler-OSD. De lettergrootte in Instellingen blijft zoals die was. Op deze Compose-versie telt `sp` de dichtheid en niet een losse fontScale, dus Groot verhoogt alleen de dichtheid binnen de OSD.

### Aanraakvolume (`6d71ec6`)

Settings › Playback › Geluid › Aanraakvolume. Standaard uit. Op een telefoon verandert een verticale veeg langs de rechterkant van het beeld het mediavolume. Op een televisie doet de schakelaar niets: de afstandsbediening blijft zoals die was.

### Bytes van deze kijkbeurt (`0554848`)

Streaminfo toont hoeveel bytes deze stream sinds de start heeft gelezen. Een nieuw adres begint opnieuw; dezelfde stream bij een herverbinding telt door. Het getal blijft op het toestel.

### Vaak om deze tijd (`79241c6`)

Uit het lokale kijkdagboek, per uur. Staat het dagboek uit, of is er nog geen kanaal dat op minstens twee dagen rond dit uur lang genoeg aanstond, dan verschijnt de regel niet. Niets verlaat het toestel.

### Wind-down op Home (`a0703da`)

Settings › Guide & Home › Afbouwtijd. Uit is de standaard, ook voor bestaande installaties.

Staat de klok aan (21:00 tot 01:00), dan krijgen Films en Series een rij met programma's die vóór dat tijdstip eindigen. De rij staat onder Vanavond. Elke kaart toont hoeveel minuten er over zijn. Onder de titel staat één dubbelprogramma: twee titels achter elkaar, hoogstens 75 minuten uit elkaar, allebei binnen het venster. Twee afleveringen van dezelfde serie mogen; dezelfde film op een andere zender niet.

De rij verschijnt alleen in de 12 uur vóór de klok. Na de klok, en de ochtend erna, blijft Home zoals het was.

Op de filminfo van Home staat een regel als die titel ná de klok eindigt. Exact op de klok telt nog als op tijd. IPTV- en torrentpagina's krijgen die regel niet.

### Slaaptimer als tweede klok

Een lopende slaaptimer van de app gebruikt dezelfde rij. Staat de afbouwtijd uit, dan is het einde van de timer de klok. Staan beide aan, dan geldt het vroegste tijdstip. Er komt geen tweede rij. Onder de titel staat dan dat de slaaptimer het afspelen stopt. Een timer die al voorbij is, of verder dan 12 uur weg, telt niet. De radiotimer blijft van de radio.

### Overlap bij plannen (`e98d020`)

Bij het inplannen van een opname of AutoSwitch verschijnt een extra regel als een andere opname of herinnering hetzelfde tijdvak raakt, of als een tweede transponder een extra tuner kan vragen. Er wordt niets automatisch geannuleerd.

### Kijkdagboek (`55c1ea6`, `0df50d7`)

Settings › Playback › Kijkdagboek. Standaard uit. Telt lokale kijktijd per zender en toont in My Items een weekoverzicht met uren en topzenders.

### Stille uren AutoSwitch (`a401887`)

Settings › Guide & Home: begin- en eindtijd. AutoSwitch zap't in dat venster niet; beide uit is uit.

### IPTV verbindingslimiet op OSD (`dba783a`)

Op live IPTV verschijnt een korte waarschuwing op het OSD als het account bijna op max_connections zit. De opname-dialoog blijft zoals die was.

### Zoekgeschiedenis (`5ae4237`)

De laatste acht zoekopdrachten staan boven het zoekveld.

### Slaaptimer volume (`6573c7d`, `0df50d7`)

In de laatste twee minuten van de app-slaaptimer zakt het mediavolume geleidelijk. Niet voor de radiotimer.

### Poster-rand Home (`d3608eb`)

Op Films/Series-hero: zachte horizontale rand uit de gemiddelde backdroptint (lokaal berekend).

### Still watching (`b95d4b1`)

Settings › Playback › Still watching. Uit is de standaard.

Na 90 minuten, 2, 3 of 4 uur afspelen zonder toets vraagt de app of er nog iemand kijkt. "Nog aan het kijken" laat alles doorlopen. "Sluiten" stopt het afspelen en verlaat de app via dezelfde route als de slaaptimer. Back betekent doorgaan. Hotelmodus stelt de vraag niet. De vraag stopt de stream niet vanzelf.
