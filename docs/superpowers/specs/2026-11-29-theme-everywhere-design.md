# Theme everywhere — design

Date: 2026-11-29 · Branch: more-info-redesign (work goes on its own branch)

## Intent

Glassio Yahsun has one Theme setting (Black on white, Black AMOLED, Frosted Glass, Clear, Still Glass, Dynamic
Glass), but it only reaches the dock, the icon tiles and the side menu (`Settings.applyTheme`; its comment says
"Settings keep their own look"). Every other screen uses a fixed near-black palette (`Ds` in `ui/Design.kt`), several
surfaces have their own style settings, and Live TV has 15 designs of its own. Moving from Home into a title, Settings
or Live TV feels like a different app.

The goal is what Apple TV, Prime Video and the other big streaming apps have: **one design language, set by the theme,
on every screen.** Pick Frosted Glass once and the whole app is frosted glass.

## Goals

- The chosen theme drives every screen: Home, title page, Search, Browse/Row pages, Library, Settings, dialogs and
  keyboard, Quick panel, Inbox, Welcome/What's new, Music, side menu, the screensaver's overlays, and all of Live TV
  (guide, player info bar, channel list, show page, recordings, reminders, Live TV settings, multiview, sheets).
- The same rules on every screen: one set of corner sizes (`R_CARD`, `R_CONTROL`, `R_PANEL`), one selected look, one
  lettering, red only for Live / new / in progress.
- Changing the theme changes every open screen straight away (Live TV: the next time it draws/opens, since it runs in
  its own process).
- Consistency comes from shared code, so a new screen gets it by using the shared pieces.

## Non-goals

- No new themes. No change to layouts, focus paths, motion, row bounce or other tuned behaviours: screens get
  re-skinned, not re-laid out.
- No plugin/theme-pack system (off the roadmap).
- The Live TV designs' *player/info-bar shapes* are not redesigned; only which design is the default changes.

## Anti-goals (a failure even if it works)

- Any screen still flat near-black while Frosted Glass is chosen.
- Glass that drops frames on the TV (blur everywhere at once). Glass must stay smooth on the target box.
- White text on white, or unreadable text over bright artwork in any theme.
- Losing anyone's current choices: overrides stay available.

## The three looks

The six themes are three looks; the glass themes differ only in how the glass is drawn (what `GlassPanel` already does
per style).

| Look | Themes | Ground | Panels / sheets / chips | Selected item |
|---|---|---|---|---|
| Glass | liquid (Frosted), clear, water_still (Still), water (Dynamic) | The picture behind: wallpaper on Home/Settings/Search, the title's artwork on the title page, the channel's video in Live TV; darkened with the existing scrims | `GlassPanel(style = theme)`: frosted blur (liquid), light frost (clear), sharp still glass (water_still), sharp moving glass (water) | Lifts, turns white, dark ink (today's rule) |
| Black | amoled | True black `#000` | Solid dark grey (`#1C1C1F` / `#2A2A2F`), thin white 8% rim, no blur | Lifts, turns white, dark ink |
| Light | bow (Black on white) | Off-white `#F2F2F5` | White panels with a faint shadow/rim, no blur | Lifts, turns near-black, white ink |

Constant across all three: accent red for Live/new/progress; green/red for on/off and good/bad (Light uses the
existing `GoodOnWhite` / `BadOnWhite`).

## Approach

Considered:

1. **Shared theme tokens + shared building blocks, screens moved one at a time; Live TV gets a theme-following design
   as default.** — **Chosen.** Consistency is in the code; a theme change is live; each step ships and is checked on
   the TV.
2. Recolour only (make `Ds` switch colours). Quick, but glass never reaches full-screen pages and each screen keeps
   its own drawing, so it drifts again. Rejected.
3. Redesign every screen from scratch. Cleanest, but months, and risks the tuned focus/motion behaviour. Rejected.

## How it's built

### 1. Theme tokens (Compose)

- New `ui/Theme.kt`: `data class GlassioTheme(look: Look, style: String, bg, surface, surfaceHi, ink, text2, onSel,
  selInk, rim, scrim, …)` with `enum Look { GLASS, BLACK, LIGHT }`, built from `settings.theme`.
- `LocalTheme = compositionLocalOf { … }`, provided once at the root of each window (MainActivity's content, and every
  other Compose activity: Recents, Screensaver, Camera overlays) from the settings as observable state, so a change
  recomposes everything.
- `Ds` keeps its constants (corners, accent, on/off colours) but its colour *roles* move to the theme. Each screen
  switches from `Ds.Bg` / `Ds.Surface` / `Color.White` / `Text2` literals to `LocalTheme.current.*`. `Text2` reads the
  theme (High contrast still wins).
- Theme stays "Custom" when someone has hand-picked dock/tile/menu styles (`theme == ""`): the look then follows
  `dockStyle`.

### 2. Shared building blocks (`ui/Theme.kt` or `ui/Kit.kt`)

Each draws itself for the current look; screens stop drawing their own:

- `ThemePage` — a full-screen ground: the backdrop picture + scrims for Glass (artwork given by the screen, else the
  wallpaper via `LocalGlassEnv`), black for Black, off-white for Light.
- `ThemePanel` — wraps `GlassPanel` with `style = theme`, or the solid Black/Light panel.
- `ThemeButton`, `ThemeRow` (settings/list row), `ThemeChip`, `ThemeSheet` (bottom/centre dialog), `ThemeField`
  (text field), `ThemeSwitch`, `ThemeDivider`.
- One selected modifier (`Modifier.themeSelected(focused)`): lift 6% (none with Reduce motion), white/ink swap per look,
  white outline for pictures.

### 3. Per-surface style settings

`panelStyle`, `dialogStyle`, `cardStyle`, `islandStyle`, the music widget's style and `bgClockStyle` each get a first
choice **"Follow theme"**, which becomes the default (migrated once: everyone moves to "Follow theme"; their old
choice is still in the list to pick again). Settings › Look & motion keeps these rows as overrides. `applyTheme` stops
being dock/tiles/menu-only. Its comment and the "Settings keep their own look" behaviour go.

### 4. Live TV (separate process, Java Views)

- The main process writes the theme to a small file (`files/glassio_theme`: look + style), as it does for
  `dialog_style`; Live TV reads it when it opens and on resume.
- New design `THEME` in `LiveTheme` (appended at the end of the numbering, as the code requires), first in `ORDER`,
  named "Glassio theme": its colours, focus, corners and lettering come from the file:
  - Glass: menus/guide/sheets are dark glass over the video (the Frosted look `LiveView` already draws), rim per style.
  - Black: solid black guide and panels.
  - Light: white guide rows and panels, dark text, near-black focus with white text; the video stays as it is.
- Migration: everyone's Live TV design becomes "Glassio theme" once. The other designs stay in the list (and as
  Custom's sources) for anyone who wants one.
- Live TV's hard-coded colours outside `LiveTheme` (`LiveView`, `LiveShowPage`, `LiveOverlay`, settings pages,
  `LiveSheet`, `LiveTextEntry`, recordings/reminders pages, multiview, rail) move to `LiveTheme` getters so the Light
  look reaches them.

### 5. Order of work (one step at a time, each built, installed and checked on the TV)

1. Tokens, `LocalTheme`, building blocks, the settings migration ("Follow theme").
2. Settings screen.
3. Title page (artwork as the glass ground).
4. Search, Browse/Row pages, Library.
5. Dialogs and keyboard (modern dialogs, `Dialogs.kt`), Quick panel, Inbox, Welcome/What's new, Handoff.
6. Home's remaining pieces: hero text/buttons, open card, Music, widgets, clock, side menu (already themed; checked).
7. Screensaver overlays.
8. Live TV: the file, the `THEME` design, then its pages.
9. A pass across every screen in all six themes; CHANGELOG section; release.

## Settings options

- Look & motion › Theme (exists) now says it styles the whole app.
- Each per-surface override has "Follow theme" (new, default).
- Live TV › Design: "Glassio theme" (new, default).

## Builder's calls (decided here, change if needed)

- **Light look on artwork pages:** the title page's artwork sits at the top and fades into the off-white page (not
  white text over the picture). Hero/Home artwork keeps its dark scrim for its own text in all looks.
- **Glass performance:** only panels on screen blur; full-screen grounds use the already-blurred backdrop copy
  (`blurredBackdrop` / `VideoFrames`), never a live blur per panel stacked on another.
- **Text over glass:** the existing scrims plus the panel's darken keep white text readable; High contrast adds solid
  backing (as today).
- **Status colours** stay fixed in every look (red accent, green on).

## Left to the builder

Exact token values per look beyond those above, the names of the building blocks, how `LiveTheme` reads the file
(polling on resume is fine), and splitting the work across releases (each release gets its CHANGELOG section, published
with `tools/release.sh`).
