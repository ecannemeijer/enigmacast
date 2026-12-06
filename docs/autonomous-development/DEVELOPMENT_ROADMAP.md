# Roadmap

Volgorde: hoge gebruikswaarde, laag risico, geen tweede bouw van iets dat al werkt.

## Nu op de branch

1. Wind-downrij en dubbelprogramma. Klaar, commit `a0703da`.
2. Still watching. Klaar, commit `b95d4b1`. 1579 unit tests groen.

## Direct daarna

3. Filminfo-regel als de titel niet vóór de afbouwtijd eindigt. Zelfde `EveningFit`-berekening. Alleen zichtbaar als de instelling aan staat. Geen nieuw scherm.
4. Slaaptimer als tweede klok voor diezelfde rij (idee 4), pas als 3 goed voelt. Niet allebei tegelijk een tweede rij geven: één rij, de vroegste van de twee klokken.

## Daarna, als er tijd is

5. Conflict tussen herinneringen of opnames (idee 6).
6. Stille uren voor AutoSwitch (idee 8).
7. Lokaal kijkdagboek (idee 7), pas met een duidelijke plek in My Items.
8. Leeftijdsgrens (idee 5) alleen met een expliciete PIN-stap. Niet stil filters aanzetten.

## Niet doen zonder aparte toestemming

- Minify of releasesigning aanzetten.
- Torrent uit de hoofd-APK trekken (staat als plan in `docs/addons-plan.md`, dat is een architectuurwijziging).
- Hotelgedrag versmallen of verruimen.
- Iets naar een betaalde API sturen dat nu lokaal blijft.
- Push of merge naar `feature/carousel` of `main`.

## Definitie van klaar voor een volgende feature

- Unit test op de pure regel.
- Standaard uit, of aantoonbaar hetzelfde gedrag als daarvoor.
- Strings in en, nl, de, fr, it, tr en pl.
- `testDebugUnitTest` voor de nieuwe test, en de suite als de wijziging buiten `domain` komt.
- Eigen commit. Geen untracked scratch mee.
