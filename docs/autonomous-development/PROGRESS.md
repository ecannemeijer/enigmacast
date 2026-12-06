# Voortgang

Bijgewerkt: 2026-12-06.

## Git

- Actieve branch: `feature/enigmacast-autonomous-innovation`
- Aangemaakt vanaf: `feature/carousel` (`d4a9c8a`)
- Laatste codecommit: `80f3876` — grote OSD-tekst wordt op deze Compose-versie echt groter
- `79241c6` — vaak om deze tijd, alleen uit het lokale dagboek
- `0554848` — bytes van deze kijkbeurt in streaminfo
- `6d71ec6` — aanraakvolume op een telefoon
- `7b85717` — OSD-tekst als eigen stap
- `72c9f10` — testbeeld in de app
- Documentatie van ideeën 13–17 zit in de commit die dit bestand bijwerkt. Daarna wijst een korte notitie naar die hash.
- Remote: niet gepusht. `feature/carousel` is niet gewijzigd.
- Ongemoeid gelaten (untracked): `_iptv_shots/`, `_website_work/`, `ec_bak2.py`, `tatus`.

## Afgerond

- Ideeën 1–4 en 6–17. Idee 5 is nog open.
- Volledige unit-testsuite: **1620** tests, 0 mislukt, 0 overgeslagen (`:app:testDebugUnitTest --offline`).

## Huidige werkzaamheden

- Geen.

## Openstaand

- Testbeeld (idee 13): gezien op `Television_1080p` (`emulator-5554`). Kleurbalken en grijstrap, screenshot in `_iptv_shots/test_pattern.png`.
- Grote OSD-tekst (idee 14): preview-activiteit, titel 53 px normaal en 75 px groot. Live banner op de emulator stond op de standaardgrootte.
- Aanraakvolume (idee 15): niet op de tv-emulator. Unit tests dekken de beslissing. Afstandsbediening ongewijzigd. Standaard uit.
- Kijkbytes (idee 16): streaminfo niet geopend op de emulator. Telling via unit test.
- Vaak om deze tijd (idee 17): dagboek stond uit, dus geen regel. Niet geforceerd met nepdata.
- Geen lint-rapport naast de unit tests.

## Bekende problemen

- Geen nieuwe buildfout. Bestaande compilerwaarschuwingen ongemoeid gelaten.
- Git-onderwerp van `5ae4237` noemt stille uren maar de commit bevat zoekgeschiedenis; `a401887` noemt de poster maar bevat stille uren. Inhoud in HEAD klopt; alleen de onderwerpen wisselen.
- OpenPLi-banner rekent zijn maat uit de schermbreedte in dp. Groot maakt die skin daardoor nauwelijks groter. De vaste `sp`-banners (standaard, glas, VOD) wel.

## Eerstvolgende taak

Idee 5: leeftijdsgrens per profiel op de TMDB-keuring, met de bestaande PIN. Niet stil filteren. De kijker moet de PIN-stap zien; titels niet stilletjes verbergen.
