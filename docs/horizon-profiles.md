# Horizon and obstruction profiles

AstroDroid stores each profile as points `(azimuth, altitude)`. Azimuth is in degrees from **true north**, increasing eastward (`0°` north, `90°` east, `180°` south, `270°` west). Altitude is in degrees above a level horizon. AstroDroid linearly interpolates between points, including across north. The active profile filters sky objects whose altitude falls below the local obstruction line.

## Capture and correction

Open **Horizon profile** from the toolbar or floating button. Choose a saved profile, edit its name or point list, and select **Save & use**. One point per line is `azimuth altitude`; whitespace, comma, or semicolon separators are accepted. Values may be decimal. Azimuths must be unique and between 0° and 360°; altitude must be −10° to 90°.

### Camera-guided capture

Choose **Capture with camera** and grant camera access. Center the finder crosshair on the local skyline, start capture, and slowly rotate clockwise or counterclockwise. AstroDroid takes overlapping still photos after the camera turns by a fraction of its estimated horizontal field of view. Blue marks on the bearing strip show each photo's approximate azimuth coverage; the sensor also records the camera's center bearing and altitude. Android camera metadata supplies sensor size/focal length for the field-of-view estimate when available; otherwise AstroDroid uses a broad estimate. If angular speed is too high, capture pauses and a left/right arrow points back toward the last covered sector so you can rescan it.

Press **Stitch & review** after covering the surroundings. AstroDroid projects each saved photo into a north-referenced equirectangular canvas using its recorded bearing, pointing altitude, and estimated camera field of view, then blends the overlapping pixels. The editor shows this stitched 360° image with the measured obstruction line on top. The line comes from the camera's filtered pointing samples while you keep the crosshair on the skyline; missing sectors remain sparse and should be checked in the plot and panorama. This is an approximate hand-held field guide, not a photogrammetric survey: the placement depends on the phone's compass, camera metadata, and your pointing, so overlap can look doubled and coverage gaps remain visible. The editor lets you rotate the line clockwise/counterclockwise by up to 30° and raise/lower it by up to 15° to correct compass, alignment, or capture tilt. Short shake is smoothed and repeated samples in each 5° sector are combined by their median; deliberate up/down aiming changes still change the measured altitude.

For a sensor-guided sweep, point the phone's top edge toward the skyline and use **Start 360° sweep** while slowly turning all the way around. The phone compass is adjusted to true north using the observer location and magnetic declination; tilt supplies the approximate altitude. Samples are binned at 5° and replaced as the heading settles. Check the plot and point list and correct any bad readings before saving. The manual list remains the precise source of truth; phone calibration, grip, and sensor accuracy can affect capture.

For a separate panorama estimate, stitch a full 2:1 equirectangular panorama with a camera app or other tool. Set the bearing at the left edge, then choose **Estimate from photo**. AstroDroid looks for bright-to-dark vertical edges at each 5° column. This can mistake clouds, foliage, or buildings for the skyline, and is not dependable in darkness. The estimate immediately appears in the plot and editable list for correction.

## Interchange formats

**Cartes du Ciel / SkyChart:** choose **Export text** and save the `.txt` file. It is UTF-8 ASCII-compatible text with comment lines starting with `#`, followed by sorted azimuth and altitude values in degrees. In SkyChart, select the observatory, open its Horizon settings, and load the text file as the local horizon.

**Stellarium:** choose **Export Stellarium landscape ZIP**. It contains `landscape.ini`, `horizon.txt`, and a short README. In Stellarium, install the ZIP through the landscape selector. The INI uses `type = polygonal`, `polygonal_horizon_list_mode = azDeg_altDeg`, and points `landscape.ini` to the same two-column text list. It deliberately omits a `[location]` block, so installing a horizon will not replace the observer's site coordinates.

Both formats share the same two-column azimuth/altitude representation. AstroDroid's **Import text** accepts a Cartes du Ciel or Stellarium polygonal horizon list; comment lines beginning with `#` are ignored. The Stellarium ZIP is an export package, while import expects the included `.txt`/horizon list itself.

## Format references

- [Cartes du Ciel observatory and horizon documentation](https://www.ap-i.net/skychart/en/documentation/observatory) describes text horizon records as azimuth/altitude degree pairs and also supports transparent equirectangular panorama images.
- [Stellarium landscape reference](https://stellarium.org/doc/25.0/classLandscape.html) describes the polygonal horizon list in `landscape.ini`.
- [Stellarium user guide](https://stellarium.org/guide/) documents the `polygonal_horizon_list_mode` values, including `azDeg_altDeg`, and landscape ZIP installation.
