# Voortgang

Bijgewerkt: 2026-12-06.

## Git

- Actieve branch: `feature/enigmacast-autonomous-innovation`
- Aangemaakt vanaf: `feature/carousel` (`d4a9c8a`)
- Laatste commit op deze branch: `ed3171f` — filminfo zegt het als een titel na de afbouwtijd eindigt
- `68413b1` — documentatie
- `b95d4b1` — Still watching
- `a0703da` — wind-downrij op Home
- Remote: niet gepusht. `feature/carousel` is niet gewijzigd.
- Ongemoeid gelaten (untracked, niet van deze branch): `_iptv_shots/`, `_website_work/`, `ec_bak2.py`, `tatus`. Die bestanden horen niet in de app-commits. `_website_work` en `ec_bak2.py` bevatten deploy-scripts.

## Afgerond

- Git-check en branch aangemaakt en gecontroleerd.
- Baseline `:app:assembleDebug --offline` geslaagd vóór de eerste codewijziging (ongeveer 87 s, exit 0).
- Inventaris, audit, ideeën en roadmap in deze map.
- Wind-down op Home (Settings › Guide & Home). Standaard uit. Commit `a0703da`.
- Still watching (Settings › Playback). Standaard uit. Hotelmodus vraagt nooit. Commit `b95d4b1`.
- Filminfo-regel op Home. Commit `ed3171f`.
- Volledige unit-testsuite daarna: 1580 tests, 0 mislukt.

## Huidige werkzaamheden

- Geen. Deze sessie stopt na het vastleggen van de voortgang.

## Openstaand

- Geen runtime-meting op een tv of emulator in deze sessie (geen screenshot van de nieuwe rijen).
- Geen lint-rapport naast de unit tests.
- Slaaptimer nog niet gekoppeld aan de wind-downrij.

## Bekende problemen

- Geen nieuwe buildfout. Bestaande compilerwaarschuwingen (o.a. `AutoFrameRate.kt`, `FallbackEpgSync.kt`) stonden er al en zijn niet aangepakt.
- Still watching telt een nieuw `PlaybackOwner.claim` als een nieuw kijkmoment. Een automatische reconnect zet de stilte dus terug. Dat is bewust, zodat een haperende stream niet midden in een herstel om een antwoord vraagt.

## Eerstvolgende taak

Slaaptimer als tweede klok voor dezelfde wind-downrij: de vroegste van afbouwtijd en timer, geen tweede rij. Alleen als de timer loopt.
