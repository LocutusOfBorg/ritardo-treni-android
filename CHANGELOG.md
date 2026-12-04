# Changelog

## 0.20 (versionCode 20)

- Rebuild of 0.16 for a new Play Console upload. No functional changes.

## 0.16 (versionCode 19)

- Partenze show "Expected departure" for trains not yet departed, and "Actual departure" once they have left. Arrivi use the same wording.
- Partenze show the expected and actual platform.
- Cards are green only for trains that have left, so trains not yet departed are no longer shown as green.
- Italo trains not yet departed are no longer shown as "In transit".

## 0.15 (versionCode 18)

- Arrivi and Monitor show "Arrived" with the delay for trains that have arrived, and "N min early" for trains arriving before time.

## 0.14 (versionCode 17)

- Stops show "Scheduled arrival/departure" with "Actual" for stops already passed, and "Expected" for upcoming ones.

## 0.13 (versionCode 16)

- Monitor shows the delay chip for trains that have already arrived, including on-time ones.

## 0.12 (versionCode 15)

- Partenze and Arrivi show "Train cancelled" for cancelled trains, as the train status already does.

## 0.11 (versionCode 14)

- Trains that have not departed yet show only the scheduled departure time, and "Actual departure: --" instead of a time.

## 0.10 (versionCode 13)

- Monitor no longer shows "In orario" for trains that have already arrived on time at their destination.

## 0.9 (versionCode 12)

- Train search lists every run of a number, so a train such as 2014 offers both Laveno Mombello Lago and Milano Centrale.
- Stops that ViaggiaTreno gives only theoretical times show the scheduled time instead of "--:--".

## 0.8 (versionCode 11)

- Trains that have not left their origin yet show "Not departed yet" instead of "In transit".
- The train name shows the full ViaggiaTreno name, such as "EC FR 9281" instead of "EC 9281".

## 0.7 (versionCode 10)

- Italo trains show the real delay of the origin station, and stops not yet reached are no longer shown as passed.

## 0.6 (versionCode 9)

- The changelog is shown in the Info tab.

## 0.5.2 (versionCode 7)

- Italo trains that the per-train lookup cannot find now show their actual and scheduled time at the station.
- Platform is shown when Italo provides one ("N/A" is hidden).

## 0.5.1 (versionCode 6)

- Italo trains that the per-train lookup cannot find (e.g. 9963, 9994) now show data from the station board: origin, destination, delay and whether the train has arrived. Previously they showed "treno Italo non trovato".
- Back from a train opened from Partenze/Arrivi returns to the same tab instead of always going to Partenze.

## 0.5 (versionCode 5)

- News section in the Info tab.
- Train search through the JSON API.
