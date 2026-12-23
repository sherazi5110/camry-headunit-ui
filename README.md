# Camry HU

A custom home screen for a 2019 Toyota Camry Ascent Hybrid (Australia, right-hand drive) on a 12.3" 1920×720 Android 9 head unit.

It runs the Home, Hybrid energy and Car settings designs offline in a full-screen WebView. The original SPD apps (radio, Bluetooth, camera, A/C, CAN-bus settings) stay installed and keep working; this app only replaces the home screen and can be removed at any time.

## Get the APK

Every push to `main` builds the app on GitHub. Download `CamryHU.apk` from the **latest** release, or from the build's artifacts under **Actions**.

## Install (laptop on the head unit's hotspot)

```
adb connect 192.168.43.1:7575
adb install -r CamryHU.apk
adb shell cmd package set-home-activity com.camryhu.launcher/.MainActivity
```

Press Home to see it.

### Go back to the original home screen

```
adb shell cmd package set-home-activity com.spd.home/.FullscreenActivity
```

To remove the app completely: `adb uninstall com.camryhu.launcher`

## One-time setup on the head unit

Run these once after installing. Each one is optional, and each can be undone.

**Recommended first: let the app set itself up.** This one command lets the app turn on its own music access and side buttons, move other apps aside for the side buttons, and hide the stock top bar. You then don't need the other commands below.

```
adb shell pm grant com.camryhu.launcher android.permission.WRITE_SECURE_SETTINGS
```

**Location**, for the live map and GPS speed. The app also asks on first start.

```
adb shell pm grant com.camryhu.launcher android.permission.ACCESS_FINE_LOCATION
```

**Notification access**, for the music card (title, artist, cover, progress, controls) and Google Maps turn directions on the map.

```
adb shell cmd notification allow_listener com.camryhu.launcher/com.camryhu.launcher.MediaListener
```

**Music files**, so the Music page can list and play songs on the head unit and USB drives. The Music page also has an Allow button.

```
adb shell pm grant com.camryhu.launcher android.permission.READ_EXTERNAL_STORAGE
```

**Fixed side buttons** (Back, Home, Recent apps, All apps) on the right edge, in every app.

```
adb shell settings put secure enabled_accessibility_services com.camryhu.launcher/com.camryhu.launcher.NavRailService
adb shell settings put secure accessibility_enabled 1
```

To keep other apps from drawing under the side buttons (optional):

```
adb shell wm overscan 0,0,84,0
```

Undo with `adb shell wm overscan reset`. Remove the side buttons with `adb shell settings put secure enabled_accessibility_services ""`.

### Hide the stock top bar

In Side buttons, tick **Hide the stock top bar**. It then only appears when you swipe down from the top edge. Or from a computer:

```
adb shell settings put global policy_control immersive.full=*
```

Undo: `adb shell settings put global policy_control null`

### Turn off stock apps you don't use

The SPD apps are built into the head unit, so they can't be uninstalled, and the head unit's Settings hides them. In this app's **All apps**, hold an app and choose **Turn off this app**. It disappears and stops running; nothing is deleted. Turned-off apps stay at the end of All apps marked "(off)": tap one to turn it back on. Car data, sound, Bluetooth, cameras and system parts are protected and can't be turned off. This uses root; without root it shows the adb command (`adb shell pm disable-user --user 0 <package>`, undo with `adb shell pm enable <package>`).

### Head unit setup screen

Open it from Car settings → **Open head unit setup**, the **HU setup** icon, or by holding any side button. Besides the side buttons it has:

- **Always come back to this home screen**: some head unit apps open the old home screen themselves (for example on Back). The side buttons service notices and brings you back here.
- **Make this the default home screen** (root, or `adb shell cmd package set-home-activity com.camryhu.launcher/com.camryhu.launcher.MainActivity`)
- **Faster animations**: opening and closing apps takes half the time.
- **Lighter effects**: no blur, glow or blending on this home screen, which is easier on the head unit.
- **Turn off apps you don't use**

### Two notification panels, two Settings apps

The head unit maker added their own pull-down panel and their own Settings app, and left Android's in. Use the head unit's own ones: their Wi-Fi page is the one that connects. In this app:

- the **Quick panel** side button opens the head unit's panel (it swipes down from the top edge for you)
- All apps lists the head unit's Settings as **Settings** and Android's as **Android settings (advanced)**
- Wi-Fi and Settings shortcuts open the head unit's Settings

### Change the side buttons

Hold any side button, or open **Car settings → Side button settings** in this app, or the **Side buttons** icon in the head unit's app list. You can set:

- the side: left or right
- the size: small, medium or large
- the position: full height, or a short column at the top, middle or bottom
- which buttons show, and their order: Back, Home, Recent apps, All apps, Music, Quick panel
- **Move other apps aside** (on by default): other apps and this home screen get narrower so nothing sits under a full-height column. Needs the one-time setup command above, or root.
- **Hide the stock top bar**

## What is live

| On screen | Source |
|---|---|
| Speed, and road, tree and tyre movement | CAN speed when the CAN box sends it, otherwise GPS (worked out from position if the GPS gives no speed). Under the speed it says which one is used, or "no speed signal". Everything stops when the car stops. |
| Map | GPS position on CARTO/OpenStreetMap tiles. Needs internet (Wi-Fi or your phone's hotspot) the first time; every area shown is saved on the head unit (up to 300 MB) and works without internet after. If it can't load, the map says why. |
| Turn card and arrival time | Google Maps navigation notification |
| Music card and Music page | The head unit's own Music app and songs played from the Music page work straight away. Other apps (Musify, Bluetooth...) need notification access (the one-time setup turns it on). |
| Outside temperature, A/C setpoints, turn signals, EV badge, hybrid battery, range | CAN box via the head unit's car service. Hidden until the car sends them. |
| Hybrid energy arrows | CAN box energy-flow flags |
| Doors and trunk on Car settings | CAN box door status. Front doors are swapped for right-hand drive (driver = front right). |
| Door pop-up | Slides down at the top when a door, the boot or the bonnet opens, and goes away when everything is closed. Shows over other apps too while the side buttons are on. |
| Gear (P R N D) and drive mode (Eco / Normal / Sport) | CAN box codes. The app guesses what each code means; if it's wrong, open Car settings → Gear and drive mode, put the car in each gear and mode, and tap what the dashboard shows. The gear appears after the first shift. |
| A/C | Shows "Off" when the climate is off. |
| Range | Boxes that send tenths of a km are scaled down. |
| Google Maps on the map card | Tap "Google Maps" under the map, then "Choose widget". Android asks once to allow it. This shows Google Maps' own home-screen widget (Google decides what's in it). Needs Google Maps installed. "Map" switches back to the built-in map. |

| Speed limit sign | OpenStreetMap road data (free Overpass API) for the road you're on. The speed turns red when you're more than 2 km/h over. Downloads about 2 x 2 km squares as you drive and keeps them, so roads you've driven work without internet. Roads with no limit tagged in OpenStreetMap show no sign. |
| Odometer (Car settings → Driving) | The CAN box profile for this car doesn't send the odometer. Type the dashboard reading once; the head unit adds the distance driven (CAN speed, or GPS). Correct it any time. |
| Ambient lights (dock button, or Car settings → Head unit) | Bluetooth LE light kit used by the "AmbientLight" app. Tap Search, then the kit. It reconnects by itself after that. The same settings as the kit's own app: Switch Off/On/Auto, colour for all lights, zone 1 or zone 2 (15 colours plus any shade), brightness for All / zone 1 / zone 2, effects (single, breathe, gradient, strobe, automatic, rhythm), control mode (car and phone / phone only) and brightness zones (up and down / front and back). A picture of the interior shows the chosen colours glowing where the lights are. "Follow drive mode" turns them red in Sport and green in Eco. The kit talks to one app at a time: close the AmbientLight app first. |
| AI buddy Pip (dock robot button, or All apps) | A robot face with 35 moods: each has its own eyes, colour, movement, props, effects and sound. Pip drifts into moods by itself (attention, lonely, sleep and sick wait for a tap), reacts to the car's speed (pulling away, hard acceleration, hard braking, highway, over the limit, stopping) and talks in a pop-up bubble. When it asks for attention it keeps asking until you tap it or say hello; ignored, it pleads, then rants ("blah blah blah!") with boxing gloves, then sulks. It watches the fuel range: a word at 200 and 150 km, and at 100, 50 and 25 km a flashing FUEL! FUEL! alarm with emojis asking for a petrol station; it cheers when the tank is filled. Nothing repeats too soon: each mood has 2 to 3 movements, several sounds and many phrases (templates mixed from parts), picked from shuffled bags. Dance plays one of 14 dances (Robot, Disco, Moonwalk, Headbanging, Twist, Waltz, Breakdance...) and singing one of 11 styles (pop, lullaby, country, opera, rap, jazz scat, rock, chiptune, sea shanty, reggae, yodel), each with a freshly written tune and beat. Fast driving gets a reaction that depends on Pip's mood, the speed limit, rain and night (sporty, speedy, cheeky, worried or scared), repeated every 35 to 70 s while it stays fast. Pip also reads the car's CAN data: gear (drive, reverse, park), drive mode, EV mode, hybrid energy flow, hybrid battery, doors, boot and bonnet, blinkers (its eyes look that way) and hazards, lights, aircon and outside temperature, shown in a strip at the bottom left. Pip also pretends: driving (steering wheel), eating (burger, pizza, donut, ice cream, meat pie, cookie with crunching and swallowing), drinking (fizzy cola, milkshake, juice, with fizz, slurps and burps), needing a wee, drama queen (crown, spotlight, fan), teacher, spy and police (toy blaster, pew pew), chef, doctor, pilot, firefighter, astronaut, pirate, wizard, detective, and plays guitar, piano, drums, DJ decks, sax, violin or a mic. Listening is on by default; while the car's music plays Pip makes no sound and stops listening, so the music is never interrupted, and grooves along silently (dancing, singing into a mic, playing instruments). With the Robot voice, its laughs, giggles, sighs, gasps, groans, yawns, snores and little words ("ooh", "uh oh", "yay") are robotic sound clips made from its own eSpeak voice (37 clips in web/sounds, made by tools/robo_sounds.js); asleep, it shows "Zzzzzz" and snores robotically. "Your name" (or saying "call me Sam") sets what it calls you instead of driver. Tap the mic and talk to it (hello, fight, joke, fact, sing, dance, fuel, good night...). It speaks with its own robot voice, eSpeak (meSpeak.js, GNU GPL), offline, with pitch and speed following the mood; "Phone voice" switches to the head unit's text to speech. **Pip has a life:** five needs (energy, fun, company, hunger, comfort) that carry over between drives, a body clock, and a planner that picks what to do next from the time of day, its needs, the car, the weather and what it did lately. It naps, sleeps, watches TV, plays football, cards, hide and seek and video games, reads, works out, chats about the weather and its day, watches the rain, plays road-trip games while driving, and when it's down it can put on a song from the head unit's own music (it asks first; tap or say yes, say no to skip; a switch turns this off). Changes are smooth: it wakes up groggy, brushes its teeth and showers, washes its hands before eating, puts rubbish in the bin, cools down after sport, checks seatbelt and mirrors before setting off, and calms down before being happy again. **Showcase** (top left) opens a panel to try every mood, activity, routine, dance, singing style, sound and robot sound clip, see the needs, pretend the time, speed, fuel and car data (only while the panel is open), and run a demo tour for showing Pip to people. **Steering wheel button:** in HU setup, "Steering wheel button for Pip", tap Learn and press the voice or mic button on the wheel; then holding it (or pressing it, your choice) opens Pip and starts listening. It needs the side buttons service on (after updating the app, use "Restart side buttons" once). If the button never reaches Android as a key, press it normally and choose "Pip" when Android asks which voice app to use; "Pip" is also in the app list for head units that let you pick an app for a wheel button. **Body and world:** Pip is a little white robot (helmet with a screen face, ear pods, egg body, floating hands and shoes) that turns in 2.5D: three-quarter, side and back views, turning to the TV or easel, away when sulking, spinning when it dances, and "turn around" on request. Every mood has a pose and foot move; tap its tummy or a hand for a tickle or a high five. The sky behind it follows the time of day (morning sun and birds, noon clouds, evening sunset, night moon and shooting stars, rain when wet) over a glowing ground. It also has eyebrows, breathing, letter-shaped talking, touch zones (poke an eye, boop, head pat, stroke to purr), sneezes, fly chasing, juggling, bubbles to pop, painting, gardening, a magic trick, rock paper scissors, coin and dice, and special days (Christmas, New Year countdown, Halloween, Valentine's, Australia Day, its birthday). Showcase has switches for the body and the sky. **Touch and play:** swipe back and forth to tickle (it builds into a laughing fit), hold Pip to lift it, then throw it (it bounces, splats on walls and slides down) or shake it (it gets dizzy); it reacts afterwards and gets wary if thrown a lot. It wears outfits for its jobs (police uniform with badge and belt, detective trench coat, chef whites, doctor coat, pilot, firefighter, astronaut, pirate, spy suit, wizard robe, superhero cape, pyjamas, jumper on cold days...), hats sit on its helmet, and it holds things in its hands (mic, food, toothbrush, toy blaster, music player, guitar across its body, wand, book...), cooks (chops veggies with a knife, flips pancakes, serves) and listens to music with headphones. Physics is a tiny built-in helper, no library. Every activity now uses its body: football (dribbling, keepy-ups, a header, a goal into a net), juggling between its hands, painting at an easel with brush and palette, watering a pot plant, magic with wand and card, coin flips, dice, cards on a table, TV with popcorn and remote, a nap lying down under a blanket, puddle splashing under an umbrella, workouts, a piano, drum kit and DJ deck standing in front of it, food brought to its mouth, and a puppy to pat and play fetch with. Outfits follow the activity, special days (Santa at Christmas, a party top on its birthday, green and gold on Australia Day), the weather (raincoat, jumper, summer shirt), bedtime (pyjamas) and the weekend (casual Friday, hoodie Saturday, cardigan Sunday). Dances move arms, shoes, head and turns on the beat. |
| Free memory (Car settings → Head unit, or the apps screen) | Closes apps running in the background (root) and clears the system cache. Keeps the head unit's own parts, this launcher, the keyboard, what's playing and the navigation app while guiding. |
| Number plate | Car settings → Vehicle. "NT Outback" style (white, orange-red letters, N.T. OUTBACK AUSTRALIA) is the default; also Black and White. |

Not live yet: the switches on Car settings (they do not change the car yet).

## Themes

GR Sport (default): charcoal carbon-fibre look with red accents to match the GR Sport interior. The theme button on each page steps through GR Sport → Auto → Day → Night and remembers your choice.

## Dock buttons

| Button | Opens |
|---|---|
| Music | The Music page: songs on the head unit and USB drives (songs, albums, artists, folders, search, shuffle, repeat), plus controls for whatever other app is playing and shortcuts to Musify, Metrolist, NewPipe and Bluetooth |
| Phone | SPD Bluetooth phone |
| Two "your app" buttons | Tap to pick an app; hold to change it |
| Navigation | Google Maps, then Offline Maps |
| All apps | App drawer (first tile: Car data log) |

## Car data (step 2 groundwork)

On start the app subscribes, read-only, to the head unit's car data service (`com.spd.carinfo`). It never sends commands to the car. Every value received is:

- shown on **All apps → Car data log**,
- written to logcat with tag `CamryHU.Car` (`adb logcat -s CamryHU.Car`),
- passed to the pages as `Car.on(function (id, value) { ... })`.

Open doors, switch lights, change gear and note which codes change. That list is what wires live data into the designs.

## Change the designs

The design pages live in `design/*.dc.html`, with their images in `design/img/`. `tools/convert.py` turns them into `app/src/main/assets/www/`, and `web/runtime/dc-lite.js` runs them. GitHub runs the converter on every build. To preview on a computer:

```
python3 tools/convert.py
python3 -m http.server -d app/src/main/assets/www 8000
```

Then open http://localhost:8000/BlueHome.html.


## Car Buddy (neural-voice companion, native Android)

The **Car Buddy** app in the app list is a Kotlin companion that entertains on its own: attention calls, jokes, gossip, micro-stories, songs, dances and cute noises. A tiny local LLM (SmolLM2-135M via llama.cpp/JNI) writes fresh lines in batches in a separate short-lived process, and a neural Piper voice (sherpa-onnx) speaks them. Music ducks while it talks, and it goes quiet for navigation prompts and calls. Tap **Download voice + brain** once (about 125 MB), or copy the files with adb. See `companion/ANDROID.md`.

## companion/ (separate tiny voice companion)

`companion/companion.py` is a standalone Python companion for 512 MB devices: SmolLM2-135M writes jokes, gossip and stories in batches in a short-lived child process, Piper speaks them, a mood engine acts on its own, and it streams `EVENT:` lines for a 2D renderer. See `companion/README.md`.
