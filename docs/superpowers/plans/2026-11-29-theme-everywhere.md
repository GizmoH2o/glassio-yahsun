# Theme Everywhere Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The chosen theme (Black on white, Black AMOLED, Frosted Glass, Clear, Still Glass, Dynamic Glass) styles every screen of Glassio Yahsun, Live TV included.

**Architecture:** A pure `themeFor(...)` turns the settings into a `GlassioTheme` (look + colour roles) provided through `LocalTheme` at every Compose root. A small kit of themed building blocks (`ui/Kit.kt`) replaces each screen's own drawing. Live TV (own process, Java Views) reads the look from a file the main process writes, and its "Glassio 3" design becomes "Glassio theme", whose colours come from that file.

**Tech Stack:** Kotlin + Jetpack Compose (TV), Java Views (Live TV), JUnit 4 unit tests (`app/src/test`), Gradle, adb to the TV at 192.168.1.107:5555.

**Spec:** `docs/superpowers/specs/2026-11-29-theme-everywhere-design.md`

## Global Constraints

- Themes and their keys: `bow` (Black on white), `amoled` (Black AMOLED), `liquid` (Frosted Glass), `clear` (Clear), `water_still` (Still Glass), `water` (Dynamic Glass). `theme == ""` means Custom: the look follows `dockStyle`.
- Three looks: GLASS = liquid/clear/water_still/water; BLACK = amoled; LIGHT = bow.
- Token values:
  - GLASS: bg `0xFF0B0B0D` (under the picture), surface `0x1FFFFFFF`, surfaceHi `0x33FFFFFF`, ink white, text2 `0xFFB3B3B8`, sel white, selInk `0xFF0B0B0D`, rim `0x1AFFFFFF`.
  - BLACK: bg `0xFF000000`, surface `0xFF1C1C1F`, surfaceHi `0xFF2A2A2F`, ink white, text2 `0xFFB3B3B8`, sel white, selInk `0xFF0B0B0D`, rim `0x14FFFFFF`.
  - LIGHT: bg `0xFFF2F2F5`, surface `0xFFFFFFFF`, surfaceHi `0xFFE5E5EA`, ink `0xFF111114`, text2 `0xFF5A5A60`, sel `0xFF111114`, selInk white, rim `0x14000000`.
- High contrast: text2 becomes `0xFFEDEDF0` on GLASS/BLACK and `0xFF000000` on LIGHT.
- Fixed in every look: accent red (settings accent) only for Live/new/in progress; `Ds.On`, `Ds.Good`/`Ds.Bad` (LIGHT uses `Ds.GoodOnWhite`/`Ds.BadOnWhite`); corners `Ds.R_CARD` 6, `Ds.R_CONTROL` 9, `Ds.R_PANEL` 14.
- Selected: lift 1.06 (none with Reduce motion), sel/selInk swap; pictures get an outline in `ink`.
- No layout, focus-path or motion changes. Screens are re-skinned only.
- Glass blur: only on-screen panels blur (`GlassPanel`); full-screen grounds use the already-blurred backdrop copy.
- Every new behaviour has a Settings option (project rule). "Follow theme" is the default for each override.
- Commit as GizmoH2o (repo-local git config). Commit, push and release only when the user asks. Install and test on the TV without asking; afterwards put Live TV back on the channel it was on.
- Release: bump `versionCode`/`versionName` in `app/build.gradle.kts` (now 51 / 3.10.1 → 52 / 3.11.0), add a `## 3.11.0 — <date>` CHANGELOG.md section (one line per bullet), no notes in README.

**Deviation from spec, flagged for the user:** the spec adds a new Live TV design number `THEME`. The existing `CINEMA` design ("Glassio 3") is already "the home screen's design", is the default for new installs, and backs Settings › "Live TV matches Glassio". This plan makes `CINEMA` the theme-following design (renamed "Glassio theme") instead of adding a near-duplicate. The user-facing result is the same as the spec.

## Review Focus

1. Custom theme (`theme == ""`, dock/tiles/menu picked one by one): the look must follow `dockStyle`, not fall back to GLASS. Test in Task 1.
2. High contrast with Black on white: secondary text must turn black, not near-white on off-white. Test in Task 1.
3. Live TV opened with no `glassio_theme` file (old install, first run) or a garbage one: GLASS look, no crash. Test in Task 9.
4. Theme changed in the main app while Live TV's process is alive: Live TV picks it up on its next resume/redraw. Test in Task 9 (file-age check).
5. Title page in a GLASS look with no artwork: the ground falls back to the wallpaper backdrop, never a see-through page. Checked on the TV in Task 5.

---

### Task 1: Theme tokens and `LocalTheme`

**Files:**
- Create: `app/src/main/java/com/glasslauncher/tv/ui/Theme.kt`
- Modify: `app/src/main/java/com/glasslauncher/tv/ui/Design.kt` (`Text2` reads `LocalTheme`)
- Modify: `MainActivity.kt`, `RecentsActivity.kt`, `saver/GlassDreamService.kt`, `saver/ScreensaverActivity.kt` (provide `LocalTheme` inside each `GlassType { … }`)
- Test: `app/src/test/java/com/glasslauncher/tv/ui/ThemeTest.kt`

**Interfaces:**
- Produces:
  - `enum class Look { GLASS, BLACK, LIGHT }`
  - `fun lookOf(theme: String, dockStyle: String): Look`: if `theme` is blank, use `dockStyle`; `"bow"` → LIGHT, `"amoled"` → BLACK, anything else → GLASS.
  - `@Immutable data class GlassioTheme(val look: Look, val style: String, val bg: Color, val surface: Color, val surfaceHi: Color, val ink: Color, val text2: Color, val sel: Color, val selInk: Color, val rim: Color)`, plus `val glass get() = look == Look.GLASS` and `val light get() = look == Look.LIGHT`.
  - `fun themeFor(theme: String, dockStyle: String, highContrast: Boolean): GlassioTheme`. `style` is the theme key (or `dockStyle` when Custom); the values come from Global Constraints.
  - `val LocalTheme = staticCompositionLocalOf { themeFor("water_still", "water_still", false) }`
  - `@Composable fun ProvideTheme(settings: Settings, content: @Composable () -> Unit)`. Settings reads are observable (`rev` state), so a theme change recomposes.

- [ ] **Step 1: Write the failing tests** in `ThemeTest`:
  - `lookOf("liquid","bow") == GLASS`; `lookOf("bow","liquid") == LIGHT`; `lookOf("amoled","x") == BLACK`; `lookOf("water","x") == GLASS`
  - `lookOf("", "bow") == LIGHT` and `lookOf("", "amoled") == BLACK` (Review Focus 1)
  - `themeFor("bow","clear",false).bg == Color(0xFFF2F2F5)` and `.selInk == Color.White`
  - `themeFor("amoled","clear",false).bg == Color(0xFF000000)`
  - `themeFor("bow","clear",true).text2 == Color(0xFF000000)` and `themeFor("liquid","liquid",true).text2 == Color(0xFFEDEDF0)` (Review Focus 2)
  - `themeFor("", "water", false).style == "water"`
- [ ] **Step 2:** Run `./gradlew :app:testReleaseUnitTest --tests "com.glasslauncher.tv.ui.ThemeTest" --console=plain`. Expected: FAIL (unresolved `lookOf`).
- [ ] **Step 3:** Implement `Theme.kt` as in Interfaces. Change `Text2` in `Design.kt` to `LocalTheme.current.text2`. Wrap each root's content in `ProvideTheme(app.settings) { … }` inside its existing `GlassType`.
- [ ] **Step 4:** Run the same test command. Expected: PASS. Then run `./gradlew :app:testReleaseUnitTest --console=plain`. Expected: BUILD SUCCESSFUL.
- [ ] **Step 5:** Commit `ui/Theme.kt`, `Design.kt`, the four roots and `ThemeTest.kt` with the message "Theme tokens shared by every screen (LocalTheme)".

### Task 2: "Follow theme" settings, theme file for Live TV, migration

**Files:**
- Modify: `app/src/main/java/com/glasslauncher/tv/data/Settings.kt` (`applyTheme`, `panelStyle`, `cardStyle`, `dialogStyle`, `bgClockStyle`, `islandStyle`, new `writeThemeFile`, new `migrateThemeEverywhere`)
- Modify: `app/src/main/java/com/glasslauncher/tv/GlassApp.kt` (`onCreate`: call `settings.migrateThemeEverywhere()`, then `settings.writeThemeFile()`)
- Modify: the readers of those settings (`SettingsScreen.kt`, `IconPicker.kt`, `HomeScreen.kt`, `HomePage.kt`, `Music.kt`, `BackgroundExtras.kt`, `SaverContent.kt`, `MainActivity.kt`, `HomeProfiles.kt`) to resolve "theme" through `resolveStyle`
- Test: `app/src/test/java/com/glasslauncher/tv/ui/ThemeTest.kt` (add cases)

**Interfaces:**
- Consumes: `GlassioTheme`, `themeFor` (Task 1).
- Produces:
  - `fun resolveStyle(choice: String, t: GlassioTheme): String` (in `Theme.kt`). `"theme"` → `t.style` for GLASS, `"amoled"` for BLACK, `"bow"` for LIGHT; any other choice is returned unchanged.
  - `fun themeFileText(t: GlassioTheme): String` (in `Theme.kt`). Format: `"<look lowercase>,<style>"`, e.g. `"glass,liquid"`, `"light,bow"`.
  - `Settings.writeThemeFile()` writes `themeFileText(...)` to `filesDir/glassio_theme`. Called from `applyTheme`, from the dock/tile/menu style setters when they set `theme = ""`, and from the `highContrast` setter.
  - `Settings.migrateThemeEverywhere()`, guarded by boolean key `themeEverywhereV1`. It sets `panelStyle`, `cardStyle` and `bgClockStyle` to `"theme"`, and `dialogStyle` to `"theme"` unless it is `"classic"`. It also calls `com.glasslauncher.tv.live.LiveHome.setMatchGlassio(ctx, true)` once (that call keeps the old Live TV design in `live-theme-before.txt`).
  - Defaults change to `"theme"` for `panelStyle`, `cardStyle` and `dialogStyle`. The `applyTheme` comment drops "Settings keep their own look".

- [ ] **Step 1: Write the failing tests:**
  - `resolveStyle("theme", themeFor("clear","clear",false)) == "clear"`
  - `resolveStyle("theme", themeFor("bow","clear",false)) == "bow"`
  - `resolveStyle("amoled", themeFor("liquid","liquid",false)) == "amoled"`
  - `themeFileText(themeFor("liquid","liquid",false)) == "glass,liquid"`
  - `themeFileText(themeFor("", "amoled", false)) == "black,amoled"`
- [ ] **Step 2:** Run the `ThemeTest` command from Task 1. Expected: FAIL.
- [ ] **Step 3:** Implement as in Interfaces. Each reader that today does `when (st.panelStyle)` (and so on) first calls `resolveStyle(st.panelStyle, LocalTheme.current)`. The `dialogStyle` reader treats `"theme"` as modern. Add `SettingsKeysTest` entries if that test lists keys.
- [ ] **Step 4:** Run the full unit tests. Expected: BUILD SUCCESSFUL.
- [ ] **Step 5:** Commit with the message "Overrides follow the theme by default; the theme reaches Live TV in a file".

### Task 3: Themed building blocks

**Files:**
- Create: `app/src/main/java/com/glasslauncher/tv/ui/Kit.kt`
- Test: `app/src/test/java/com/glasslauncher/tv/ui/ThemeTest.kt` (add cases)

**Interfaces:**
- Consumes: `LocalTheme`, `GlassPanel(style=…)`, `LocalGlassEnv`, `Scrims`, `LocalReduceMotion`, `Ds.R_*`.
- Produces (every size is in the screen's scale `s`, the convention all screens use):
  - `fun selColors(t: GlassioTheme, focused: Boolean): Pair<Color, Color>` (pure, background to text). Focused → `t.sel` to `t.selInk`; resting → `t.surface` to `t.ink`.
  - `fun Modifier.themeSelected(focused: Boolean, picture: Boolean = false): Modifier`: lift 1.06 unless Reduce motion; for a picture, a 2·s dp outline in `ink` when focused.
  - `@Composable fun ThemePage(art: ImageBitmap? = null, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit)`. GLASS: `art`, else the wallpaper backdrop from `LocalGlassEnv`, blurred for `liquid`/`clear` and sharp for `water*`, under `Scrims`. BLACK/LIGHT: a flat `t.bg`.
  - `@Composable fun ThemePanel(modifier: Modifier = Modifier, radius: Dp, darken: Float = 0f, content: @Composable BoxScope.() -> Unit)`. GLASS → `GlassPanel(style = t.style, …)`; BLACK → `t.surface` + `t.rim` border; LIGHT → `t.surface` + `t.rim` border + 1 dp shadow.
  - `ThemeButton(text: String, s: Float, modifier: Modifier = Modifier, icon: (@Composable () -> Unit)? = null, onClick: () -> Unit)`, `ThemeRow(title: String, value: String?, s: Float, modifier: Modifier = Modifier, onClick: () -> Unit)`, `ThemeChip(text: String, s: Float, modifier: Modifier = Modifier)`, `ThemeSheet(s: Float, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit)`, `ThemeField(value: String, s: Float, focused: Boolean, modifier: Modifier = Modifier)`, `ThemeSwitch(on: Boolean, s: Float)`, `ThemeDivider(s: Float)`. Each uses `selColors` and `themeSelected`.

- [ ] **Step 1: Write the failing tests:** `selColors(themeFor("bow","bow",false), true) == Color(0xFF111114) to Color.White`; `selColors(themeFor("amoled","amoled",false), false).second == Color.White`.
- [ ] **Step 2:** Run the tests. Expected: FAIL.
- [ ] **Step 3:** Implement `Kit.kt`. Lift each control's look from the closest existing one: `ThemeRow` from the settings rows in `SettingsScreen.kt` and `ThemeSheet` from `ModernDialogs.kt`, so the shapes stay as users know them.
- [ ] **Step 4:** Run the unit tests (expected PASS), then `./gradlew :app:assembleRelease --console=plain` (expected BUILD SUCCESSFUL).
- [ ] **Step 5:** Commit with the message "Themed building blocks: page, panel, button, row, chip, sheet, field, switch".

### Tasks 4–8: Screens move to the theme

The same steps for each task:

- [ ] **Step 1:** In each listed file, replace `Ds.Bg`, `Ds.Surface`, `Ds.SurfaceHi`, `Ds.Ink`, `Ds.InkSoft`, `Ds.Glass` and the literal text colours (`Color.White` for text, `Color(0xFFB3B3B8)`, the screen's own near-blacks) with `LocalTheme.current.*`. Replace the screen's own backgrounds, buttons, rows and sheets with the Task 3 blocks. Keep picture scrims and white text *over artwork* as they are.
- [ ] **Step 2:** Check: `grep -nE "Ds\.(Bg|Surface|SurfaceHi|Ink|InkSoft|Glass)\b" <files>` returns nothing.
- [ ] **Step 3:** Run `./gradlew :app:assembleRelease --console=plain`. Expected: BUILD SUCCESSFUL. Run the unit tests. Expected: PASS.
- [ ] **Step 4:** Install on the TV: `adb connect 192.168.1.107:5555 && adb -s 192.168.1.107:5555 install -r app/build/outputs/apk/release/app-release.apk`. Open the task's screens in Frosted Glass, Black AMOLED and Black on white (side menu › Themes) and take a screenshot of each with `adb -s 192.168.1.107:5555 exec-out screencap -p > <scratchpad>/<screen>-<theme>.png`. Expected: the ground and panels match the look, all text is readable, and the selection reads clearly.
- [ ] **Step 5:** Commit with the message "<Screens> follow the theme".

| Task | Files (`app/src/main/java/com/glasslauncher/tv/ui/`) | Notes |
|---|---|---|
| 4 Settings | `SettingsScreen.kt` (page at line ~1653 uses `ThemePage`), `IconPicker.kt` | The "Settings background" row lists "Follow theme" first. |
| 5 Title page | `TitlePage.kt` | `ThemePage(art = baked picture)`. In GLASS the artwork is the glass ground. In LIGHT the artwork sits at the top and fades into `t.bg` (`bakeTitlePicture`'s fade colour becomes `t.bg`). `pageTint` only applies in GLASS/BLACK. Review Focus 5: no artwork in GLASS → the wallpaper. |
| 6 Browse | `SearchPage.kt`, `BrowsePage.kt`, `RowPage.kt`, `LibraryScreen.kt`, `CollectionMenu.kt`, `PopMenu.kt` | The search keyboard keys use `ThemeButton`'s colours. |
| 7 Dialogs and panels | `Dialogs.kt`, `ModernDialogs.kt`, `QuickPanel.kt`, `Inbox.kt`, `Welcome.kt`, `Handoff.kt`, `Gates.kt`, `AppLock.kt` | `ThemeSheet` everywhere. Classic dialogs are left as the system draws them. |
| 8 Home and saver | `HomePage.kt`, `HomeScreen.kt` (open card: `cardStyle` via `resolveStyle`; LIGHT card = `t.surface`), `Music.kt`, `WidgetCards.kt`, `Clock.kt`, `SideMenu.kt` (check only), `Opening.kt`, `BackdropTint.kt` (tint only in GLASS/BLACK), `KidsHome.kt`, `TabBar.kt`, `LiveScreens.kt` (Compose Live/Following/Today screens), `MiniLive.kt`, `HueUi.kt`, `Camera.kt`, `RecentsActivity.kt`'s UI, `saver/SaverContent.kt` (overlay chips and the info panel) | The hero keeps its dark scrim and white text in every look. |

### Task 9: Live TV reads the theme ("Glassio theme")

**Files:**
- Modify: `app/src/main/java/com/glasslauncher/tv/live/LiveTheme.java`
- Test: `app/src/test/java/com/glasslauncher/tv/live/LiveThemeLookTest.kt`

**Interfaces:**
- Consumes: the `filesDir/glassio_theme` file (Task 2), with format `"<glass|black|light>,<style>"`.
- Produces:
  - `static final int LOOK_GLASS = 0, LOOK_BLACK = 1, LOOK_LIGHT = 2;` and `static volatile int look = LOOK_GLASS;` (Task 10 reads it). Also `static volatile String glassStyle = "water_still";`.
  - `static int lookOf(String fileText)` (pure). It returns the look for `"light,…"`/`"black,…"`, and LOOK_GLASS for `"glass,…"`, null, empty or garbage.
  - `static String styleOf(String fileText)` (pure). It returns the second field, or `"water_still"` when there is none.
  - `static boolean themeChanged(Context c)`: the `glassio_theme` file's age differs from the age at the last read (mirroring `changedElsewhere`).
  - `CINEMA` now takes its colours from `look` in `colors()` and `focus()`:
    - GLASS: today's CINEMA greys, plus `rim = 0x1AFFFFFF`.
    - BLACK: `bg = bgTop = 0xFF000000`, cells `0xFF2A2A2F` / `0xFF1C1C1F` / `0xFF141416`.
    - LIGHT: `bg = bgTop = 0xFFF2F2F5`, `surface = 0x14000000`, cellNow `0xFFFFFFFF`, cellLater `0xFFEAEAEE`, cellPast `0xFFDCDCE0`, rim `0x14000000`; focus `tile = 0xFF111114`, `ink = 0xFFFFFFFF`, `text = 0xFF3A3A40`.
  - `glassio()` stays true for CINEMA. `sheet()` returns `0xF8FFFFFF` and `sheetRim()` returns `0x14000000` when `look == LOOK_LIGHT`.
  - `styleName(CINEMA)` becomes "Glassio theme" in every language branch (the `Ui.tr` translations), and `styleAbout(CINEMA)` says it follows Glassio's theme.
  - `load(c)` reads the file into `look`/`glassStyle`. Wherever Live TV already calls `changedElsewhere`, it also checks `themeChanged`, then calls `load(c)` and invalidates.

- [ ] **Step 1: Write the failing tests:** `lookOf("light,bow") == LOOK_LIGHT`, `lookOf("black,amoled") == LOOK_BLACK`, `lookOf("glass,liquid") == LOOK_GLASS`, `lookOf(null) == LOOK_GLASS`, `lookOf("") == LOOK_GLASS`, `lookOf("%%%") == LOOK_GLASS` (Review Focus 3), `styleOf("glass,clear") == "clear"`, `styleOf("glass") == "water_still"`.
- [ ] **Step 2:** Run `./gradlew :app:testReleaseUnitTest --tests "com.glasslauncher.tv.live.LiveThemeLookTest" --console=plain`. Expected: FAIL.
- [ ] **Step 3:** Implement as in Interfaces.
- [ ] **Step 4:** Run the full unit tests. Expected: PASS (`LiveDesignsTest` is unchanged: CINEMA is not a code source).
- [ ] **Step 5:** Build, install, open Live TV in each look and screenshot the guide. Then switch the theme on Home, return to Live TV, and check the guide changed without force-stopping (Review Focus 4). Put Live TV back on its channel.
- [ ] **Step 6:** Commit with the message "Live TV's Glassio theme design follows the app's theme".

### Task 10: Live TV pages readable in every look

**Files:**
- Modify: `live/LiveTheme.java` (new getters), then `LiveOverlay.java`, `LiveView.java`, `LiveSettingsGallery.java`, `LiveShowPage.java`, `LiveSettingsPages.java`, `LiveRail.java`, `LiveSettingsHome.java`, `ReminderActivity.java`, `LiveRemindersPage.java`, `LiveTextEntry.java`, `LiveSettings.java`, `LiveSearch.java`, `LivePlaylistsPage.java`, `Multiview.java`, `LiveSheet.java`, `LiveRecordingsPage.java`, `LiveDialog.java`
- Test: `app/src/test/java/com/glasslauncher/tv/live/LiveThemeLookTest.kt` (add cases)

**Interfaces:**
- Consumes: `LiveTheme.look` (Task 9).
- Produces: `static int fg()` (text on the page: `0xFF111114` in LIGHT, else `0xFFF5F5F7`), `static int fg2()` (`0xFF5A5A60` in LIGHT, else `0xFFB3B3B8`) and `static int fgOver()` (text over video or art: always white).

- [ ] **Step 1: Write the failing tests:** set `LiveTheme.look = LOOK_LIGHT`, then `fg() == 0xFF111114.toInt()`; set `LiveTheme.look = LOOK_GLASS`, then `fg() == 0xFFF5F5F7.toInt()`; `fgOver()` is white in both.
- [ ] **Step 2:** Run the tests. Expected: FAIL.
- [ ] **Step 3:** In each file, change text drawn on page, guide, panel or sheet backgrounds from `Color.WHITE`/`0xFFFFFFFF`/`0xFFF5F5F7` to `fg()`, and quieter text to `fg2()`. Text over video (the info bar's fade, the player, multiview tiles) changes to `fgOver()`. Leave text on a focused tile as `LiveTheme.ink`.
- [ ] **Step 4:** Run the unit tests (expected PASS) and the build. Install, then screenshot in LIGHT: guide, channel list, show page, recordings, reminders, Live TV settings, a sheet, the text entry and multiview. Expected: no white-on-white anywhere. Repeat a quick pass in GLASS and BLACK. Put Live TV back on its channel.
- [ ] **Step 5:** Commit with the message "Live TV's pages read in the light look".

### Task 11: Settings wording, all-themes pass, changelog

**Files:**
- Modify: `ui/SettingsScreen.kt` (the Theme row's subtitle becomes "Styles the whole app, Live TV included". Each override row offers "Follow theme" first, via `styleName("theme")` → "Follow theme". The "Live TV matches Glassio" row is renamed "Live TV follows the theme".)
- Modify: `CHANGELOG.md`, `app/build.gradle.kts` (52 / 3.11.0)

- [ ] **Step 1:** Make the wording changes and build.
- [ ] **Step 2:** On the TV, walk Home → a title page → Search → Library → Settings → a dialog → Quick panel → Live TV guide in each of the six themes, saving a screenshot of each screen to the scratchpad. Expected: every screen is in the theme's look, with none flat near-black under a glass theme.
- [ ] **Step 3:** Run the frame-time check on the title page and Settings in Frosted Glass and Dynamic Glass with `tools/jank.sh`, the existing frame check (run through bash with `TV` set). Expected: no worse than Home's figures.
- [ ] **Step 4:** Add the CHANGELOG section `## 3.11.0 — <date>` with one-line bullets: the theme now styles the whole app; Black on white is a full light mode; Live TV's "Glassio theme" design; "Follow theme" for each override. Bump the version.
- [ ] **Step 5:** Commit with the message "Glassio Yahsun 3.11.0". Release with `tools/release.sh` only when the user asks.
