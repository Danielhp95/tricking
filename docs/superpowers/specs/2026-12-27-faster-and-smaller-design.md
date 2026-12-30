# Faster, smaller, and ready for other videos: design

2026-12-27 and 28. Built on the branch `3d`, on main since version 2.0. On the user's phone since that evening, as 1.9.1.
What came after that is in 1.9.2 and 2.0.

## What was asked

- A speed pass: faster, snappier.
- Then hardening, and simpler code where possible.
- The videos will be changed later: the code has to allow for that.
- A smaller app. Most of it is the videos: smaller ones, without giving up their quality.
- The original videos stay in the project's folder for later, and never go into git.
- The files for the 3D view as small as they can be with as much detail as possible, and all the
  outfits stay.

## Clips

They are made from the originals again, not from the app's own copies: those have already lost what a
second pass would need. AV1 in place of HEVC, at the same size and frame rate.

The usual measures look at whole pictures, and there a first choice (SVT-AV1, 45 % smaller) was as good as
what there was. One frame at a time it was not: the encoder gave a still background more and the fast body
less, which smeared, and dark clothes turned brown. So what counts here is the tenth of each frame that
moves most, in brightness and in both colours. New minus old in dB, against the originals; half a dB is
about what one can see. 13 clips with 24 to 30 frames a second, as nearly all of them have:

| | size | on average | in the worst fifth of the frames |
|---|---|---|---|
| SVT-AV1 preset 4, crf 52 | 60 % | -0.9 -1.2 -1.5 | -1.1 -1.9 -2.1 |
| libaom cpu-used 3, crf 50 | 60 % | -0.1 +0.3 +0.1 | -0.1 -0.1 -0.3 |

With crf 50 the fastest limbs, a hand near the floor in the butterfly twist, still faded in single frames,
and with 47 they stay. That is worth 15 MB in an app for looking at single frames, so **crf 47** it is. Measured
on 15 other clips, picked at random: 70 % of the size, and where the body moves +0.9 +1.1 +1.0 dB on average. The
worst of the 15 lost 0.3 in brightness and gained 0.1 in both colours.

- `deltaq-mode=0` stops the encoder from taking from what moves. `sharpness=1` gives the colours more room.
  `gf-max-pyr-height=4` helps the worst frames.
- SVT-AV1 has settings for its colours, but in 4.1.0 they do nothing or write files that can't be decoded.
- What gained nothing: 10 bits, fewer keyframes, 540 lines instead of 720, two passes, a tune for the eye.
- x265, set as slow as is bearable, doesn't get below the size there was.

AV1 plays on every phone with Android 10 or newer, so the app asks for that now (it was Android 8).

## The player

ExoPlayer showed one frame at a time and threw it away. A step back had to start from the last keyframe and
took a fifth of a second. Now the app keeps the pictures around the one on the screen.

`Reel` is a thread for each clip. It reads the file at once, for it is small, decodes it with the phone's
own decoder, and copies each picture into the graphics' memory. It holds 13 pictures before the one that is
wanted and 5 after it, across the clip's end, for it loops. Standing still, it fetches nine at a time as soon
as fewer than five are left behind. Going on, it only stays a little ahead. What it fetches only for later it
drops as soon as something else is wanted, and never shows: at the first frame that is the end of the clip.

The main thread asks for a frame with `look` and gets its picture, or until that is there the last one on
the way to it. `ClipPlayer` draws it like any other picture. Time is the screen's own, and waits if a
picture is late.

- Copies, because a decoder stops when more than a few of its own pictures are kept.
- Every copy at least 2 ms after the last one: Android leaves what comes sooner for the screen's next picture.
- If a decoder fails, the next one is tried, down to the ones that need no special hardware.
- With 720 lines the pictures take up to 80 MB, as long as the clip is on the screen.

A tap on a trick starts its player before the page is put together (`ClipPlayer.prepare`), and the page takes it over.
If no page comes for it within a second, it is closed.

A finger that goes along the line faster than the decoder leaves pictures out, but it does see some on its way: the reel
goes on to where the finger was, and only then looks where it is now. When it followed every move, it never arrived.

### Other ways

1. **Only keyframes in the clips.** Any frame at once with little code, but several times the size.
2. **A keyframe every 15 frames.** 37 % larger, and still a wait at each of them.
3. **The whole clip in memory.** Half a gigabyte for five seconds.
4. **Two ExoPlayers, one going ahead.** Doesn't help going back.

## The files for the 3D view

| packed, as in the app | was | is |
|---|---|---|
| 54 movements, 165 seconds in all | 1,010 KB | 129 KB |
| the print on the chest | 523 KB | 12 KB |
| the body with all its outfits | 1.6 MB | the same |

A movement had every turn of every bone in full, 230 bytes a frame. Now every second frame is guessed from the
two such before it, and those between from both sides. The file has only what the guesses lack, three numbers for
each bone, written by a range coder whose odds learn as it goes, as in LZMA. That is 25 bytes a frame. The movements that
were read from the clips later take some 30, and all 560 that are in 2.0, half an hour together, less than 2 MB.

- No hand and no foot is off by more than 2 mm. Half of the joints are off by less than 1 mm, and the worst place on
  the skin by 6.6 mm.
- What stands, or holds on to a leg or the other hand, stays about as still as it was: feet on the ground move by
  1.39 mm from frame to frame, and it was 1.42 mm.
- The numbers count in steps that are longer where one sees less of them. If that is too far off, a frame has finer
  steps for that part of the body.
- Errors don't add up: the tools guess from the frames as the app will have them.
- Reading one takes about 1 ms on the computer, and 15 ms the first time. Writing one takes about 7 s.
- A checksum tells if a file was cut short or damaged, and then the trick isn't shown in 3D.

Simpler ways, for the same movements: turns in 12 bits, as differences and deflated, take 311 KB, and the numbers
there are now, but deflated, 163 KB.

The print was three pictures, for light, dark and bright cloth, though only the inks differ. Now one picture says how
much there is of each of two inks, and `Stage.kt` has the inks. It was made once, from a picture of the logo.

The body stays as it is: packed in a similar way it would be 1.57 MB smaller, but the app would need some 110 lines more
to read it and take longer to show the first trick in 3D, all for less than 1 % of its size.

## Speed

Middle values, on the emulator, whose times are only good for comparing:

| | 1.7 | 1.9.1 | 1.9.2 |
|---|---|---|---|
| from a tap on the icon to the list | 215 ms | 161 ms | the same |
| from a tap on a trick to its clip | 120 ms | 95 ms | 72 ms |
| one frame back | 219 ms | 2 ms | the same |
| from a pick on the graph to its figure | | 215 ms | 145 ms, later 79 ms |
| a figure that turns, on its own thread | | 20 % of a processor | 4 to 7 % |
| one picture of the dots that run along the graph's lit lines | | 2.6 ms | 0.01 ms |

- Android has a list of what to compile when it installs the app. With `adb install-multiple` it gets that list at once
  (`app-release.dm` beside the APK), and the start takes 136 ms in place of 168. Without it, it compiles the same in the background later.
- OpenGL's settings were asked for by name for each picture. Now each is looked up once.
- The dots that run along the lines had the whole graph drawn again, sixty times a second for three seconds after each pick.
  Now they are in a layer of their own.
- Moving the graph takes the app 1 ms for each picture, so that is left as it is.

## The graph under a finger

- What is nearest to a finger is picked, a dot or a name. Only dots counted before, and in 7 of 10 cases a tap on a name found another
  trick or nothing. A linked trick that lies beside the picked trick's name can be picked too.
- The graph moves only when it is told to. It is no longer fitted anew because the card takes more room or leaves it.
- A finger that rests before it leaves the graph doesn't push it on.

## One of it, and pages that hold on to what is theirs

- An installer's "Open" asks for the app in other words than a launcher does. Android then put a second one on top of the first at
  every later tap on the icon, and the page one had left seemed lost. Now there is only one (`singleTop`).
- A file with the user's own greenlights or collections that can't be read is put aside only when something new is about to be written.
- A line deleted while editing comes back with Undo even if Android has ended the app meanwhile. It may also be deleted while another
  finger drags it, which ended the app before.
- On its side, a phone shows a collection's dialog above the keyboard. A tap on the magnifier brings the keyboard back.
- The page of a collection that is gone leads back by itself.

## Search

The same results as before: 273,000 queries were compared as whole lists, and none differed. Each letter typed
now takes 1 to 2 ms on the emulator, and took 5 to 17.

- The names are read when something is first typed, and by a thread while Android still makes the window. The
  list no longer waits for them.
- Each word has a bit for every letter in it. A typed letter it has not got is a typo, and only a few are
  allowed: so most words are left out without being compared.
- A name whose words can't reach the lowest score that still shows is left out as well.

## The icon

On the user's phone Niagara Launcher went on showing the placeholder of the very first build, a ring with a dot,
through eight updates and a restart. It knows an app by the name of the activity it opens, and keeps what it has
for that name. So the activity and the icon got new names, in 1.8.1: `TrickingActivity` and `drawable/icon`. A
launcher then takes the app for a new one, which also means that it may be gone from the favourites, once. Don't
rename them again without need.

## Changing videos

A video in `videos/`, named after its trick, takes the place of Loopkicks'. `tools/clips.py` makes what is
new or was made another way, checks every clip for all that the player relies on, and only then puts it in
its place. The README says how.

The app takes nothing for granted that a new video could change: sizes, length and rate come from the file
or the index, a kept place beyond the end of a shorter clip becomes one on it, and a trick without a clip or
a figure says so.
