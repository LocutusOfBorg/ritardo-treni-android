# Changelog

## 0.59 (versionCode 59)

- Find stations by any part of their name, including Torino Lingotto when searching for Lingotto.

## 0.58 (versionCode 58)

- Use consistently sized action icons in the train details and map headers.
- Keep the full train number visible in the compact train details header.

## 0.57 (versionCode 57)

- Place the station-board colour legend in an info button beside departures/arrivals to save vertical space.
- Add a departures/arrivals colour legend distinguishing station progress, delay badges and final-destination arrival.
- Explain all map colours and solid/dashed route lines in a legend below the map.
- Add spacing between every train-map legend circle and its label.
- Draw railway routes as continuous paths with rounded joins to avoid seams between short segments.
- Keep train-map title and actions on one compact row, without the redundant "Map" suffix.
- Use compact white map popups with smaller text instead of the default grey bubbles.
- Monitor refresh and pull-to-refresh move all saved train dates to today together, preserving departure times and notifications.
- In the train map and its stop list, short press focuses the station; long press opens its departures/arrivals board. Selected list stops are highlighted on the map.

## 0.56 (versionCode 56)

- Retry railway routes when a profile snaps a station to a distant track.
- Correct the position of Bazzano (FER) station.

## 0.55 (versionCode 55)

- Update confidently matched station coordinates using OpenStreetMap railway data.

## 0.54 (versionCode 54)

- Use unique bundled station-code coordinates for all train maps, falling back to the operator when unavailable.

## 0.53 (versionCode 53)

- Use OpenRailRouting's any-track profile when its default profile cannot route a train line.
- Correct Manta station's coordinates.
- Correct the positions of stations on the Cuneo–Breil line so map routes follow the railway.
- Use known station coordinates for train-map stops without station codes, including Arenaways services through Busca.
- Search Arenaways trains by number and show their live route and delays.
- Add Arenaways trains found on the Cuneo–Savigliano route to its station boards, including Busca. Route search may not list every service.
- Keep the app's navigation and content above the on-screen keyboard in edge-to-edge layouts.

## 0.52 (versionCode 52)

- Browse stations with known coordinates on a clickable, clustered map.

## 0.51 (versionCode 51)

- Keep the travelled map line on the track when a detected non-stop station is offset from it.

## 0.50 (versionCode 50)

- Add missing ViaggiaTreno station names and codes to the offline catalogue; stations without verified coordinates are excluded from nearby results.
- Merge an old Italo recent entry with its uniquely matching station-backed entry.
- Show origin names for saved trains when the station is missing from the offline catalogue, including Ciriè.
- Keep the selected station for Italo trains when live details are unavailable, and identify missing intermediate stops.
- Show origin stations for recent and favourite trains to distinguish trains with the same number.
- Allow an Italo train missing from live search to be looked up on a selected station board.

- Add train-number search to the Trains tab.
- Show cancelled stops and confirmed cancelled route sections in red instead of green.
- Improve map route contrast, use lavender for upcoming trains and stops, and keep the train number visible in the map header.
- Move official sources and language selection to the bottom of the Info page.

## 0.49 (versionCode 49)

- Map: passed track stays green where a later route segment overlaps it.
- Stops with missing detections are marked passed when a later stop has a confirmed actual time.

## 0.48 (versionCode 48)

- Avoid deprecated system-bar setters on Android 15 and later while retaining edge-to-edge support on older versions.

## 0.47 (versionCode 47)

- Consume the scaffold's system insets in screen content to prevent duplicate inset padding.

## 0.46 (versionCode 46)

- Updated the official strike calendar link and in-app rail strike list for the ministry's new website.

## 0.45 (versionCode 45)

- Station board cards now use the same green and orange as the train route and map, with readable text.
- Station boards no longer present estimated times as actual arrivals or departures, or treat an Italo timetable estimate as a confirmed departure.

## 0.44 (versionCode 44)

- Station board: "Hide departed" now checks whether a train departed the displayed station, not just its origin.

## 0.43 (versionCode 43)

- Monitor: favourites from past days get a refresh button that moves them to today's date, keeping the departure time.

## 0.42 (versionCode 42)

- Android 15 edge-to-edge: the theme now uses Material 3 instead of the deprecated framework theme, so the app no longer relies on deprecated window colour APIs.

## 0.41 (versionCode 41)

- Map: the route is framed once, so the live position dot no longer resets the zoom and pan. The locate button recentres the map on the live dot.
- Monitor: stations are removed from the view, and each favourite shows its departure day.
- Favourites always show their own saved day. A favourite whose run is no longer available shows an error instead of another day's live data.

## 0.40 (versionCode 40)

- Trains cancelled only between two stations show a notice on the train page and the station board. The stops in the cancelled section are marked as cancelled, and the trains stay visible when "Nascondi cancellati" is on.
- Station board shows trains for the next five hours, not only the next hour.

## 0.39 (versionCode 39)

- Map: approximate legs without a rail track are drawn as dashed straight lines.
- Station board and train page now agree on cancelled trains, and "Nascondi cancellati" hides them.

## 0.38 (versionCode 38)

- Info: news links are clickable and open the full article online.
- Monitor: favourite trains no longer show the date; when the saved run has ended, the app follows the run closest to now.
- Map: the train number is shown above "Ultimo rilevamento".
- Map: tapping a station in the stop list opens its departure/arrival board, like tapping the dot.
- Map: rail detours that are much longer than the straight line are ignored, so the line colours follow the stops.

## 0.37 (versionCode 37)

- Info: official sources and a disclaimer that the app is not a government entity.
- Info: news now comes from the infomobilitaRSS feed, filtered to the last 30 days.
- Info: pull to refresh and a refresh button for news and strikes.
