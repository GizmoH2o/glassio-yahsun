#!/usr/bin/env python3
"""Checks a build on a real TV before it's released: opens Glassio's main screens the way a person would and fails on a
crash, a screen that doesn't come up, a channel that doesn't play or an opening that got slow. The unit tests can't see these.

    python tools/smoke.py --tv <tv-ip>:5555 [--install path/to.apk] [--force]

It never presses OK, so it can't record, buy, follow or delete anything. It won't start while something is recording,
playing, or a remote was used in the last two minutes (--force: anyway). About a minute. Exit code 0: all fine.
"""
import argparse
import re
import subprocess
import sys
import time

APP = "com.glassioyahsun.tv"
HOME = APP + "/com.glasslauncher.tv.MainActivity"
LIVE = "com.glasslauncher.tv.live.Live"
# Slower than these is a failure: well over what the slowest TV tested takes on a build not compiled yet.
CHANNELS_MS, PICTURE_MS, KEPT_MS = 4000, 9000, 4000


class Tv:
    def __init__(self, serial):
        self.serial = serial

    def sh(self, command, timeout=40):
        r = subprocess.run(["adb", "-s", self.serial, "shell", command], capture_output=True, timeout=timeout)
        return r.stdout.decode("utf-8", "replace").replace("\r", "")

    def front(self):
        m = re.search(r"topResumedActivity=.*? ([\w.]+)/([\w.]+)", self.sh("dumpsys activity activities"))
        return m.group(2) if m else ""

    def log(self):
        return self.sh("logcat -d -s GlassioLive:I Glassio:I AndroidRuntime:E")

    def key(self, name):
        self.sh("input keyevent " + name)

    def wait(self, what, seconds):
        """What `what()` gives once it's something, or None."""
        until = time.time() + seconds
        while time.time() < until:
            got = what()
            if got:
                return got
            time.sleep(0.5)
        return None


def busy(tv):
    if "'glassio:recording'" in tv.sh("dumpsys power | grep PARTIAL_WAKE_LOCK"):
        return "it's recording"
    if "state:started" in tv.sh("dumpsys audio | grep AudioPlaybackConfiguration"):
        return "something is playing"
    ages = [int(a) for a in re.findall(r"KeyEvent[^\n]*age=(\d+)ms", tv.sh("dumpsys input"))]
    if ages and min(ages) < 120_000:
        return "its remote was used %d s ago" % (min(ages) // 1000)
    return None


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--tv", required=True)
    p.add_argument("--install")
    p.add_argument("--force", action="store_true")
    a = p.parse_args()
    subprocess.run(["adb", "connect", a.tv], capture_output=True, timeout=20)
    tv = Tv(a.tv)
    if "ok" not in tv.sh("echo ok"):
        sys.exit("The TV doesn't answer: " + a.tv)
    why = busy(tv)
    if why and not a.force:
        sys.exit("Not now: " + why + " (--force to go on).")
    if a.install:
        r = subprocess.run(["adb", "-s", a.tv, "install", "-r", a.install], capture_output=True, timeout=180)
        if b"Success" not in r.stdout:
            sys.exit("Couldn't install it: " + (r.stdout + r.stderr).decode("utf-8", "replace")[-300:])

    failed = []

    def check(name, ok, detail=""):
        print(("  ok    " if ok else "  FAIL  ") + name + ("  " + detail if detail else ""), flush=True)
        if not ok:
            failed.append(name)

    def ms(pattern, seconds):
        m = tv.wait(lambda: re.search(pattern, tv.log()), seconds)
        return int(m.group(1)) if m else None

    def within(name, got, most):
        check(name, got is not None and got <= most, "never" if got is None else "%d ms" % got)

    tv.sh("am force-stop " + APP)
    # (Straight after an install this is the hard case for the Home button: Android can leave its service "crashed", or
    # take it off the list again. Glassio looks after it in its first minute, and the check comes after that.)
    time.sleep(3)
    tv.sh("logcat -c; logcat -b crash -c")
    tv.sh("am start -n " + HOME)
    check("Home opens from nothing", bool(tv.wait(lambda: tv.front().endswith("MainActivity"), 12)))
    time.sleep(4)

    tv.sh("logcat -c; am start -a android.intent.action.VIEW -d glassioyahsun://live")
    within("Live TV lists its channels", ms(r"channels shown (\d+) ms", 15), CHANNELS_MS)
    played = ms(r"picture after (\d+) ms", 20)
    if played is None or played > PICTURE_MS:      # the provider, now and then: once more before it counts
        print("  --    the channel took %s; once more" % ("too long" if played is None else "%d ms" % played))
        tv.sh("am start -a android.intent.action.MAIN -c android.intent.category.HOME")
        time.sleep(1)
        tv.sh("am force-stop " + APP)
        time.sleep(3)
        tv.sh("logcat -c; am start -a android.intent.action.VIEW -d glassioyahsun://live")
        played = ms(r"picture after (\d+) ms", 20)
    within("the channel plays", played, PICTURE_MS)
    time.sleep(6)       # past the check of the kept list, a few seconds in
    check("Live TV is still there", tv.front() == LIVE)

    keep = "kept playing for the home screen"
    tv.sh("logcat -c")
    tv.key("SEARCH")
    check("its Search opens", bool(tv.wait(lambda: tv.front().endswith("MainActivity"), 8)))
    if tv.wait(lambda: keep in tv.log(), 4):
        within("the channel goes on in the small window", ms(r"small window: picture after (\d+) ms", 10), KEPT_MS)
        tv.sh("logcat -c; am start -a android.intent.action.VIEW -d glassioyahsun://live")
        check("Live TV takes it back on the same stream", bool(tv.wait(lambda: "goes on with the stream kept" in tv.log(), 8)))
        within("and plays", ms(r"picture after (\d+) ms", 12), PICTURE_MS)
    else:
        print("  --    the channel isn't kept playing (off in Settings, or it can't be)")

    tv.sh("logcat -c; am start -n %s --es live_open guide" % HOME)
    check("the guide opens", bool(tv.wait(lambda: tv.front() == LIVE, 8)))
    tv.key("DPAD_DOWN DPAD_DOWN DPAD_DOWN DPAD_UP")
    time.sleep(2)
    tv.sh("am start -n %s --es live_open settings" % HOME)
    time.sleep(3)
    check("Live TV's settings open", tv.front() == LIVE)
    for page, extra in (("Settings", "--ei open_settings 0"), ("My List", "--ez open_library true"), ("Following", "--ez open_following true"),
                        ("Search", "--es open_search news --es open_search_filter all")):
        tv.sh("am start -n %s %s" % (HOME, extra))
        time.sleep(3)
        check(page + " opens", tv.front().endswith("MainActivity"))
    tv.sh("am start -a android.intent.action.MAIN -c android.intent.category.HOME")
    time.sleep(7)       # a stream kept for nobody is closed by now

    if APP + "/" in tv.sh("settings get secure enabled_accessibility_services"):
        tv.sh("am start -a android.settings.SETTINGS")
        time.sleep(2)
        tv.key("HOME")
        check("the Home button opens Glassio", bool(tv.wait(lambda: tv.front().endswith("com.glasslauncher.tv.MainActivity"), 6)))

    crash = [l for l in tv.sh("logcat -d -b crash").splitlines() if "FATAL" in l or "Process: " + APP in l or re.search(r"E AndroidRuntime: \S+(Exception|Error)", l)]
    ours = any(APP in l for l in crash)
    check("nothing crashed", not ours, "" if not ours else "\n          ".join([""] + crash[:6]))
    check("no stream left open", "state:started" not in tv.sh("dumpsys audio | grep AudioPlaybackConfiguration"))
    print("\n" + ("All fine." if not failed else "%d failed: %s" % (len(failed), ", ".join(failed))))
    sys.exit(1 if failed else 0)


if __name__ == "__main__":
    main()
