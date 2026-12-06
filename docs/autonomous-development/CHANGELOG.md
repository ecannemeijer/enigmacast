# Changelog autonome ontwikkeling

Branch `feature/enigmacast-autonomous-innovation`. Versienummer van de app is niet verhoogd (nog geen sideload-release).

## 2026-12-06

### Wind-down op Home (`a0703da`)

Settings › Guide & Home › Afbouwtijd. Uit is de standaard, ook voor bestaande installaties.

Staat de klok aan (21:00 tot 01:00), dan krijgen Films en Series een rij met programma's die vóór dat tijdstip eindigen. De rij staat onder Vanavond. Elke kaart toont hoeveel minuten er over zijn. Onder de titel staat één dubbelprogramma: twee titels achter elkaar, hoogstens 75 minuten uit elkaar, allebei binnen het venster. Twee afleveringen van dezelfde serie mogen; dezelfde film op een andere zender niet.

De rij verschijnt alleen in de 12 uur vóór de klok. Na de klok, en de ochtend erna, blijft Home zoals het was.

Op de filminfo van Home staat een regel als die titel ná de klok eindigt. Exact op de klok telt nog als op tijd. IPTV- en torrentpagina's krijgen die regel niet.

### Still watching (`b95d4b1`)

Settings › Playback › Still watching. Uit is de standaard.

Na 90 minuten, 2, 3 of 4 uur afspelen zonder toets vraagt de app of er nog iemand kijkt. "Nog aan het kijken" laat alles doorlopen. "Sluiten" stopt het afspelen en verlaat de app via dezelfde route als de slaaptimer. Back betekent doorgaan. Hotelmodus stelt de vraag niet. De vraag stopt de stream niet vanzelf.
