# Glassio 4.0: one app

Glassio does a lot; it feels like two apps. 4.0 joins them. Not in it: My Channels, a Tonight row, a film player, plugins,
new tabs, new themes. Each stage works by itself and leaves Glassio releasable. Built in the `glassio-4` branch.

## 1. The channel never stops (prototype done)

- One connection per channel, in Live TV's process: its buffer (LiveTimeshift) already writes the stream to files.
  Leaving Live TV, the buffer is left with `LiveKeep` instead of closed; whoever is on screen plays from it.
- Home's small window gets the bytes through `LiveKeepService` (a pipe); Live TV takes the buffer back on return.
- Never two streams: another channel closes the kept one first; a recording that needs it takes it; Multiview, a PIN, a
  Kids profile, a past show, being behind live and the TV going to sleep all stop it as before.
- Nobody there for 6 s: closed. Settings: Keep the channel playing (on).
- At each change the two players overlap: the new one gets ready from the last whole picture, unseen, while the old one
  sounds on; they swap at one exact moment of the stream (its own timestamps). Dolby sent on as it is: no overlap, as before.
- Left: no picture for about a second at each change (a new decoder starting). Covering it with a copy of the last picture
  was tried and dropped: on the TCL the copy takes 1 to 1.8 s, and tunneled video gives none.

## 2. Fewer stops

- Stream health keeps, per source, the hour of each stop. Picking a source weighs the hours around now.
- On a stop, whose fault: the TV's own network (the router and a known site answer or not) or the provider. Said in one
  line in the Connection card, with what to do.

## 3. One Settings

- One page, Glassio's design. Live TV's rows move in, drawn by the same rows; its own settings screen goes.
- Shown: the rows most people change (about 40). The rest under Advanced in each group, and in search as today.
- Presets: Simple, Cinematic, Sport fan, Fast. Each says what it changes before it does, and can be undone.
- No setting is removed, and no value changes by itself.

## 4. One look

- The player, the guide and the pages share their colours, shapes, text sizes and motion.
- Live TV designs: the best few in the gallery, the others under More designs. One in use is never taken away.
- Grey text reads over any picture (done: the ground darkens as much as the picture needs).

## Behind it

- `tools/smoke.py` opens the main screens on a TV before a release (done; `release.sh` runs it with TV set).
- LiveView (7,500 lines) is split along its screens as each stage touches them, moved as it is, one part at a time, with
  the tests and the smoke test after each.
