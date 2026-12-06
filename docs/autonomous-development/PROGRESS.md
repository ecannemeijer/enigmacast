# Voortgang

Bijgewerkt: 2026-12-06.

## Git

- Actieve branch: `feature/enigmacast-autonomous-innovation`
- Aangemaakt vanaf: `feature/carousel` (`d4a9c8a`)
- Laatste commit op deze branch: `784e1e4` — voortgang na ideeën 5, 18, 19, 21 en 22
- `28f206f` — documentatie ideeën 5, 18, 19, 21 en 22
- `b85774c` — audiotaal per serie, alleen op dit toestel
- `5215c41` — gisteren om deze tijd op de gids, via de bestaande catch-up
- `d88fe55` — leeftijd van de laatste playlistverversing en de fout van die lading
- `f368f1d` — dubbelprogramma uit Verder kijken onder dezelfde klok
- `24bd2ce` — leeftijdsgrens per profiel met de bestaande PIN
- Remote: niet gepusht. `feature/carousel` is niet gewijzigd.
- Ongemoeid gelaten (untracked): `_iptv_shots/`, `_website_work/`, `ec_bak2.py`, `tatus`.

## Afgerond

- Ideeën 1–19 en 21–22. Idee 20 blijft later. Idee 23 is gedekt door 3 en 4.
- Volledige unit-testsuite: **1639** tests, 0 mislukt, 0 overgeslagen (`:app:testDebugUnitTest --offline`).

## Huidige werkzaamheden

- Geen.

## Openstaand

- Leeftijdsgrens (idee 5): op `Television_1080p` (`emulator-5554`) opent Profielen beheren het bestaande bewerkscherm. Bij Stella stond "Leeftijd: Uit" en de tekst dat films in de lijsten blijven. Dat profiel heeft nog geen PIN ("Pincode instellen"), dus de grens blijft uit tot er een PIN is. De PIN-stap bij afspelen is niet doorlopen: geen keuring boven de grens en geen PIN ingevoerd. Screenshot `_iptv_shots/profile_editor.png`. Niets opgeslagen.
- Dubbelprogramma uit Verder kijken (idee 18): de klok staat uit en er is geen Verder-kijken-lijst. De regel is niet geforceerd met nepdata.
- Providerregel (idee 19): Instellingen › IPTV toont de leeftijd alleen als er al een playliststempel is. Geen nieuwe verversing gestart.
- Gisteren om deze tijd (idee 21): de gidsrij heeft een zender met archief nodig. Niet afgespeeld op de emulator.
- Audiotaal (idee 22): geen aflevering afgespeeld. De keuze wordt pas bewaard als de kijker een audiospoor kiest.
- Geen lint-rapport naast de unit tests.

## Bekende problemen

- Geen nieuwe buildfout. Bestaande compilerwaarschuwingen ongemoeid gelaten.
- Git-onderwerp van `5ae4237` noemt stille uren maar de commit bevat zoekgeschiedenis; `a401887` noemt de poster maar bevat stille uren. Inhoud in HEAD klopt; alleen de onderwerpen wisselen.
- OpenPLi-banner rekent zijn maat uit de schermbreedte in dp. Groot maakt die skin daardoor nauwelijks groter. De vaste `sp`-banners (standaard, glas, VOD) wel.

## Eerstvolgende taak

Idee 24: favoriete live-zenders als eigen strip, los van de laatste acht. Daarna idee 25 (export van een gidsdag). Idee 20 blijft later.
