# On demand from the provider

**Status: approved by the user on 2026-12-26 ("Yes, build it"), the test on their Stremio and Nuvio accounts included.**

Watch a film or series from the IPTV provider's own library, from More info and from the TV guide, in Glassio's player,
with progress kept in Stremio, Nuvio or both. Stremio and Nuvio stay as they are, beside it.

## Measured (2026-12-26, the user's Xtream provider, through the TV, Live TV open)

| | |
|---|---|
| Films | 32,746 entries, 30,882 different TMDB ids; every entry has one; list 12.8 MB, read in about 4.5 s |
| Series | 3,924 entries, 3,923 with a TMDB id; list 3 MB, about 2 s |
| Year in the name | films 32,740; series 1,122 (3,098 have a release date) |
| IMDb ids | none in the lists |
| Films listed more than once | 1,812, always under the very same name; no quality or language in the names |
| Episodes in the film list | 569 ("Thunderbirds - S01E15 - ..."), one id shared by up to 18 entries |
| Files | mkv 28,027, mp4 3,563, avi 1,156; the 20 looked at: 0.5 to 9.5 GB |
| Started from the middle | 18 of 20 answered 206; 2 answered HTTP 469, not explained: Live TV was open and the account allows 2 streams, so probably the limit |
| Adult mark | never set, so ages must come from TMDB |
| Details | get_vod_info 0.2-0.8 s; films give no length in seconds, episodes a wrong one (44 hours): the player's length is used |
| Compact index | about 1.4 MB for both lists |

Not known yet: whether the provider's ids are right against TMDB (only that they agree among themselves), the files'
codecs, and whether avi plays.

## Accounts (from the apps' public code)

Tried on 2026-12-26 with the user's Nuvio account: a film left part way showed in Nuvio's Continue Watching with the right
time left, a finished episode was ticked, and both came out again. **Stremio's write is untried:** Glassio isn't signed
in to Stremio on the TV used.

- Nuvio: `sync_push_watch_progress`, `p_entries` of content_id, content_type, video_id, season, episode, position and
  duration (ms), last_watched, progress_key (`tt…` or `tt…_s1e2`). Glassio already reads it, and writes watched.
- Stremio: the library item's `state` (timeOffset, duration, video_id, lastWatched, timeWatched…) through
  `datastorePut`, which Glassio already uses. A title not in the library goes in as removed + temp, as Stremio does.
  Episodes' watched marks are a bitfield over the series' list of episodes.

## Approaches

1. **The same engine and look on a screen of its own (chosen, to be approved).** Live.kt is built around a channel
   (4,600 lines); a film has none.
2. Films inside Live.kt as made-up channels, as recordings are: least new code, but every live feature then needs an
   exception, and a mistake there breaks Live TV.
3. Media3's stock player screen: quickest, but it looks like another app.

## Decisions

- **Catalogue:** both lists read as a stream in the background, kept as a compact index per playlist, again once a day.
  Home and the guide only look a title up in the index. Seasons and episodes are asked for when opened.
- **Matching:** same kind, same TMDB id, and the name or the year must agree too. Without ids: exact cleaned name and
  year, one candidate only; a series without a year only when its name is unique. Entries named SxxEyy in the film list
  are never offered as the film. No match: no button.
- **Several copies:** the first plays; the others are "Version 2…" in the player's options, tried if the first fails.
- **More info:** an "On demand" button beside Play (the main button when no Nuvio or Stremio app is installed). A film
  plays; a series opens seasons and episodes on the one you're at. Holding OK on an episode offers it too.
- **Guide:** "Watch on demand" on the show page and in the hold-OK menu. The guide's episode when it's known for sure,
  else the episode list.
- **Player:** seek, resume or start over, length, sound tracks, subtitles, next episode (card near the end). No channel
  keys, buffer or go live. Back returns to where it was opened.
- **Skipping (asked for on 2026-12-26):** a button for the opening, the recap, an episode's ending (with its preview of
  the next) and a film's credits, each "Show a button" (at first), "By itself" or "Off" in the settings. By itself, it
  shows "Watch intro" for a few seconds, to go back. The times come from TheIntroDB, then IntroDB, and AniSkip for
  anime (its own switch); a time marked on a file more than 20 s longer or shorter than this one isn't used. Only the
  title's public id, its season, episode and length are sent. None known: no button.
- **Next episode:** a card counts down 10 s from the credits, or shows for the last 30 s when they aren't marked. Off
  in the settings: it asks and waits.
- **Preload the next episode (asked for on 2026-12-26, on at first):** 3 minutes before the end the next one waits in the
  same player, which loads it once this one's file is all in: one connection at a time. About two minutes of it, less
  of very big files (a quarter of the app's memory, 112 MB at most). It then goes on with no opening. Not for one that
  resumes in its middle. When it couldn't load, the next one opens as usual.
- **Are you still watching?** After 3 episodes in a row with no button pressed (2 to 5, or never), it pauses and asks
  once the story is over (at the credits, or at the very end when their time isn't known); after 5 minutes with no answer it closes, the place kept.
- **One stream at a time:** Live TV's stream stops first. When recordings hold the account's streams, it says which.
  Failures say whether it was the connection limit, a missing file or a format the TV can't play.
- **Tracking:** position on pause, on leaving and once a minute; finished at 92%, as Continue Watching counts it. To
  every connected one of Stremio and Nuvio. Unsent ones wait on the TV and never overwrite something newer. With no
  account, or no IMDb id, it stays on the TV only.
- **Continue Watching:** one card a title; watched last on demand, OK resumes on demand.
- **Parental:** Live TV's age lock and PIN, by TMDB's age; Kids mode offers only what it already shows.
- **Settings:** their own group, "On demand", in My List and catalogs: the provider's library on or off, progress to the
  accounts, the next episode and its preloading, still watching, and each kind of skip. With no library it says so. In backups; the index
  isn't.
- **Playlists:** Xtream, and films and series inside M3U lists (tested with sample files only). MAG portals left out:
  none to test with. Trakt and Simkl aren't written to.

- **Episodes and seasons** (one screen, `VodPicker`): the series' logo and its seasons down the left, the season's
  episodes beside them. Moving along the seasons changes the episodes at once; no list behind another. A row: a 16:9
  still, number and title, length and date, two lines of story. How far it was watched is a bar on the still and
  "12 min left"; a watched one is dimmed with a tick (this TV's places, and both accounts' watched episodes, asked of
  Home's process). It opens on the episode that's on, else the first not over. Stills and stories are TMDB's (`VodSeason`),
  the provider's own when there's no key or no answer, the number when there's neither.
- **Opening**: the title's backdrop, dimmed, with its logo filling from the left as the stream loads (its name when it has
  no logo), gone at the first picture. The ring is only for loading in the middle.
- **A provider that sends slowly**: each time it runs out more is gathered before going on (6, 12, 24 s), and from the
  second time it says so.

## Order

Catalogue and matching; player; buttons and pickers; tracking and Continue Watching; settings, locks, translations. Unit
tests with each; checked on the TV in every look at the end. The account test writes one film and one episode to the
user's real accounts, then takes them out.
