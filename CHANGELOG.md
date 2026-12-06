# Changelog

## 0.34 (versionCode 35)

- Search: a one- or two-digit train number (for example 66) now runs the train search.

## 0.33 (versionCode 34)

- Code: the Info screen, the station board and the screen files are split into smaller classes. The app behaves as before.

## 0.32 (versionCode 33)

- Tickets: the "Buy ticket" station flow is removed. The Info tab still lists the Trenitalia, Italo and Trenord sites.

## 0.31 (versionCode 32)

- Tickets: the Stations tab has a "Buy ticket" button. Pick a departure station and a day; today's departures open the operator's booking site when tapped.
- Strikes: Info lists the active and upcoming rail strikes from the Ministry of Infrastructure calendar.

## 0.30 (versionCode 31)

- Tickets: a "Buy ticket" button on each train opens the booking site of its operator, and Info lists the Trenitalia, Italo and Trenord sites.

## 0.29.1 (versionCode 30)

- Notifications: the tracking notifications use the language chosen in the app, not the phone's language.

## 0.29 (versionCode 29)

- Notifications: a train that has arrived says "arrived" instead of "on time", and the notification shows the departing station.
- Map: tapping a station opens its arrivals and departures view.
- Map and list: the last detection says "arrived at" once the train has arrived.

## 0.28 (versionCode 28)

- Map: stops that ViaggiaTreno does not place are looked up by station name, so stations such as those between Torino Porta Susa and Ciriè appear on the map.

## 0.27 (versionCode 27)

- Info: the "Novità delle versioni" screen now lists the recent changes instead of the 0.22 notes.

## 0.26 (versionCode 26)

- Tracking: swiping a tracked train's notification away also stops tracking that train, so its bell turns off.
- Tracking: the bells update at once when a notification's Stop or swipe changes the list, without reopening the app.

## 0.25 (versionCode 25)

- Tracking: a bell on each train lets you add it to an ongoing notification, updated every 2 minutes, with Refresh and Stop buttons. Each tracked train has its own notification. It works with the app closed. Tracked trains are always favourites.
- Monitor: each card has a bell and a yellow star. Tapping the star removes the train at once.
- The favourite star is drawn the same way everywhere.

## 0.24 (versionCode 24)

- Train map: a locate button in the top-right corner shows your position as a blue dot. If location is off, it offers to open the settings.
- Phones without location hardware still work: the locate button and "Vicino a me" are hidden.

## 0.23 (versionCode 23)

- Train map: the green travelled line runs a little past a detected station that is not a stop, since the train has gone beyond it.
- Train map: stations the train passes without stopping are drawn as a hollow ring, with a note that they are not stops and when they were detected.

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
