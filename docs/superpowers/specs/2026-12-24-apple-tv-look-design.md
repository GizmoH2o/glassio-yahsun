# Glassio 5.0: the Apple TV look, everywhere

Every screen of Glassio and Live TV looks and moves like today's Apple TV, and like one app. The look is the one in the
six mockups agreed on 2026-12-24 (Home, a row of posters, a title's page, the player, the guide, Settings). Released
after 4.0, on a branch of its own cut from `glassio-4`.

**Why.** 4.0 joined the colours and panels, but the screens still select, space and size things in their own ways, so
moving between them feels like changing app.

**Done when** any two screens side by side share the same selection, edges, text sizes and corners; nothing is harder to
read than today; and nothing moves less smoothly than today on the TV it's tested on.

## What's there now

- **Much of the look exists, switched off by Motion.** Settings › Page look is already Apple TV by default: cards lift
  with a shadow and a sheen (`cardFocus`), posters can lean (`posterTilt`). Motion › Prime Video, also the default,
  overrides it: an outline, no lift, no lean. The two settings contradict each other.
- **Text:** Glassio's screens use 42 sizes in 414 places, 279 of them under 23 px. Live TV sets its own, also under 23
  in places.
- **Edges:** pages start between about 70 and 130 px from the left.
- **Glass:** Glassio's is made from the page's picture, blurred (`LiquidSurface`). Live TV draws none.
- **Posters:** service, age rating, genre, score and year are painted into each picture (`PosterArt`).

## The rules every screen follows

| | Rule |
|---|---|
| Selected picture | Grows 10% (3% once opened into a wide card), soft shadow, sheen, leans a few degrees and settles. No outline |
| Selected button, row, channel, guide show | White, near-black text, grows a little (buttons 7%, long rows 2%), softer shadow |
| The page or tab you're on, not selected | See-through white pill |
| Text | 76, 57, 48, 38, 31, 29, 25, 23 px. Reading text and buttons 29, card names 25, small facts 23; nothing under 23 at Text size Normal |
| Edges | 80 px left and right, 60 top and bottom. Rows run off the right edge, their first card starts at 80 |
| Columns | Wide cards: 5 across, 320 px, 40 between. Posters: 250 px on Home, 36 between |
| Corners | Pictures 22, cards with text 26, panels 28, buttons and tabs round |
| Glass | Top bar, buttons, menus, channel cards, Settings panels. Never on posters, guide cells or text |
| Colour | The accent only for live, new and progress |
| Movement | One spring for lifting, one for scrolling. Rows scroll so the selected card stays in view, not pinned left |

- **High contrast** keeps its outline and solid panels. **Reduce motion**: no growing or leaning, colour and shadow only.
- **Black, Light and the other themes** follow the same rules, with solid panels in place of glass.
- **Large text** makes boxes grow, as now. Text size Small may go under 23: that's what it's for.
- **Font:** Inter stays; Apple's may only be used on Apple devices.

## Screen by screen

- **Home.** Time and date at the left; tabs in the middle; weather, inbox and profile at the right. The Quick panel and
  the Menu button (the way to Settings) go behind the profile: OK on it lists Who's watching, Quick panel, Menu and
  Settings, Settings one press down. Every other way to them stays (remote buttons, voice, search). One row under the big picture, the next
  just below the screen. Rows' grey explanations go ("New episodes of shows in your library").
- **Posters show what they show today** (decided after the trial; the mockups had them clean): the painted labels, the
  selected one opening into its wide card, its facts and story under the row. Settings still switch each of these. Only
  how they're selected changes: lifted and leaning, no outline, corners 22.
- **Title page.** Title, facts, buttons, synopsis at the left; episodes or trailers visible at the foot.
- **Player.** Name and controls over one progress line, the channel row under them. The channel groups (Recent, the
  category, All) stay, above the row: the mockup left them out.
- **Guide.** Six channels of 92 px, their real logos and numbers. Times for the selected show, in the header. The time
  now is a red tag above the grid with its line behind the names.
- **Everything else:** the list below.

## Every page, tab, menu and card

Looked at on the TV on 2026-12-24, those marked * only in the code. "Rules" means the shared rules above and nothing more.

**Glassio** (stages 3 and 5)

| Page | What changes |
|---|---|
| Home | As above. Every row: Airing this week, Continue watching, Live TV, sport, catalogs, For You, your own rows, Apps, Inputs*, widgets* |
| Title page, with its tabs (Trailers, Collection, Cast, More like this), a person's page*, a catalog's page* | As above; the tabs at the foot become 25 px or more |
| My List and its filters | The filter bar is glass; posters as on Home |
| Live TV tab: watching now, favorites, recent, on now | Its left edge comes in line; channel cards as the player's |
| Sport and Following: Live now, Following, each sport, teams, leagues | The list at the left as Settings'; rows white when selected |
| Today | Rows are now grey when selected: white, like everywhere else |
| News* | Rules |
| Search and its filters | The keyboard's keys and text grow; posters as on Home |
| Settings: every page in its list, their Advanced pages, search, the pages they open (themes, icons, presets, cameras, music, Hue lights, remote mapping, accounts) | Rows in panels by group, explanation of the selected one beside them |
| Kids* and its pages | Rules, its bigger cards kept |
| Quick panel, Menu, Inbox*, who's watching*, app folders, hold-OK menus*, dialogs*, typing*, icon picker* | One kind of glass panel, one kind of row. App folders lose their outline |
| Now playing and the music page*, cameras*, mini Live TV*, recent apps*, kick-off and goal cards, match ticker*, app lock*, the welcome* | Rules |

**Live TV** (stage 4)

| Page | What changes |
|---|---|
| Player: details, Audio & Subtitles, Channels, More, Info, looking at other channels | As above |
| Guide, its categories, its side panel*, guide search* | As above |
| Channels list*, History*, Favorites*, groups* | Rows as the guide's channels |
| The menu, Stream info, choices (Guide sources and all others) | One glass panel, the same as Glassio's; now two different kinds |
| Settings: Watching, Channels, Guide, Look, Alerts, Recordings, Family, Remote, Account, and the pages in them | It opens as a grid of tiles, Glassio's as a list: it becomes the same list with the same panels, its three status lines on top |
| Show page*, Match Centre*, Recordings*, Reminders*, Profiles*, Playlists*, sign-in*, typing*, PIN* | Rules |
| Multiview*, subtitles*, what comes up over the video (messages, goals, up next, reminders, a channel that keeps stopping, TV turned off while recording)* | Rules; the imitated glass |

The screensaver isn't in it. Every page marked * gets its photo before its stage starts, and no stage is done while one of
its rows here is unchecked.

## Settings

- **Motion** gains Apple TV, the default for a new Glassio; Prime Video and Glassio's own stay. With Prime Video on, its
  outline and pinned card stay as now, with the new edges, text and corners.
- **After the update nobody's look changes by itself**: a card asks once, "Use the Apple TV look" or "Keep mine". The
  first can be undone, as presets can.
- **Page look › Classic** stays, and wins over Motion › Apple TV: cards as before, without the lift. **Poster tilt** is on with Motion › Apple TV unless switched off.
- Live TV's other designs (YouTube TV, Netflix…) aren't touched. This is the Glassio theme design.

## Approaches

1. **Shared rules first, then each screen moved onto them (chosen).** One place says how things look; screens can't drift
   apart again. The most work, and every screen is touched.
2. A preset that switches on what exists. Quick; the sizes, edges and labels stay mismatched.
3. The only look. Least to maintain; takes away Prime Video motion and themes people use.

## Limits found

- **No blur over live video.** The TV doesn't offer it, and with the player's tunneling on no app can read the picture. In
  the player, glass is imitated: a dark see-through panel with a light top edge, nearly as in the mockup. On Glassio's
  own pages the glass is real.
- Glass costs drawing time. Each page keeps to one shared glass picture (`GlassSheet`); if a page moves less smoothly
  than today, its glass becomes the imitated kind.

## Order of work

Each stage leaves Glassio working and releasable. None starts before the one before it passes its checks.

1. **Measure and try.** Record today's smoothness: down Home, along a row, the guide, the channel row. Then lift, lean
   and glass on one Home row and one channel row, on the TV. **You see it here, before the rest is built.** Stops for
   your yes.
2. **Shared rules.** Text sizes, edges, corners, selection, movement and glass in one place for Glassio (`Ds`, `Kit`) and
   the same numbers for Live TV (`LiveTheme`), a test that both agree, and one that fails on a size outside the list.
3. **Home, posters, title pages**, the top bar and the profile menu. Motion › Apple TV.
4. **Live TV:** the player, channel row and guide, then every other page in its list above.
5. **The rest of Glassio:** every other page in its list above.
6. **Finish:** the card after the update, translations, the changelog.

## What the trial showed (stage 1, built 2026-12-24)

Settings › Home › Motion › Apple TV, on Home's poster rows and the player's channel row.

| Slowest 5% of frames start at | Prime Video | Apple TV |
|---|---|---|
| Along a row of posters | 31 to 42 ms | 24 to 29 ms |
| Down Home and back | 48 to 89 ms | 61 to 101 ms |
| Along the channel row | 17 to 30 ms | 17 to 29 ms |

(Two rounds of two runs each, the same build. With the labels and the wide card back, measured once more in
one sitting: along posters 36 to 40 ms against Prime Video's 61 to 65, down Home 77 to 101 against 65 to 105, along the
channel row 31 to 40 against 36.) Lift, lean and imitated glass cost nothing to notice. Down Home varies a lot from run to run and is no
better: stage 3 has to bring it to Prime Video's or below. The selected card's shadow must be a ready picture: drawn live
it cost about 1 ms a frame.

## Checks at every stage

- Unit tests, lint, release build, `tools/smoke.py`.
- On the TV: each changed screen photographed beside its mockup or its old self; every edge of it reached with the
  remote; Black, Light, High contrast, Reduce motion, Large text, and German (the longest words).
- Smoothness no worse than stage 1's numbers (`tools/framestats.py`).
- Prime Video motion and Live TV's other designs photographed before and after: only edges, text and corners differ in
  the first, nothing in the second.

## Not in it

New pages or features, new themes, the screensaver, the phone page, Apple's font, icons or sounds.

## My calls, to correct

The date and inbox stay on Home. The Quick panel, Menu and Settings are
behind the profile button. The guide gives times for
the selected show only. The version is 5.0.
