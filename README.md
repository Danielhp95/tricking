<img src="docs/icon.svg" alt="" width="128" align="right">

# Tricking

An Android app to look up tricking tricks at training, without a connection: what a trick looks like, what to learn
before it and after it, and what to check while you do it.

## All credit goes to Loopkicks

This is an index of [Loopkicks' Tricktionary](https://www.loopkickstricking.com/tricks), and without it none of this
would be possible. The list of tricks, their names, categories and prerequisites, the clips and the descriptions are
all theirs. Go there first.

Their clips and descriptions are not in this repository, because they are theirs to publish. The tools below fetch them
from the site when you build the app for yourself. The movements in 3D were made from the clips, so they are not here
either.

The logo on the chest of the figure in 3D is East Coast Tricking's.

Thanks also to the teachers on YouTube whose tutorials the app links to. Each link names its teacher.

## How the tricks connect

[![568 tricks as dots, with a line from each prerequisite to the tricks it leads to](docs/tricking-map-4k.png)](docs/tricking-map-4k.png)

A line runs from a trick to one it leads to, thick where it starts and thin where it ends. The bigger the dot, the more
tricks build on it. The app has the same graph, to zoom into and to tap. Names and prerequisites are from Loopkicks'
Tricktionary.

## What it does

- Finds a trick by its name, a nickname or a misspelling: "b twist", "gms" and "touchdwon raiz" all work.
- Shows, for each of the 568 tricks: the clip, the description, the prerequisites and the follow-ups as links, its page
  on Loopkicks' site, and tutorials on YouTube, in English, Spanish, French or Chinese.
- Plays the clip in full screen, and goes through it frame by frame: tap its left or right side for one frame.
- Shows 560 of the tricks in 3D too. Turn the figure with a finger, pinch to come closer, and go frame by frame as in the
  clip. A tap on "3D" or "Clip" changes from one to the other and stays at the same moment. The settings have six outfits.
- Draws the tricks as a graph: what each one needs, what it leads to, and the shortest way between two. The graph icon
  on a trick's page shows where it is.
- Lists greenlights for each trick: three to six short cues to check yourself against. You can edit them. They are
  drafts, put together from tutorials and from what the clips show. They are not Loopkicks' and don't replace a coach.
- Keeps collections: tricks you bookmark together, in a colour of your choice. The graph highlights them, and what
  they lead to.
- Has the site's five categories, and a glossary of terms such as hyper, snapu and complete, with clips that lead to
  their tricks.
- Works offline, and asks for no permissions. Only links to YouTube and to Loopkicks open outside it.

## Build it

`nix develop` gives you everything it takes. Without [Nix](https://nixos.org) you need a recent Python 3, an ffmpeg
with libaom and zimg, JDK 17, Gradle 8 and the Android SDK 36.

```sh
nix develop
python3 tools/loopkicks.py      # the tricks and their descriptions, from the site
python3 tools/clips.py          # the clips: a 4 GB download, shrunk to about 150 MB
gradle :app:assembleDebug       # the app, in app/build/outputs/apk/debug
```

The first two commands read from Loopkicks' site and keep what they got, so run them once. The second ends by putting
everything the app shows into one file, checked. After a change in `content/`, `python3 tools/build_index.py` does
just that.

The app knows a trick by its id, the end of its address on Loopkicks' site. When the site renames a trick,
`tools/build_index.py` names the id that is gone. Collections and edited greenlights on a phone no longer show that
trick then: add it there again under its new name. The tools can't keep an old id yet.

## Change or add a video

Put your own video into `videos/`, named after its trick: `butterfly-twist.mov`, or `Butterfly Twist.mp4`, or by one
of its other names. Then run `python3 tools/clips.py` again, and build the app. It makes the clips that are missing or
out of date, and takes your video rather than Loopkicks'. When you take yours away, theirs comes back.

- `videos/` is for your own videos, and `originals/` keeps Loopkicks' as they were downloaded, so that a new clip
  needs no new download. Git ignores both.
- A video may be upright, in slow motion or in HDR. Its clip is at most 720 pixels on the short side, has at most 60
  frames a second, and no sound.
- `python3 tools/clips.py butterfly-twist` makes that clip anew in any case.
- If the trick is there in 3D too, `clips.py` also finds out anew which frame shows which moment of it. If your video
  shows somebody else, it says that it found none, and the app then changes between the two without that.
- How clips are made stands at the top of `tools/clips.py`. Change `RECIPE` along with it, and all of them are made
  anew.

## Add a movement in 3D

A movement is a file, `app/src/main/assets/figures/<trick id>.bin`, and the app finds it by itself. `tools/moves.py`
has what it takes to write one: turns and poses of the body, and `packed()`, which makes the file from a pose for each
frame. `python3 tools/build_index.py` tells you if the trick or the body doesn't fit.

A tap on "3D" or "Clip" stays at the same moment of the trick, also in a clip that shows it twice, fast and then slowly.
For that, `tools/moments.py` compares the pictures and writes beside each movement which frame of the clip is which frame
of it. It has to be told once at which frame of its video a new movement begins:

```sh
python3 tools/moments.py --from FOLDER          # new movements: FOLDER has a NAME_boxes.npz for each, which says so
python3 tools/moments.py butterfly-twist=90     # or you say so: at frame 90, counted from 0
```

It names the tricks where it finds no match. Without one the app works too, but clip and 3D each go on where they were.
Where a clip shows the trick again from another camera, note some of its moments in `content/clips.json`:
`"again": [[20, 65], [46, 118]]` says that its frames 20 and 46 show the same as its frames 65 and 118.

The file has about 30 bytes for each frame, where the turns in full take 230, and no hand or foot in it is more than 2 mm from
where you put it. Most of a frame is guessed from the frames around it, and only what the guess lacks is written. That
takes `packed()` some seconds. `tools/moves.py` and the app's `Movement.kt` need the same tables for it: change them
together, and write all movements anew, also `standing.bin` and those that `tools/made_up.py` makes for the tests. The body
itself is not packed like this: that would save 1.6 MB of more than 150, for more code and a longer wait when a trick is
first shown in 3D. The [design](docs/superpowers/specs/2026-12-27-faster-and-smaller-design.md) has the numbers.

## What is where

| | |
|---|---|
| `content/greenlights/` | the cues, one block for each trick |
| `content/glossary.toml` | the terms |
| `content/tutorials.toml` | corrections to the tutorials that the search finds |
| `content/nicknames.toml` | short forms people type |
| `content/map.json` | each trick's place on the graph; `python3 tools/graph.py` finds one for new tricks |
| `tools/` | Python scripts that read the site and make the app's index |
| `app/` | the app, in Kotlin with Jetpack Compose |

Tests: `python3 -m unittest discover -s tools` and `gradle :app:testDebugUnitTest`.
