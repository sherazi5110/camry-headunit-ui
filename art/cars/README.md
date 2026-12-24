# Car pictures

The app shows a 2019 Camry. These pictures are here for anyone who forks the project and
wants their own car on the screens. They are **not** built into the app.

- `*.jpg`: the original drawings (white cars, so you can colour them).
- `cut/`: each car cut out on a transparent background, upscaled so the lines stay sharp.
  Side views face right and top views face up, like the Camry's.

| Car | Rear | Side | Top |
|---|---|---|---|
| Corolla sedan | `corolla_rear.png` | `corolla_side.png` | |
| Corolla hatch | `hatch_rear.png` | | |
| Corolla (classic) | `corolla80_rear.png` | | |
| Corolla Cross | `ccross_rear.png` | | |
| Camry (classic) | `camry90_rear.png` | | |
| RAV4 | `rav4_rear.png`, `rav4b_rear.png` | `rav4_side.png` | |
| Yaris Cross | `yariscross_rear.png` | | |
| Kluger | `kluger_rear.png` | | |
| LandCruiser Prado (J250) | `prado_rear.png` | `prado_side.png` | `prado_top.png` |
| LandCruiser (300 Series) | | `lc300_side.png` | `lc300_top.png` |
| LandCruiser 70 | `lc70_rear.png` | | |
| HiLux (double cab) | `hilux_rear.png` | `hilux_side.png` | `hilux_top.png` |
| HiAce | `hiace_rear.png` | | |

## Putting your car in the app

1. **Home screen (rear view):** replace `design/img/user_rear_crop.png` with your rear view. In
   `design/BlueHome.dc.html`, find the number plate box (`left: 38.8%; top: 49.1%`) and the two
   `class="tread"` tyres, and move them to where your car's plate and tyres are (percent of the
   picture). `design/img/lights_rear_lit.png` holds the lit tail lights for night; make one the
   same size as your picture with only the lights, or delete those two `<img>` lines.
2. **Hybrid page (side view):** replace `design/img/user_side_crop.png`, and in
   `design/CarView.dc.html` set the picture's shape (`aspect-ratio`) and the two wheel positions.
   The wheels spin as separate pictures (`user_wheel_front.png`, `user_wheel_rear.png`): cut
   your wheels out as circles.
3. **Door pop-up (top view):** `design/img/top2_body.png` with each door as its own picture
   (`top2_door_*.png`). Positions are in `web/runtime/live.js` (`DOORS`) and
   `app/src/main/java/com/camryhu/launcher/DoorOverlay.java`.
4. Run `python3 tools/convert.py`, commit, and push. GitHub builds the APK.

To colour a car, paint the white body in any image editor (multiply or colour blend mode keeps
the shading).

`tools/car_art.py` makes the `cut/` pictures from the drawings (instructions at the top of the
file).
