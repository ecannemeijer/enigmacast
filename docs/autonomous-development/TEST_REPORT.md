# Testrapport

Omgeving: Windows, `gradlew.bat --offline`, JDK van de bestaande projectsetup. De tv-emulator is gebruikt voor het profielscherm; zie Emulator.

## Baseline, vóór codewijzigingen

| Opdracht | Resultaat |
| --- | --- |
| `:app:assembleDebug --offline` | Geslaagd, exit 0, ongeveer 87 s |

## Na wind-down

| Opdracht | Resultaat |
| --- | --- |
| `:app:testDebugUnitTest --tests com.enigmacast.domain.films.EveningFitTest` | Eerst 1 fout: om 08:00 viel de volgende 00:30 nog binnen een horizon van 18 uur. Horizon naar 12 uur gezet. Daarna geslaagd (11 tests). |

Gedekt: uit en ongeldige waarden, klok vanavond en na middernacht, ochtend verbergt de rij, middag toont 23:00 nog, alleen programma's die op tijd eindigen, einde exact op de klok telt als op tijd en één seconde erna niet, dubbelprogramma kiest het betere nabije paar, twee afleveringen van één serie, uit voegt geen rij toe, de rij staat na Vanavond. Een uitstaande slaaptimer verandert de klok niet. Een lopende timer die eerder valt trekt de rij naar voren, ook als de afbouwtijd uit staat. Een latere timer laat de afbouwtijd staan. Een timer verder dan 12 uur telt niet.

## Na Still watching

| Opdracht | Resultaat |
| --- | --- |
| `PresencePolicyTest` + `EveningFitTest` | Geslaagd nadat een dubbele `private set` in `AppViewModel` was verwijderd. `processDebugResources` accepteerde de nieuwe strings in zeven talen. |

Gedekt in `PresencePolicyTest`: uit en ongeldige waarden, niets in afspelen, vraag precies op het venster, een toets tijdens afspelen zet de stilte terug, een toets van vóór het afspelen telt niet.

## Volledige unit-testsuite na Still watching

| Opdracht | Resultaat |
| --- | --- |
| `:app:testDebugUnitTest --offline` | 1579 tests, 0 mislukt, na Still watching |
| Zelfde suite na de filminfo-regel | 1580 tests, 0 mislukt, 0 overgeslagen |
| Zelfde suite na de slaaptimer als tweede klok | 1583 tests, 0 mislukt, 0 overgeslagen |
| Na ideeën 6–12 (overlap, dagboek, stille uren, OSD, zoeken, volume, poster) | 1598 tests, 0 mislukt, 0 overgeslagen |
| Na ideeën 13–17 (testbeeld, OSD-tekst, aanraakvolume, kijkbytes, vaak om deze tijd) | 1620 tests, 0 mislukt, 0 overgeslagen |
| Na ideeën 5, 18, 19, 21 en 22 | 1639 tests, 0 mislukt, 0 overgeslagen |

Nieuw gedekt: kleurbalken en grijstrap, OSD-tekststap (normaal blijft 1, groot is groter, onbekende waarden vallen terug), aanraakvolume (televisie en uit doen niets, rechts omhoog/omlaag wel, midden en een korte sleep niet), bytes optellen en formatteren en een nieuw adres dat opnieuw begint, vaak-om-deze-tijd (uit of leeg is niets, één avond telt niet, hetzelfde uur op twee dagen wel, een ander uur niet, dagtotalen zonder klok blijven verborgen).

Na ideeën 5, 18, 19, 21 en 22: leeftijdsgrens (uit en onbekend blokkeren niet, 12 blokkeert 16 en PG-13 wel en 12 niet, hotel en geen PIN vragen niet), Verder-kijken-dubbelprogramma (één titel of te lang is niets, het strakkere paar wint, twee afleveringen van één serie mogen, een afgekeken titel valt af), verversingsleeftijd (geen stempel, zojuist, minuten, uren, dagen), gisteren om deze tijd (het programma dat dat tijdstip dekt, overlap pakt de latere start, catch-up alleen binnen het bestaande archief), audiotaal (lege keuze kiest niets, een opgeslagen taal wel, de oudste serie valt af).

## Emulator

`Television_1080p` (`emulator-5554`), debug-APK geïnstalleerd.

- Leeftijdsgrens: profielkiezer "Wie kijkt er?" en daarna bewerken van Stella. De regel "Leeftijd: Uit" en de uitleg staan in het scherm. Geen PIN ingevoerd, niets opgeslagen. Screenshot `_iptv_shots/profile_editor.png`.
- Verder kijken, providerregel, gisteren-op-de-gids en audiotaal: niet op de emulator afgespeeld. Die schermen hebben een klok die aan staat, een playliststempel, een zender met archief, of een gekozen audiospoor. Geen nepdata toegevoegd.

- Testbeeld: geopend via Instellingen › Afspelen & streaming › Beeld › Testbeeld. Kleurbalken en grijstrap vullen het scherm. Screenshot `_iptv_shots/test_pattern.png` (map blijft untracked).
- Grote OSD-tekst: debug-activiteit `OsdPreviewActivity` met `largeOsd`. Titelhoogte 53 px bij Normaal en 75 px bij Groot. De live zenderbanner is op deze emulator gezien op de standaardgrootte; de instelling zelf staat standaard op Normaal.
- Aanraakvolume: niet op de tv-emulator uitgevoerd. De beslissing zit in de unit tests. D-pad en de afstandsbediening zijn niet aangepast.
- Kijkbytes: de regel staat in streaminfo. Die dialoog is op de emulator niet geopend; de telling is unit-getest.
- Vaak om deze tijd: het kijkdagboek stond uit (schakelaar uit bij Afspelen). De regel verscheen niet, zoals bedoeld. Geen gegevens verzonnen om hem toch te tonen.

## Nog niet gedaan

- Android Lint.
- Handmatige D-pad-check op een tv: afbouwtijd-dialoog, nieuwe rij, Still-watching-dialoog, Back, hotelmodus.
