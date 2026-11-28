# Gridline

An offline Android app for daily drawing practice, set up like a language course:
a path of short lessons (lines → circles → ellipses → vanishing points → boxes),
each exercise demoed on loop before you draw it, three honest scores per attempt,
and a one-tap exporter that turns a day's practice into a vertical Short. Built for the Wacom MovinkPad
(Android 14/15) and the Pro Pen 3, but works on any Android 10+ device with a pen.

No account, no network permission, no ads, no analytics. Everything stays on the device.

## Install on the tablet (no PC)

1. On the MovinkPad, open this repo in the browser and download
   [`release/gridline.apk`](release/gridline.apk) (tap the file, then "Download raw").
2. Open the downloaded file. Android will ask to allow installs from your browser:
   **Settings → Allow from this source**, then go back and tap **Install**.
3. Updating later: install the new APK over the old one. Your history and sketch stay
   (every build is signed with the same key, `keystore/gridline-sideload.jks`).

## Course (Learn tab)

Five units, 15 lessons, unlocked in order. Each lesson is 3–6 exercises:

- **The demo loops until your pen touches the screen.** Lines and circles get two
  "ghost" passes (a hollow pen tip, no ink) and then the real stroke; boxes are drawn
  edge by edge along their construction rays. *Watch again* brings it back.
- **Every attempt is scored 0–100 on three things** (lines: straight / angle / ends,
  circles: round / size / closed, …) and the average decides the result:
  85+ **clean**, 70+ **close** (counts), below that **not quite**: you lose a heart and
  the exercise comes back at the end of the lesson. Five hearts per lesson.
- After each attempt the correct answer shows in green on top of your stroke.
- Finishing a lesson gives XP, stars (by accuracy) and counts toward the streak and the
  30 XP daily goal at the top of the home screen.

Every attempt (raw pen samples with timestamps and pressure, plus the targets) is saved
as JSON in app storage under `files/sessions/`, so you can make a Short from it later.

## Make a Short

On the lesson-complete screen (or **Practice → make a short**), Gridline builds a
~43-second vertical video (1080×1920, 60 fps, H.264 + AAC) from that day's attempts:

1. **hook**: your worst circle, "me trying to / draw a circle"
2. "so i started / practising"
3. per exercise, 3–4 attempts in order: the first, a bad one, a good one, the best
4. **finale**: your best circle with a star burst
5. end card: "still learning / what should i practise next?"

Strokes are redrawn as vectors from the recorded samples at their real speed (sped up
to finish half-way through each slot), so they're crisp and nothing covers them. Every
number on screen comes from the same scoring functions the lessons use. Notes like
"so straight. 24px short tho" or "it curled in" are written from the measurements, and
you can edit them. In the editor you can drag clips to reorder, swap or remove them,
edit titles and notes, turn music off, and preview live before exporting. The video goes
to `Movies/Gridline/` and the share sheet opens.

Cuts land on the beat of the bundled track, "lofi chill" by mondamusic
(`assets/music/lofi.mp3`, 87 BPM). The video starts on the downbeat where the groove
drops in (22.1 s into the song); `assets/music/lofi_beats.json` holds that start point and
a beat grid fitted to the track's onsets (98.7% of beats within 12 ms). The sound effects
are synthesised in the app. The soundtrack is normalised to about −14 LUFS with a −1.5 dB
peak limit. Font: Gaegu (SIL Open Font License, subset to Latin), in `assets/fonts`.

Before posting, check the music's licence terms on the site you got it from, and note
that platforms sometimes flag stock tracks with copyright claims.

Sample (rendered from a synthetic test session): [`docs/sample-short.mp4`](docs/sample-short.mp4)

## Practice tab (free drills)

**Daily warm-up.** Lines → ellipses → 2-point boxes in one go (about 10 minutes on Normal).

**Lines.** Two target points. Connect them in one stroke. After each stroke you get:
- *Wobble*: shake around a smooth path (mm). Slow, careful strokes wobble.
- *Bow*: how much the line curves (mm). Usually the wrist or elbow pivoting.
- *Ends*: how far you missed the points. *Angle*: direction error.
- Stroke time, because speed and wobble are related.

The ideal line stays on screen in green next to your stroke until the next one.

**Ellipses.** A target ellipse shown as axes, a box, or a faint trace (tap *Guide*).
Draw it in one stroke; extra laps are fine. The app fits a real ellipse to your stroke
and reports shape error (evenness), size, ratio (roundness), tilt of the long axis,
center offset, and whether you closed the loop.

**Boxes · 2-point.** A horizon, two vanishing points (often off the screen, like in
real drawings), the front vertical edge and the start of both top edges. Draw the rest.
Press *Check* and:
- every edge you drew is extended across the page, colored by which vanishing
  point it belongs to, so you can see where it actually goes;
- a dashed green line shows where that edge should have gone (same start, same length);
- each edge gets its angle error in degrees (green < 1.5°, amber < 4°, red above);
- the summary says whether lines *converge too fast* (they'd hit the horizon before
  the VP), are *too parallel* (past it) or *point away*, which is the actual cause of
  boxes that look warped.

Guides: *Rays* (construction rays shown), *Horizon* (just the horizon and VP markers),
*Stubs only* (nothing but the given edges, for when you're ready).

**Boxes · 1-point.** Same idea with a given front face and one vanishing point.

**Boxes · free.** Draw any box with nothing given. Edges are grouped by direction and
each group is checked against its own best-fit vanishing point, so it tells you whether
your box is consistent with itself. Needs 3+ lines per direction (any two lines meet
somewhere, so two can't be wrong).

**Sketch.** Pressure-sensitive pen, eraser, 5 colors (including a light grey for
construction lines), size slider, 150 steps of undo/redo, pinch to zoom and drag to
pan with fingers, 1-point and 2-point perspective guides with draggable vanishing
points, and Save PNG to `Pictures/Gridline`. The page autosaves when you leave.

**History.** Every finished session is logged with its averages. Trend lines show
the main number for each drill over your last 20 sessions. The home screen shows
today's sessions, minutes, and how many days in a row you've practised.

Drills never smooth, straighten or snap your strokes. What you draw is what gets scored.

## Pen

| | Sketch | Drills |
|---|---|---|
| Pen tip | draw | draw |
| First side button (usually nearer the tip) | hold while drawing = erase | undo / discard last |
| Second side button | press = undo | Check / Next box |
| Fingers | pan, pinch zoom, drag VP handles | ignored |

- *Settings → Swap pen side buttons* if they feel backwards.
- If a side button opens a Wacom or system menu instead, the tablet has an action
  assigned to it. Set that button back to its default in the tablet's pen settings
  (Wacom Center, or Settings → pen). Android only passes the button to apps when
  nothing else has claimed it. I couldn't test this on a real MovinkPad, so treat the
  button mapping as the least certain part of the app.
- The third button on the Pro Pen 3 isn't used.
- *Pen only* (on by default) is the palm rejection: only the pen draws. Turn it off
  if you want to draw with a finger.
- *Ink prediction* uses Android 14's motion predictor to draw a short estimated tail
  ahead of the pen to hide lag. It's display-only and never scored.

## Build it yourself

Requirements: JDK 17+, Android SDK with platform 35.

```sh
./gradlew test assembleRelease
# APK: app/build/outputs/apk/release/app-release.apk

# Optional: render a sample Short + app screenshots on the JVM (no device needed)
./gradlew testDebugUnitTest --tests '*ShortRenderTest*' --tests '*ScreensTest*' -Dgridline.render=/tmp/out
```

The app has no third-party dependencies, just the Android framework and Kotlin's
standard library (exports run on a plain background thread, not coroutines, for that
reason). JUnit and Robolectric are test-only.

## Code map

```
app/src/main/java/com/gridline/app/
  score/                 0–100 scoring (Scoring.kt), notes, attempt model, session JSON
  course/                units, lessons, exercise generator, progress/XP
  lesson/LessonCanvas    lesson drawing surface + looping demo
  video/                 highlight picker + beat timeline, frame renderer, audio mix
                         (SFX, LUFS, limiter), MediaCodec/MediaMuxer exporter, preview
  LessonActivity, ShortEditorActivity
  geom/Geometry.kt       line fit, wobble/bow split, ellipse fit (Fitzgibbon / Halir-Flusser),
                         least-squares vanishing point, direction clustering
  ink/                   stroke storage, pressure rendering, motion prediction
  drill/                 LineDrill, EllipseDrill, BoxDrill, DrillView (raw pen input)
  sketch/                SketchView (canvas, undo, zoom), PerspectiveGuide
  ui/                    history log, prefs, small view helpers
  MainActivity, DrillActivity, SketchActivity, HistoryActivity
```

## Known limits

- Rotating the screen mid-drill starts a new target (finished reps are kept).
- Sketch undo history is lost when you leave the sketch screen; the page itself is kept.
- Measurements in mm come from the screen DPI the tablet reports, so expect them to be
  close, not lab-exact. They're consistent from day to day, which is what matters for
  tracking progress.
