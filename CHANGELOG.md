# Changelog

## 0.22 (versionCode 22)

- Italo: origin station, platforms and route shown for trains without a per-train feed; route stops drawn on the map, with passed stops from scheduled times.
- Italo: station names shown consistently.
- Partenze and Arrivi show da, per, expected and actual platform.
- Option to hide cancelled trains.
- EC FR, Frecce and Intercity Notte classified correctly.
- Refreshing quickly no longer shows "The coroutine scope left the composition".
- "Nascondi arrivati" on the Arrivi board and "Nascondi partiti" on the Partenze board.
- Train map follows the railway track (routing by OpenRailRouting, © OpenStreetMap contributors) and falls back to straight lines.
- "Vicino a me" lists the nearest stations, using the phone's location (asked only when tapped). Station coordinates are bundled offline.
- Train map shows your own position as a blue dot, updated live while the map is open and cleared as soon as location is switched off.
- Fixed the last detected station not matching its stop when the names differ by accent or apostrophe, so the passed stops and the green leg are drawn correctly.
- Train map has a favourite star in its header.
- Pull down to refresh on the station board, train detail, train map and monitor. The refresh button turns while a refresh runs.
- Long-press on a favourite train on the Trains tab asks before removing it.
- Train map shows the last detection time, and places a last detected station that is not in the stop list on its track, with the green leg running up to it.

## 0.21 (versionCode 21)

- First release.
