"""Test the normal APK on a fresh English emulator, never an existing installation."""
import os
import re
import subprocess
import time
import xml.etree.ElementTree as ET
from pathlib import Path

app = "in.nishantapps.vesper"
serial = os.environ["ANDROID_SERIAL"]
if not re.fullmatch("emulator-[0-9]+", serial):
    raise SystemExit("Use a disposable Android emulator")

def adb(*args, stdin=None):
    return subprocess.check_output(["adb", "-s", serial, *args], input=stdin, timeout=150 if args[0] == "install" else 35).decode(errors="replace")

def shell(*args):
    return adb("shell", *args)

def start():
    shell("am", "start", "-S", "-W", "-n", app+"/.MainActivity")

def screen(label, click=False):
    for _ in range(5):
        xml = shell('f=/data/local/tmp/core-check.xml; uiautomator dump "$f" >/dev/null && cat "$f"; rm -f "$f"')
        if "<hierarchy" not in xml:
            time.sleep(1)
            continue
        root = ET.fromstring(xml)
        for n in root.iter("node"):
            if n.get("package") != app or label not in (n.get("text"), n.get("resource-id"), n.get("content-desc")):
                continue
            print("Found", label, flush=True)
            if click:
                a,b,c,d = map(int,re.findall(r"\d+", n.get("bounds")))
                shell("input", "tap", str((a+c)//2), str((b+d)//2))
                time.sleep(.6)
            return
        time.sleep(.6)
    raise AssertionError(label)

for attempt in range(90):
    if shell("getprop", "sys.boot_completed").strip() == "1":
        break
    time.sleep(2)
else:
    raise SystemExit("Emulator did not finish booting")
shell("input", "keyevent", "82")
if "package:"+app in shell("pm","list","packages").splitlines():
    raise SystemExit("Requires a clean emulator")
fixture_path = Path("ui-packs/original/native/build/distributions/Original.vesperui")
if not fixture_path.is_file():
    raise SystemExit("Build Original.vesperui and assembleDebug with its SHA-256 before testing")
apk = "app/build/outputs/apk/debug/app-debug.apk"
print(adb("install",apk),flush=True)
start()
screen("Choose a UI pack", True)
screen("Original Vesper")
# Install an official offline fixture to test activation independently of the network.
def fixture(data):
    shell("run-as",app,"mkdir","-p","no_backup")
    adb("shell","-T","run-as",app,"tee","no_backup/pack-OriginalCompose.vesperui",stdin=data)
fixture(fixture_path.read_bytes())
start()
screen("Use pack", True)
screen("Home")
start()
screen("Home")
fixture(b"invalid")
start()
screen("Your last interface could not start. Choose a pack to try again.")
print("Welcome, selection, activation, cold restart and corrupt-pack recovery passed")
