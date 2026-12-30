# Tricks in 3D: study and design

2026-12-27. Built on the branch `3d` while the user was away, by what they had said
about the app before and by the wishes they sent meanwhile. On main since version 2.0,
which has all tricks but eight.

## Why

A clip shows a trick from one side. To learn it you want to stop it at a moment
and walk around it. A private collection has some of the tricks as moving 3D figures;
this brings them into the app, on each trick's page and on the graph.

## What was asked

- A 3D view on each trick's page, played, dragged along and stepped like a clip.
- Above all: a camera that a finger moves, to see the trick from any direction.
- On the graph, pressing a trick shows it in 3D there, without opening its page.
- A lean, stylised body, hip hop tricking style, with hands, because some tricks grab.
- East Coast Tricking's logo on its chest, other outfits, a fierce Wukong among them,
  and a page of settings to change between them.
- The card on the graph in compartments: prerequisites and follow-ups, and the two ways
  on. Not childish but neutral: small buttons with words at the left, and as much room as
  there is for the figure at the right.

## What the study found

| Question | Answer |
|---|---|
| Can the figures of the collection be used? | **Yes.** 54 tricks, 53 of which the app has. See below for how they get onto our body. |
| Can the movement come from the app's own clips instead? | **Yes.** First by hand for Aerial Helicoptero, which the collection hasn't got, then for all of them in one night. See below for what it takes and what it can't know. |
| Can the app show a figure with a free camera? | **Yes, built.** 60 pictures a second on the emulator, 1 of 300 late. In use on the phone since. |
| Does it work offline, without new permissions? | Yes. The figures are files in the app, like the clips. |
| Does it make the app much bigger? | No. One body for all tricks is 4 MB, and the movements of 560 tricks are less than 2 MB together. Whole skins for every frame would take 2 GB or more. |

### The collection's figures on our body

A figure there is a skeleton of 127 joints that moves, read from the trick's clip by a program, with the camera
it was seen from. Each limb of ours takes the direction of the one there, and knees and elbows their hinge. That
alone matched the clips. What it lacked is what a single camera can't see well: feet slid, the floor wasn't level,
and a hand could be somewhere else for one frame. So all frames of a trick are solved at once, with small changes,
until

- a foot or a hand that is on the floor stays put: 1 to 3 mm from frame to frame, more as it comes and goes,
- nothing is more than 5 mm under the floor,
- he falls as things fall, at the speed of the clip,
- nothing jumps: in one trick a hand was 12 cm off for one frame, and now no joint leaves its way by more than 3 cm.

All 54 were then compared with their clips by eye. In one, the Raiz, the program had taken a leg for an arm at the
top. There knees, ankles and a wrist were read off the clip. The movements begin and end closer around the trick than
the clips do. Like the clips they belong to others: they stay out of the repository, and so does the tool, which knows
only that collection's files.

### Movement from a clip

Two programs that find joints in pictures, one that works out how the camera panned from
the background, and a fit of our skeleton to all frames at once: bones keep their length,
every part turns evenly, planted feet stay put, and in the air the body falls freely.

- Seen from the clip's side, trunk and legs matched the clip in every second frame, all 36
  compared by eye, and the arms did but for small differences. Planted feet move by 1.3 cm
  at most.
- There is only one camera, so **how far a limb points towards or away from it is an
  estimate**. From the other sides the trick looks right, but it is not a measurement.
- These programs mix up left and right when the tricker is upside down, and lose hidden
  hands. Which leg is which was read off 48 of the 71 frames by eye, and an elbow or a hand
  off 39. So each trick needs somebody to look through it: it is no button to press for all
  of them.

### All the others

For the rest a program was found that reads a whole body from one picture. It went through the original
videos of all 559 tricks that have a clip of their own, in one night on the user's computer.

A single reading is often wrong when somebody is upside down, spins fast or is blurred: in 121 of the tricks the chest faced
the wrong way by more than 90 degrees somewhere. So each frame was read in up to eight ways (turned, mirrored), and the
clean-up looks for the way through these readings that a body can take:

- No joint bends further than a person's can, and nothing moves faster than a person can.
- In the air the body turns as steadily as physics has it. On the floor, what pushes it comes from where a hand or a foot
  touches.
- Where the film is so blurred that every reading is wrong, the movement is bridged from the good frames before and after,
  with the number of twists that fits the speed around it.
- The outline of the tricker in the film has a say too.

In the end every figure was laid beside its film, and 135 got a hint by hand. All but one follow it: Full Up Doubleleg
squats a little too deep in the landing before the trick. Front Full does what its film shows, but that is a front flip
without a twist.

So 560 of the 568 tricks are there in 3D, one of them from the collection and without a clip. The
other eight have no clip of their own, and their card on the graph says "No 3D yet".

## Goals

- The same hands as for clips: the middle plays or pauses, a side goes one frame,
  a held side goes on. Nothing new to learn but turning and pinching.
- The movement stays exact, and only the body is stylised.
- No extra room on the page, and a small card on the graph.
- Opens at once and draws nothing while it stands still.

## Non-goals

- Editing or comparing figures, slow motion, sound.
- Fetching figures from the app: it still has no internet permission.
- Publishing the figures. Like the clips they stay out of the repository, and their owners
  should agree before an app that holds them is passed on.

## Approaches

1. **Draw it in the app, with OpenGL. Picked.** Two files, no library. It opens at
   once, any frame is there without decoding, and it takes the page's colours. The look
   is that of a comic, two tones and an ink line, which needs little light.
2. A ready engine (Filament). Reads common 3D files and lights them better, for
   6 MB more on the phone and a second way of doing things.
3. The collection's own viewer in a web view. Least to write, if its viewer can be taken
   along, but it opens slowly, takes more memory, and its touches and controls
   would not match the clips'.

Films from many sides were left out: a camera that moves freely needs the body itself.

## Behaviour

**On a trick's page** the clip and the figure share one place. A small word in the
corner of the picture, "3D" or "Clip", changes from one to the other. The next trick
opens the way the last one was left. A trick without a clip shows its figure at once.

**From one to the other** it stays at the same moment, and goes on playing or stays paused. Most clips show the trick
twice, as fast as it was and then slowly, and the figure was made from one of the two. From either of them the way leads
to the figure's frame. Back it leads to the one that was on the screen before, or if there was none to the one that the
figure was made from, which goes at the figure's speed. Who has only looked comes back to the very same frame. Before the
trick begins in the clip, and after it has ended, the figure stands at its first or its last frame. The old picture stays
until the new one is there. A clip has to be read from its last whole picture on, which can take half a second or more, and
would never catch up with a figure that plays on. So it waits 0.3 s further on, and the figure plays to there at most.

**The camera.** One finger turns the figure, all the way round and from straight above to
straight below. Two fingers bring it closer. The camera goes along with the body over the
floor, and stands far enough back that nothing of the trick is ever cut off, from any
side. A drag on the picture never scrolls the page. The next trick is seen from the same
side, and whole.

**The picture.** One body with a comic's two tones and ink line, on a floor with a line
every metre. The shadow lies straight under it and gets lighter the higher it is, so that
height can be read. The logo is on the chest only, so that front and back can be told
apart. Full screen fills the screen whichever way the phone is held.

**On the graph** the card under a picked trick shows it in 3D in a large box at the right,
with four small ones in a narrow column at the left: prerequisites and follow-ups in the
colours of their lines on the graph, "Way to another trick" and "Zoom out" in black. The
camera stands closer there than on the trick's page and goes up and down with the body, so
that the figure fills its box and is still never cut off. While paused there is a small
play sign in the corner. A trick without a figure has the same four boxes in one low row,
under a small tag that says "No 3D yet", so that nobody waits for one. The tag is not
there in an app without any figures. Text too large for all this puts the four boxes in
two rows, under the figure if there is one, and gets smaller before a word would break.
What is highlighted on the graph is the same as before, with or without a figure, and
stays in the room above the card.

**Settings** open from a gear at the end of the empty search field on Tricks, which is
there once the app has a trick in 3D. So far they hold one thing: the outfit, chosen from
pictures of the body in each. The body wears it in every trick. There are six: Tank, Tee,
Hoodie, Tracksuit, Wukong and Kite. Kite is dressed for the wind, with a ponytail and a scarf
that stream behind. Neither of these two carries anything: hands stay free for grabs. An outfit
that is taken out makes way for the first one on a phone where it was chosen.

## How it is kept

One body for all tricks: its skin, and which bones hold each point, 28 with fingers and
thumbs. An outfit is a list of the body's pieces with a colour for each. For each trick the
turn of every bone in every frame, and where the hips are. All are read when first looked
at. A trick is there in 3D if `assets/figures` has a file with its id. The app asks for that
one file and never lists them: with two files for each of 560 tricks Android takes 30 ms or
more for the list, and the first page would wait for it. How such a file is packed is told in
the [design for a smaller app](2026-12-27-faster-and-smaller-design.md).

Beside it lies which frame of the clip shows which frame of the movement, 230 bytes for a trick. `tools/moments.py` finds
that out from the pictures. The stretch that the figure was made from is known. For the other showing it looks for the
way through the clip on which the pictures are most like those of the stretch, one after the other and never backwards, so
that repeated pictures and a changing speed do no harm. Of the 559 tricks that have both, the clip shows the movement twice
in 547. There nearly every frame of the clip that shows it leads to a picture that looks the same, or at most one frame
beside it. In 13 of them the other showing is zoomed in, or filmed by another camera, which the pictures don't tell: there
some moments are noted in `content/clips.json`. In 11 those were found by laying the one picture over the other until the
backgrounds met, and in the two from another camera they were seen by eye. 12 clips show the movement once.
If the clip is changed, `tools/clips.py` does this anew, and `tools/build_index.py` tells of a table that no longer fits.
In the app a table counts only for a clip and a movement with as many frames as it was made for.

`tools/body.py` makes the body and its outfits, `tools/moves.py` writes movements and the
pose in the settings, `tools/moments.py` finds them in the clips, `tools/made_up.py` makes the ones for the tests.
