# Technische audit

Datum: 2026-12-06. Oordeel van deze sessie, niet van de oudere branch `audit/2026-11-20`.

## Architectuur

De scheiding klopt en is de reden dat de nieuwe logica daar is blijven liggen.

- `domain` is pure Kotlin en heeft de unit tests. `EveningFit` en `PresencePolicy` zitten daar.
- `data` praat met OpenWebif, Room, Xtream, TMDB, DataStore en de Keystore.
- `playback.PlaybackOwner` is de enige die geluid claimt. Still watching leest een nieuwe `Hold`-stroom en verandert `current` niet, zodat `mayStart` hetzelfde blijft.
- UI is Compose, één activity, ViewModels met Hilt.
- Instellingen zijn één JSON-document in DataStore. Nieuwe velden hebben een default en worden door kotlinx.serialization weggelaten zolang ze de default zijn. Oude bestanden blijven geldig. Profielwissel kopieert alleen `ProfileScope`. Wind-down en Still watching zitten daar niet in: ze gelden voor het toestel, niet per kijker.

## Wat goed is

- Netwerk, Room en JSON horen buiten de main thread. Debug bouwt StrictMode (alleen log).
- Secrets gaan naar de Keystore. Manifest-URL's van torrents worden gemaskeerd.
- Focusregels, skins en speler zijn ver uitgewerkt. Er is geen spoor van `TODO`/`FIXME` in `app/src/main`.
- Een feature die uit staat (Cinema, slimme streamkeuze, en nu wind-down en Still watching) laat de oude paden met rust.

## Risico's die blijven

- `PlaybackOwner.claim` verhoogt een generatie. Elke zap of reconnect laat de stilte van Still watching opnieuw beginnen. Zie PERFORMANCE en PROGRESS.
- `stopCurrent` maakt de `Hold` leeg maar laat `current` staan. Dat is nodig zodat een gestopte stream niet blijft meetellen, zonder de bestaande startregels te wijzigen.
- De filminfo waarschuwt nog niet als een titel voorbij de afbouwtijd eindigt. De rij filtert wel.
- Compilerwaarschuwingen in `AutoFrameRate`, `TorrentViewModel` en `FallbackEpgSync` zijn niet van deze branch en niet opgelost.
- Release-minify staat uit (`isMinifyEnabled = false`) en release gebruikt de debug-signing. Dat stond er al. Niet gewijzigd: een signing-wijziging raakt bestaande installaties.

## Beveiliging

- Geen nieuwe netwerkbestemming, geen extra account, geen extra logging van URL's of pincodes.
- Still watching logt alleen `presence ask`, `presence stay` en `presence close`.
- De untracked bestanden `_website_work/` en `ec_bak2.py` zijn deploy-scripts met omgevingsvariabelen voor een wachtwoord. Ze zijn niet gecommit.

## Prestaties en levenscyclus

- Geen extra achtergrondtaak buiten een coroutine in `PresenceWatch` die, als de instelling aan staat, elke 15 s een vergelijking doet.
- Home herberekent de wind-downrij in de publish die er al was.
- `PresenceWatch` is een process-singleton, hetzelfde patroon als `AppSleepTimer`. De collector stopt niet bij het verlaten van het scherm; uit doet verder niets dan de instelling volgen.

## Regressies die zijn vermeden

- Standaard uit voor beide features.
- Geen wijziging aan zap, buffer, ondertitels, cinema of torrent-engine.
- Hotelmodus krijgt de kijkvraag niet.
- Sluiten gebruikt `AppViewModel.exit`, dezelfde stop als de slaaptimer.
