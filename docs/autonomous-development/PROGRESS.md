# Voortgang

Bijgewerkt: 2026-12-06.

## Git

- Actieve branch: `feature/enigmacast-autonomous-innovation`
- Aangemaakt vanaf: `feature/carousel` (`d4a9c8a`)
- Laatste commit op deze branch: `c0462e5` — documentatie ideeën 6–12
- `0df50d7` — instellingen en teksten voor dagboek en slaapvolume
- `d3608eb` — poster-rand op film-hero
- `6573c7d` — volume fade slaaptimer
- `dba783a` — IPTV OSD verbindingslimiet
- `5ae4237` — zoekgeschiedenis (acht)
- `a401887` — stille uren AutoSwitch
- `55c1ea6` — kijkdagboek in My Items
- `e98d020` — overlap-melding bij plannen
- Remote: niet gepusht. `feature/carousel` is niet gewijzigd.
- Ongemoeid gelaten (untracked): `_iptv_shots/`, `_website_work/`, `ec_bak2.py`, `tatus`.

## Afgerond

- Ideeën 1–4 (wind-down, still watching, filminfo, slaaptimer-klok), idee 6 (overlap bij plannen), ideeën 7–12 in deze sessie.
- Volledige unit-testsuite: **1598** tests, 0 mislukt.

## Huidige werkzaamheden

- Geen.

## Openstaand

- Poster-rand (idee 12): debug-APK geïnstalleerd op `Television_1080p` (emulator-5554), app start (`MainActivity`). Geen film-hero met poster in deze emulator-setup, dus de rand visueel niet gecontroleerd; kleur-logica via unit test.
- Geen lint-rapport naast de unit tests.

## Bekende problemen

- Geen nieuwe buildfout. Bestaande compilerwaarschuwingen ongemoeid gelaten.
- Git-onderwerp van `5ae4237` noemt stille uren maar de commit bevat zoekgeschiedenis; `a401887` noemt de poster maar bevat stille uren. Inhoud in HEAD klopt; alleen de onderwerpen wisselen.

## Eerstvolgende taak

Idee 5: leeftijdsgrens per profiel op TMDB-keuring, met PIN. Geen stille filtering zonder PIN-stap.