# Tricking index: design

Approved 2026-12-23. Later the same day: the look of Caracole, full screen and
frame by frame, the site's descriptions, follow-ups, tutorials in four
languages, a public repository, and a graph of the tricks. On 2026-12-24:
collections.

All credit goes to Loopkicks. Without their Tricktionary none of this would be
possible.

## Why

A pocket reference for training. Look a trick up by name, watch it, see what
it builds on, and check yourself against its greenlights: the few things you
have to get right to land it. Mostly used between attempts, so every screen
should read at a glance.

## Goals

- All 568 tricks from Loopkicks' Tricktionary, searchable by name.
- Browsing by the site's five categories: Vertical Kicks, Backward Tricks,
  Forward Tricks, Inside Tricks, Outside Tricks.
- A page per trick: the clip, the site's short description, the prerequisites
  and the follow-ups as links, the greenlights.
- The clip in full screen, and frame by frame.
- Robust fuzzy search. "b twist" must arrive at Butterfly Twist.
- Greenlights drafted for every trick, editable in the app.
- Links to YouTube tutorials for every trick, in English, Spanish, French or
  Chinese.
- A glossary of tricking terms (hyper, snapu, ...), each clip with a link to its
  trick.
- A graph of all tricks: what connects with what and which way, how far two
  tricks are from each other, and where a trick is. Above all it reads clearly,
  with as few lines, dots and names over each other as possible.
- Collections: named, coloured lists of tricks, also seen on the graph with what
  they lead to.
- Minimal interface, short text, Caracole's colours and shapes.
- Everything works offline from the first launch, except the links to YouTube and
  to Loopkicks.

## Non-goals

- Publishing the clips or the descriptions. They belong to Loopkicks: the public
  repository leaves them out, and the tools fetch them for a personal build.
- Accounts, sync, progress tracking, combos.

## Anti-goals

- Wordy pages.
- Search that needs the exact name or spelling.
- An app update that loses edited greenlights.

## Constraints

- The site has no greenlights. Six tricks have a technique article; the rest
  are drafted from general technique and will be weakest on rare tricks.
- Nine tricks have no working clip on the site. Their pages say so.
- The clips total 3.9 GB. Re-encoded they should come to 150-250 MB.
- The site writes prerequisites as plain text. 749 of 769 match a trick by
  name; the other 20 are typos or moves without a page.

## Approaches

Who writes the greenlights:

1. **Drafted for all tricks, editable in the app. Picked.** Useful from day
   one, and corrected as you learn. Needs an edit mode and on-device storage.
2. Drafted and fixed. Simpler, but correcting a cue means a rebuild.
3. Written by you from scratch. Blank for every trick not yet learned.

How it is built (builder's call): a native Kotlin and Compose app. Flutter would
add a second toolchain for one platform. A wrapped web page would make video and
storage clumsier for no gain.

## Behaviour

**Search (home).** A search box, the five categories, then the full list. Tapping
a category narrows the list to it, and it combines with a search. The list keeps
the site's order and sub-groups:

| Category | Sub-groups |
|---|---|
| Vertical Kicks | Pop, Cheat, Swing |
| Backward Tricks | Backflip, Gainer, Full, Corkscrew |
| Forward Tricks | Frontflip, Webster, Janitor |
| Inside Tricks | Butterfly, Aerial, Masterswing, Wrap, Tak |
| Outside Tricks | Raiz, Doubleleg, Spyder, Lotus, Sideflip |

Typing narrows the list. Search accepts:

- short names and nicknames: b twist, btwist, cork, dub full, gms
- typos: buterfly, corkscew, snappu, hypper
- words joined, split or in another order
- the site's "Other Names"

The plain trick ranks above its variations.

**Trick page.** Tight, so that all but the follow-ups fits on one screen. The name
stays in the bar, with category and sub-group under it. Then the clip (looping,
silent), the site's description, "Needs" with the prerequisites as links,
greenlights with an edit button, tutorials, and "Leads to" with the follow-ups:
the tricks that need this one. The last line credits Loopkicks and opens the
trick's page there; holding it copies that link.

**Clip.** A tap in the middle of the picture plays or pauses, one on its left
third goes a frame back, and one on its right third a frame further. A finger held
on either side goes on frame by frame, like a held frame button. A slim row
under it has play, a line to drag along, one frame back, one frame forward, and
full screen, which keeps the frame and turns a wide clip to landscape. A trick page has the row, the glossary
doesn't. The clips keep their one or two keyframes, because more would make the
app much bigger, so a step seeks exactly and the decoder does the work.

**Greenlights.** Three to six per trick, under ten words each, in the order
they happen. A variation lists only what changes, and links to its base trick
for the rest. Editing can change, add, remove and reorder. Edits are kept
across app updates, and a trick can be reset to the drafted version.

Butterfly Twist starts with the three cues given in the request: chest very
low in the dip; chest low before weight goes on the jumping leg; arms pull in.

**Tutorials.** Up to three links per trick, each with its title and channel, that
open in YouTube. Only videos that teach that trick, not samplers, and only in
English, Spanish, French or Chinese. A trick without any shows those of the trick
it varies, under the heading "Tutorials for X", where X is a link. Without either,
the part is left out. The links need a connection; the app itself still asks for
no internet permission, because YouTube opens them.

**Links in a line.** Where a line of text leads to another trick ("Needs X",
"Like X, but:"), the name is set apart by its colour alone: an orange more vivid
than that of the buttons, because grey words stand right beside it.

**Graph.** The second tab. Every trick is a dot, bigger the more tricks build on
it, and a line runs from each trick to those that need it, thick where it starts
and thin where it ends. Where the dots go is worked out once, on the computer, for
the fewest crossings, with no line over another trick's dot. Names appear as you
zoom in: hubs first, and a small trick's only once it covers no other dot.

- Tap a trick, or find it by name, and its links gather around it: prerequisites
  under it, follow-ups over it, all with names, in rows where nothing overlaps.
  The rest steps back, the more the further it is.
- A tap on its name opens its page. A card shows how many it has of each,
  prerequisites in blue and follow-ups in orange, as on the graph. "Way to another
  trick" lights the shortest way between two and counts its steps. "Zoom out" shows
  the whole graph.
- The graph icon on a trick's page opens the graph there, and back returns. It
  shows for a moment where the trick is on the whole graph, then moves in.
- Collections can be highlighted, one or several: their tricks in their colours,
  the rest stepping back, and on request the tricks one step ahead of them as
  rings.
- On its side, the phone shows the graph on its side.
- One finger moves and two zoom. Everything the graph tells is also on the tricks'
  pages, for those who can't see it.

**Collections.** The third tab. A collection is a list of bookmarked tricks with
a name and one of eight colours. It is made, renamed, recoloured and deleted
there, and a deleted one can be brought back until the list is left. Its page
lists its tricks and opens the graph. A "Show follow-ups" switch, off at first and
kept for each collection, adds the tricks one step further, each with the
tricks it comes from on its right. "+ Add trick" there searches all tricks: a tap
puts one in or takes it out, and the list stays open for the next. The bookmark on a trick's page puts the
trick in collections, and is filled with the colour of the first one it is in. A
trick that an app update drops is passed over but stays in the file.

**Glossary.** The last tab, grouped as the site groups it (Variations,
Transitions, Stances) plus general terms. One line per term, with a clip where
Loopkicks has one. Covers the roughly 40 terms Loopkicks defines plus common ones it skips,
such as snapu.

## Left to the builder

Visual details, clip quality within the size budget, how edits are stored, and
how search scores matches.
