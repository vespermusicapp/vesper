"""Run Android startup timing on an installed Vesper build (ADB required).

Does not clear data, change compilation mode, or reset system battery counters.
Force-stops Vesper for each cold launch; pause any playback/downloads first.
"""
import argparse
import os
import re
import statistics
import subprocess
import time

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--adb",default=os.environ.get("ADB","adb"))
    parser.add_argument("--serial")
    parser.add_argument("--runs",type=int,default=5)
    parser.add_argument("--settle",type=float,default=4)
    args=parser.parse_args()
    if args.runs<1 or args.settle<0: parser.error("positive run count and nonnegative settle time required")
    command=[args.adb]+(["-s",args.serial] if args.serial else [])
    pkg="in.nishantapps.vesper"
    def adb(*parts):
        return subprocess.check_output(command+list(parts),text=True,timeout=45)
    timings=[]
    for n in range(args.runs):
        adb("shell","am","force-stop",pkg)
        result=adb("shell","am","start","-W","-n",pkg+"/.MainActivity")
        state=re.search(r"LaunchState:\s*(\w+)",result)
        match=re.search(r"TotalTime:\s*(\d+)",result)
        if not match or "Status: ok" not in result or (state and state[1]!="COLD"):
            raise RuntimeError("Unexpected launch result: "+result)
        elapsed=int(match[1])
        timings.append(elapsed)
        time.sleep(args.settle)
        graphics=adb("shell","dumpsys","gfxinfo",pkg)
        jank=re.search(r"^Janky frames:\s*(.*)$",graphics,re.M)
        print(f"Run {n+1}: {elapsed} ms, janky frames: {jank[1] if jank else 'unavailable'}",flush=True)
    print(f"Cold launch median: {statistics.median(timings):.0f} ms (range {min(timings)}–{max(timings)} ms)")
if __name__=="__main__":
    main()
