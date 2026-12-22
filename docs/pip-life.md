# Pip's life: plan

Pip should feel alive, not random: it has a body clock, needs that rise and fall,
a daily routine, and it notices the world around it (time, weather, the car, music).
Random choice only picks *between sensible options*, never from everything.

## 1. Needs (saved, so they carry over between visits)

| Need | Goes down when | Goes up when |
|---|---|---|
| Energy | awake (faster when playing or excited), late at night | resting, napping, sleeping |
| Fun | nothing happens, long quiet periods | games, TV, music, dancing, being talked to |
| Social | nobody taps or talks to Pip | taps, voice, being answered |
| Hunger | slowly all day | eating, drinking |
| Comfort | hot cabin with aircon off, very hot or cold outside, rain at speed, hard braking | aircon on in heat, smooth driving, cosy rain while parked |

Each need is 0–100, saved in `localStorage` with a time stamp, and decays by
real time passed, so after a night away Pip wakes up hungry and rested.
Mood comes from the needs: low energy, tired; low fun, bored; low social, lonely
or attention; low hunger, wants a snack; low comfort, grumpy or worried.

## 2. Body clock (time of day)

| Time | Phase | Typical things |
|---|---|---|
| 05–08 | Waking | yawns, stretch, breakfast, "good morning", today's weather |
| 08–12 | Morning | lively: games, chats, sport, reading |
| 12–14 | Lunch | eats, drinks, chats |
| 14–16 | Afternoon slump | tired, nap, quiet time |
| 16–19 | Afternoon | games, music, TV |
| 19–22 | Evening | TV, cards, telling about its day, calm |
| 22–05 | Night | sleepy, sleeps; wakes if tapped or the car moves |

## 3. Routine planner

Every few minutes Pip finishes what it is doing and plans the next thing.
The planner scores every candidate activity:

    score = base weight
          × time-of-day fit
          × needs fit (e.g. low energy boosts rest, low fun boosts games)
          × context fit (driving, music, weather, heat, aircon, night)
          × freshness (recently done things score low, never twice in a row)

and picks one with weighted chance from the top scores. Between activities Pip
has "idle life": quiet time with blinking and looking around, little quirks,
an occasional short mood.

### Activities (scenes that last 30–120 s, with steps)

- **Rest / nap**: yawns, eyes droop, sleeps, snores softly, wakes stretched. Energy up.
- **Watch TV**: a TV appears with a flickering picture; Pip laughs, gasps, flips channels (click), says what's on.
- **Football**: a ball bounces, Pip heads and kicks it, "GOAL!" with crowd cheer.
- **Cards**: fan of cards, shuffle sound, deals, "Go fish!", wins or loses.
- **Hide and seek**: Pip counts "1, 2, 3...", hides off screen with only eyes peeking; tap to find it.
- **Reading**: book, page turns, says what the story is about.
- **Video game**: controller, chiptune, wins or loses a level.
- **Exercise / yoga**: stretches, jumping, counts reps.
- **Snack time**: existing eating and drinking scenes.
- **My day**: tells you about its day, built from real memory (what it did, how fast you drove, the weather, music it heard).
- **Weather chat**: uses the saved forecast: now, later today, tomorrow; heat, storms, UV.
- **Quiet time**: says nothing for a while, just blinks and looks around.
- **Music to cheer up**: when fun or happiness is low and no music is playing, Pip asks and then plays a random song from the songs on the head unit (the app's own music player). At most once an hour, never when a phone call or nav could be talking, can be turned off.
- Existing moods, roles and instruments still appear, chosen by the same planner.

### Context rules

- **Driving** (speed above 5): no sleeping, TV, cards or hide and seek. Instead: road-trip things (I spy, counting cars, road songs, looking at the scenery, sporty speed reactions). Night driving: watch for roos.
- **Music playing in the car**: Pip is silent and grooves (already built); the planner pauses.
- **Hot outside or aircon off in heat**: fans itself, asks for aircon; aircon on, relaxed.
- **Rain**: parked, cosy, watches rain; driving fast in rain, worried.
- **Night**: sleepy, quieter, shorter lines.
- **Ignored for a long time**: attention, then pleading, then rant, then sulk (already built).

## 4. Routines and smooth changes

Pip never jumps straight from one state to another. Real-life steps sit in between:

| Moment | What Pip does |
|---|---|
| Waking up | Lazy and groggy first ("five more minutes"), sometimes rolls over, big stretch. In the morning: brushes teeth, gargles, often a shower and a towel rub, then fresh. Breakfast follows. |
| Nap ends | Groggy, stretch, "I'm up!" |
| Bedtime | Yawns, brushes teeth, night cap on, "good night", sleeps (with the cap) |
| Eating | Washes hands at the sink (soap bubbles), eats, wrapper into the bin, mouth wiped |
| Drinking | Drinks, empty can into the recycling |
| Toilet | Hopping, relief, flush, then washes hands |
| After football or a workout | Puffed and sweaty, drinks water from a bottle, often a quick shower and towel |
| After TV, cards, a book, a game | Turns the TV off, packs the cards away, bookmark in, saves the game |
| Setting off after being parked | Seatbelt click, checks the mirrors, then "let's go" (wakes up groggy first if it was asleep) |
| Car moves during bedtime or morning routine | Stops it: "Oh! We're off already? I'll freshen up later!" |
| Big mood jumps | Angry to happy goes through "calming down... deep breath"; asleep to anything goes through groggy; wild to sleepy goes through "winding down"; sad to laughing goes through "perking up" |
| Sulking for 5 minutes | Gives up and finds something to do |

## 5. Showcase panel

A button on Pip's screen ("Showcase") opens a panel to try everything on demand,
also in the head unit app (not only the browser preview):

- **Moods**: every mood button.
- **Activities**: every life activity.
- **Roles and instruments**.
- **Dances and songs**: pick a specific dance or singing style.
- **Sounds**: every sound effect and every Mira clip.
- **Pretend car**: speed, fuel, gear, mode, EV, doors, blinkers, lights, aircon, temperature, rain, music (overrides the real car while the panel is open, back to real data when closed).
- **Needs**: shows the five needs as bars; buttons to make Pip tired, hungry, bored or lonely.
- **Demo tour**: plays a curated sequence of highlights, one every few seconds, to show people.

When the panel is closed Pip lives by its routine.

## 6. Memory and talk

Pip keeps a small diary (last 40 events: activities done, things that happened
in the car, top speed today, songs, weather) so "my day" and greetings refer
to real things ("This morning I played football, then you drove us at 110!").

## Review

- RAM: no new models; props are small SVGs; the diary and needs are a few KB.
- Safety: no new sounds while music plays; music only from local files, at most
  hourly, only when parked or cruising gently, and a setting turns it off.
- Not random: the planner uses time, needs, context and freshness; idle quiet
  time between scenes.
- Testable: the showcase panel triggers every part directly, and the demo tour
  shows it off.

## 7. More fun and more detail (round 3)

### Brainstorm

- Face detail: eyebrows that show feeling (cross, worried, surprised, cheeky), breathing, tiny eye darts
  while idle, slower and heavier blinks when tired, a squash-and-bounce when the face changes, mouth
  shapes that follow the letters being said.
- Touch: poking an eye makes it wince ("Ow!"), the mouth gives a boop giggle, patting the top gives
  happy closed eyes, stroking across the screen makes Pip purr. Repeated eye pokes make it cross.
- Little life moments: dozing off (eyes droop, head nods, jerks awake "I wasn't sleeping!"), a sneeze
  that builds up ("ah... ah... ACHOO!"), chasing a fly with its eyes and catching it.
- New activities: juggling, blowing bubbles you can tap to pop, painting a picture stroke by stroke,
  growing a plant (water it, it sprouts and flowers), a magic card trick.
- Games: rock paper scissors (tap or say rock / paper / scissors, Pip keeps the score), flip a coin,
  roll a dice.
- Special days: Christmas in December (Santa hat, snow, "Jingle bells, Pip all the way", "Christmas in
  the city: Santa in thongs"), New Year (fireworks, countdown at midnight), Halloween, Valentine's,
  Australia Day (snags on the barbie), and Pip's own birthday on the day it was first opened each year.
- Sky: at night a few twinkling stars and a moon behind Pip; gentle rain streaks when it rains.

### Chosen for now

All of the above. Kept light for the head unit: everything is CSS or small SVG, nothing new loads
unless used, no extra models.

## 8. Body, views and sky (round 4)

- Body style follows the owner's character sheet: white helmet with a navy screen, round ear pods, a small cap
  with a mood light, an egg body with a panel seam and chest light, stubby floating hands, floating shoes and a
  shadow. No arms or legs are drawn.
- Poses come from the mood (MOODPOSE), or from what Pip holds (TOOLPOSE); feet from MOODFEET.
- 2.5D turning: view(angle) moves each part around a rounded shape (screen and face slide and squash, ears and
  hands swing round, the far ones go behind). Moods have a facing (MOODTURN), idle glances, spins in dances,
  "turn around" shows every view.
- Sky by time of day with a glowing ground; rain turns it grey with streaks. Both the body and the sky can be
  switched off in Showcase (face-only is the old big face).
