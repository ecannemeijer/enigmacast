# Prestaties

Er is in deze sessie geen runtime-meting gedaan op een toestel of emulator. Geen claim over een snellere zenderwissel, minder geheugen of minder netwerk.

## Wat wel is gemeten

| Meting | Waarde | Betekenis |
| --- | --- | --- |
| Baseline `:app:assembleDebug --offline` | ongeveer 87 s, exit 0 | De boom compileerde vóór de eerste wijziging. |
| `:app:testDebugUnitTest` voor `EveningFitTest` na een warme build | ongeveer 22 s | Alleen de geraakte Kotlin- en testtaken. |

## Verwacht effect van de wijzigingen (niet gemeten)

- Wind-down herberekent rijen op de klok die Home al elke 30 s bijwerkt, over de films die toch al in het geheugen staan. Geen extra netwerk. Uit (de standaard) voegt geen rij toe.
- Het dubbelprogramma vergelijkt hoogstens 16 kandidaten.
- Still watching leest elke 15 s een paar longs als de instelling aan staat. Uit doet één settings-collectie en stelt geen vraag. Geen extra speler of socket.

## Niet aangepast

Bufferen, zap-tijden, Room-queries, Coil en de torrent-engine zijn niet gewijzigd.
