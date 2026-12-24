<img src="docs/icon.svg" alt="" width="128" align="right">

# Tricking

An Android app to look up tricking tricks at training, without a connection: what a trick looks like, what to learn
before it and after it, and what to check while you do it.

## All credit goes to Loopkicks

This is an index of [Loopkicks' Tricktionary](https://www.loopkickstricking.com/tricks), and without it none of this
would be possible. The list of tricks, their names, categories and prerequisites, the clips and the descriptions are
all theirs. Go there first.

Their clips and descriptions are not in this repository, because they are theirs to publish. The tools below fetch them
from the site when you build the app for yourself.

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

`nix develop` gives you everything it takes. Without [Nix](https://nixos.org) you need a recent Python 3, ffmpeg,
JDK 17, Gradle 8 and the Android SDK 36.

```sh
nix develop
python3 tools/loopkicks.py      # the tricks and their descriptions, from the site
python3 tools/clips.py          # the clips: a 3.9 GB download, shrunk to about 215 MB
python3 tools/build_index.py    # everything the app shows, checked, in one file
gradle :app:assembleDebug       # the app, in app/build/outputs/apk/debug
```

The first two commands read from Loopkicks' site and keep what they made, so run them once.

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
