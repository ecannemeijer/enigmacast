# Inventaris EnigmaCast

Stand: branch `feature/carousel` @ `d4a9c8a`, versie 1.0.18 (156), plus de twee toevoegingen op `feature/enigmacast-autonomous-innovation`.

Bron: README, pakketstructuur en het volgen van Home, instellingen, speler en playback-owner. Dit is geen regel-voor-regel-lezing van alle ruim 900 Kotlin-bestanden. Waar de README en de code uit elkaar lopen, telt de code.

De app is één module (`app`), package `com.enigmacast`, Compose voor tv, Hilt, Room, Media3, OkHttp, WorkManager, DataStore, jlibtorrent. `minSdk` 28, `compileSdk`/`targetSdk` 37. Talen: en, nl, de, fr, it, tr, pl.

## Schermen en menu

Linker menu: Home, SAT-TV (Live, gids, films, series, radio), IPTV (live, gids, films, series), Torrent (alleen met een geldig manifest), Sport, Zoeken, My Items, Instellingen, Afsluiten. Profielavatar bovenaan. D-pad, focus en Back zijn een groot deel van de bestaande code.

Overige schermen: setup-wizard, verbinding, dashboard, live-speler met OSD, IPTV-speler, VOD-OSD, trailer, cinema-intro, radio, opnames, gids, zoeken, instellingen (veel subpagina's), signaalmeter, Oscam, OSD-diagnostiek, hotel-welkom, account, companion-koppeling, update-dialoog.

## Volledig aanwezig (niet opnieuw bouwen)

- Enigma2 own-tuner en follow-receiver, failover, streamtype normaal/transcoded/auto, quick start, EcZap-log.
- Kanaalbanner, zeven-plus skins (waaronder Lumen, Cinema Black, Arena, Starbridge, Glass Earth), picons, nummerinvoer, recente kanalen, equivalent kanaal, audio-boost per kanaal, live ondertitelkeuze per kanaal, teletekst, PiP, satelliet/IPTV-fallback.
- Gids, EPG-cache in Room, WorkManager, fallback via iptv-epg.org, catch-up, herinneringen (AutoSwitch, alleen op de voorgrond).
- Opnames op de ontvanger en op het toestel, serie-regels, My Items, voortgang.
- IPTV: meerdere providers, M3U en Xtream, categorieën, rij-EPG, VOD films en series, resume, watched, favorieten, volgende aflevering, Watch Next, downloads, accountverloop, verversinterval, headers, kanaalnummers.
- Home films en series via TMDB: hero, nu, vanavond, top, genres, later. Info, cast, vergelijkbare titels, trailers in de app (YouTube).
- Torrent: TMDB-browse, carousel of grid, Stremio-manifest, Torrentio en Torrentio Lite als keuze, slimme streamkeuze, jlibtorrent, lokale range-server.
- VOD-OSD met snelheid, ondertitelstijl, audiosync, HDMI-passthrough, FFmpeg-audio.
- Cinema Mode (uit tot de gebruiker hem aanzet).
- Profielen met PIN, sync-server op de ontvanger, instellingen-PIN, Keystore-secrets.
- Hotelmodus, WireGuard als experiment, companion-bridge, anonieme telemetry met schakelaar.
- Sport (football-data.org en PitchAPI), radio, Android TV-kanalen op het startscherm, in-app update.
- Slaaptimer van de app (sluit EnigmaCast) en van de ontvanger.

## Gedeeltelijk of met bekende grenzen

- AutoSwitch en toestel-opnames werken alleen terwijl de app (of de capture-service) draait.
- Stremio-addons leveren alleen streams, geen eigen catalogus.
- WireGuard en transcoding zijn in unit tests gebouwd, niet als tv-scenario in deze sessie bevestigd.
- DVB-bitmapondertitels vallen terug naar onder in beeld als de positie geen fractie van het beeld is.
- IPTV-rij zonder gids en zonder naammatch blijft leeg.
- Oscam kan niet worden gestart na Stop en bewerkt geen oscam.conf.
- Follow-receiver OSD-alpha hangt van de image af.
- Emulator speelt geen zware 4K HEVC Main10.
- Zoeken via `/api/epgsearch` ontbreekt op images zonder die route; kanalen en My Items blijven zoekbaar.

## Wat deze branch toevoegt

- Wind-downrij en één dubbelprogramma op Home. Zie CHANGELOG.
- Still watching tijdens lang afspelen zonder toets. Zie CHANGELOG.

## Wat er niet was

- Geen planner die een film aan een kloktijd koppelt waarop je wilt stoppen.
- Geen vraag of er nog iemand kijkt, om een achtergebleven tuner of IPTV-verbinding zichtbaar te maken.
- Geen leeftijdsfilter op TMDB-keuring, ondanks een `certification`-veld op de film.
- Geen lokaal kijkdagboek.
- Bij plannen: melding als opname/herinnering overlapt (geen auto-annulering).
- Kijkdagboek in My Items (instelbaar, standaard uit).
- Stille uren voor AutoSwitch; zoekgeschiedenis; IPTV OSD bij bijna-volle verbinding; volume-fade laatste 2 min slaaptimer; poster-rand op film-hero.
