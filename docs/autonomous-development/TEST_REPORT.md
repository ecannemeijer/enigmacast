# Testrapport

Omgeving: Windows, `gradlew.bat --offline`, JDK van de bestaande projectsetup. Geen emulator en geen adb-apparaat gebruikt in deze sessie. Geen screenshots van de tv-ui.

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

## Nog niet gedaan

- Android Lint.
- Handmatige D-pad-check op een tv: afbouwtijd-dialoog, nieuwe rij, Still-watching-dialoog, Back, hotelmodus.
