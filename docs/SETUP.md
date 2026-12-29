[← Glassio Yahsun](../README.md)

# Setup

## Install by hand

1. Download `GlassioYahsun-x.y.z.apk` from [Releases](https://github.com/GizmoH2o/glassio-yahsun/releases).
2. Install it on the TV: with a USB stick, or from a computer:
   ```sh
   adb connect <tv-ip>:5555
   adb install -r GlassioYahsun-x.y.z.apk
   ```
3. Open **Glassio** from the TV's apps.

Glassio needs Android 9 or newer.

Glassio Yahsun installs as **com.glassioyahsun.tv**, its own app beside the original Glassio (com.glasslauncher.tv), so
both can be on one TV. Versions up to 2.3 used the original's name: moving from one of those, make a backup there
(Settings › Accounts and system › Back up and restore › *Back up settings*), install this one, restore the backup in it (Settings › Accounts and system › Back up and restore › *Restore a
backup*), then uninstall the old one.

## Make it your home screen (Home button)

Google TV always sends the Home button to its own launcher, so Glass uses an accessibility service to catch it.

1. Settings › **Accounts and system** › Home button and TV access › *Turn on the accessibility service* → choose **Glassio** → On.
2. Recommended — so Android keeps the service on after updates, and so Glass can start the TV screensaver and read Nuvio's
   progress, run once from a computer:
   ```sh
   adb shell pm grant com.glassioyahsun.tv android.permission.WRITE_SECURE_SETTINGS
   ```
3. The first time Glass uses the TV's own adb (TV screensaver, Continue Watching, silent updates) the TV asks
   **"Allow USB debugging?"** for Glassio: tick **Always allow** and choose **Allow**. *Network debugging* must be
   on (Settings → System → Developer options).

## Catalogs (Nuvio and Stremio add-ons)
- **Settings › My List and catalogs › Catalogs › Add add-ons from my phone (QR)**: scan the code with your phone (same Wi-Fi), paste manifest
  links (`https://…/manifest.json`) and, optionally, your TMDB token.
- Or **Connect to Nuvio**: in Nuvio open *Add-ons → Manage from phone* first, then press Connect.
- Or turn on **Add-ons from my Nuvio account** / **Add-ons from my Stremio account** (signed in to that account): its add-ons join the list; one already here isn't added twice.
- Choose the catalogs you want; *Refresh catalogs* reloads them.

## TMDB token (logos, full-size art, synopsis language, ratings, gallery)
1. Create a free account at [themoviedb.org](https://www.themoviedb.org/) → Settings → API → copy the **API Read Access Token**.
2. Settings › Accounts and system › Accounts › **TMDB token** (or paste it on the phone page).
3. Settings › Home › Big picture › **Synopsis language**: 24 languages (English, Arabic, French, Spanish, German, Italian,
   Portuguese, Turkish, Russian, Persian, Hindi, Japanese, Korean, Chinese …). English is used when a title has no text in that language.

## Continue Watching
- Works with **Nuvio Legacy**: Nuvio Legacy writes what you play (title, episode, how far) to the TV's log, and Glassio
  reads that log through the TV's own debugging connection (ADB, see below). Nothing leaves the TV.
- **Trakt**: Settings › Accounts and system › Accounts › *Connect Trakt account* shows a short code; enter it at trakt.tv/activate on
  your phone (no password on the TV). What you pause in any app that scrobbles to Trakt — the official Nuvio app,
  Nuvio Arc, Re-Shaped, Stremio, Kodi… — then shows up too (synced every few minutes and when you come back to Glassio).
  Removing a Trakt title here removes it on Trakt as well.
- **The official Nuvio app** and **Stremio**: sign in to the same account here (Settings › Accounts and system › Accounts) and what you're watching there shows up, read from the account every few minutes and when you come back to Glassio.
- Nuvio Arc and Re-Shaped don't write the Legacy log, so for them use Trakt.
- **Other video apps**: some keep a list of what you're watching for the TV (AIOStreams, VLC, and Stremio when you're not signed in to it in Glassio); Glassio shows it, and OK opens that very title. Reading those lists needs TV access (ADB) once. Any other app (SmartTube, Kodi, Plex…) is followed while it plays, so what you leave partway joins the row; OK opens the same video in SmartTube, or the app. A switch each in Settings › Home › **Continue Watching**. Netflix and others that don't say what they play can't be shown.
- Settings › Home › **Continue Watching**: at the start / mixed / off, how many slides lead, open on what you just watched, progress bar, clear the list.
- Each card is tagged **Nuvio** or **Stremio**, and OK opens it in that app. A series shows the furthest episode you've
  reached, as Nuvio resumes it.
- Hold OK on a card to open it in your other app, mark it watched (on the Nuvio account, on Trakt, or a film in
  Stremio) or take it out of the row.
- A title leaves the list when you finish it (past 92 %) or remove it.

## TV access (ADB) — one-time setup
Continue Watching, *Make Aerial Views the TV screensaver*, starting the screensaver and silent updates use the TV's own
debugging connection (Glassio talks to it on the TV itself, like Nuvio TV Relay). Settings › Accounts and system › **Home button and TV access** walks you through it:
1. **Open About** → press OK on *Android TV OS build* (or *Build*) **7 times** until it says you are a developer.
2. **Open Developer options** → turn on **USB debugging** (on some TVs also *Network debugging* / *ADB over network*).
3. **Allow Glassio** → the TV asks *Allow USB debugging?* → tick **Always allow from this computer** → OK. Asked only once.
The rows show what is already done (Developer options on, USB debugging on, Glassio allowed).

## Icons
**One app**
- On the home screen, hold **OK** on the app → **Change icon**, then pick from:
  Suggested, the Apple TV icons (default / dark / white / clear), any installed icon pack,
  a photo saved on the TV, a link to a PNG, your phone (Settings › Remote and devices › Phone remote), or back to the original.

**Icon packs (all apps at once)**
1. The [Projectivy Icon Pack](https://github.com/SicMundus86/ProjectivyIconPack) by SicMundus86 is used by itself once it's on the TV: Settings › Home › Apps and icons › *Get the Projectivy icon pack* installs it.
   For another, install any Android TV icon pack from Google Play (Settings › Home › Apps and icons › *Find icon packs on Google Play* opens the search). ADW / Nova / Blueprint packs work too.
2. Settings › Home › Apps and icons › **Icon pack** → choose it, or *None* for the apps' own. Every app takes the pack's icon; single apps can still be changed.

**Many icons from files**
- Copy `<package>.png` files (for example `com.netflix.ninja.png`) into the icon folder shown in
  Settings › Home › Apps and icons, then press **Import icons from the icon folder**.

**Apps folder**: Settings › Home › Apps and icons › *Show Apps folder* (or hold OK on it → *Hide from the apps row*).

Its look: Settings › Home › Apps and icons (folder and settings background, icon style) and
the same page (colour on focus, plate light/dark, bounce, lift).

## Weather
Settings › Look › Clock and weather › **Weather** (everything / temperature + sky / temperature + city / temperature / off),
**Weather city** (English or Arabic name; the place found is shown next to it), Fahrenheit.

## Screensaver
**Recommended: [Aerial Views](https://play.google.com/store/apps/details?id=com.neilturner.aerialviews)**, the best
screensaver with Glassio: Apple, Amazon and your own 4K videos, clock and info overlays, free.

1. Settings › Accounts and system › **Screensaver** › **Install Aerial Views** (opens Google Play).
2. Back in Glassio: **Make Aerial Views the TV screensaver**. The first time the TV asks to allow USB debugging
   for Glassio: choose *Always allow*. (By hand: `adb shell settings put secure screensaver_components com.neilturner.aerialviews/.ui.screensaver.DreamActivity`.)
3. *Type* is set to **TV screensaver**. *Open Aerial Views settings* picks videos, clock and overlays.
4. *Start after* (idle time on the launcher) and **Back on the home screen starts it**.

Without Aerial Views: *Type* → Apple aerial videos (streamed by Glassio) or posters with logos, and *Add video link* for your own .mp4 / .mov.

## Performance
Settings › Accounts and system › **Performance** › *Mode*: **Auto** (default: picked for the TV from its memory and graphics chip,
e.g. a 2 GB TCL gets Performance, a Google TV Streamer gets Balanced), *Performance*, *Balanced*, *Quality*.
Each setting can be changed on its own (the mode then shows *Custom*):
- **Glass detail**: resolution of the picture the glass bends (480 px, or 720 px for crisper glass).
- Picture quality, slide transition, glass refraction.

In Settings, OK on a row shows its choices with the current one marked; moving along the list never changes a value by accident.

## Artwork
Settings › Home › Big picture › **Artwork**: Main (TMDB), Second picture, Highest resolution, or the add-on's own picture.
For one title: on the big picture **hold OK** on Play (or press Menu) to switch to its next picture; Glassio remembers it
(*Reset pictures picked per title* undoes all of them).

## Home Assistant
Glass posts JSON to a Home Assistant **webhook** every time you open a title from the home screen:

```json
{ "event": "launch", "title": "Severance", "type": "series", "id": "tt11280740", "app": "space.nuvio.nativelegacy" }
```

**1. Create the automation** (Settings → Automations → Create → Edit in YAML):

```yaml
alias: Glassio – title opened
mode: queued
triggers:
  - trigger: webhook
    webhook_id: glass_launcher_CHANGE_ME   # pick a long random id
    allowed_methods: [POST]
    local_only: true
actions:
  # Re-fire as an event other automations can use
  - event: glass_launcher
    event_data:
      title: "{{ trigger.json.title }}"
      type: "{{ trigger.json.type }}"
      id: "{{ trigger.json.id }}"
  # Example: movie time
  - if: "{{ trigger.json.event == 'launch' }}"
    then:
      - action: light.turn_off
        target: { area_id: living_room }
```

**2. Give Glass the URL**: `http://<home-assistant-ip>:8123/api/webhook/glass_launcher_CHANGE_ME`
- Settings › Remote and devices › Home Assistant › **Home Assistant webhook**, or paste it on the phone page (Catalogs → *Add add-ons from my phone*).
- Turn on **Tell Home Assistant when a title opens**, then **Send a test event** (sends `{"event":"test"}`).

Use the IP address of Home Assistant (the TV may not resolve `homeassistant.local`). `local_only: true` keeps the webhook
on your home network.

## Updates
Glass checks this repository's latest release at start and every 12 hours. An **Update x.y.z** pill appears next to the
clock with a small banner of what's new: go up to it and press **OK** to download and install right there (or Settings › Accounts and system ›
**Updates and about › Install update**). With "Allow USB debugging" accepted, the update is
silent and Glass reopens by itself; otherwise Android asks you to confirm (allow *Install unknown apps* for Glassio).

Releases from 2.1.1 on are signed with the same key, so they install over each other (2.1.0 used another: uninstall it once).

## Troubleshooting
- Everything that fails quietly (network, Trakt, the TV's adb, opening a title in Nuvio) is logged under one tag:
  `adb logcat -s Glassio`.
- Settings snapshot: `adb shell am start -n com.glassioyahsun.tv/com.glasslauncher.tv.MainActivity --ez dump_settings true`, then `adb logcat -s GlassSettings`.
- Continue Watching from Nuvio Legacy, the Aerial Views button and silent updates need TV access (ADB): Settings › Accounts and system › Home button and TV access.
