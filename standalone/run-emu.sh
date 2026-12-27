#!/bin/bash
set -eu
serial=$1; name=$2; save=$3; trace=${4:-false}
test ! -e "$save"
pkg=com.mieweb.pulse.cutlab
case "$serial" in emulator-[0-9]*) ;; *) exit 1 ;; esac
a=(adb -s "$serial")
test "$("${a[@]}" emu avd name|tr -d '\r'|head -1)" = "$name"
test "$("${a[@]}" shell getprop ro.kernel.qemu)" = 1
test "$("${a[@]}" shell getprop sys.boot_completed)" = 1
"${a[@]}" shell dumpsys SurfaceFlinger|grep '^GLES:'
"${a[@]}" install -r "${5:-cutlab.apk}"
"${a[@]}" shell pm list packages --show-versioncode --user current "$pkg" | grep "package:$pkg versionCode:1"
component=$("${a[@]}" shell cmd package resolve-activity --brief "$pkg"|tr -d '\r'|tail -1)
"${a[@]}" shell am start -W -n "$component" --ez trace "$trace"
pid=$("${a[@]}" shell pidof -s "$pkg"|tr -d '\r');test -n "$pid"
"${a[@]}" shell dumpsys activity activities |grep 'topResumedActivity'|grep -F "$pkg"
"${a[@]}" logcat --pid="$pid" -v tag -s CutLab:I M3Trace:I AndroidRuntime:E > "$save" &
logger=$!
trap 'kill "$logger" 2>/dev/null || true; wait "$logger" 2>/dev/null || true' EXIT
for ((i=0;i<200;i++));do
 if grep -qE 'suite=done|FATAL EXCEPTION' "$save";then break;fi
 if ((i%8==0));then grep -E 'block=|ready=|start=|invalid=|end=|error=' "$save"|tail -1;fi
 sleep 1
done
grep -E 'suite=done|FATAL EXCEPTION|invalid=|error=' "$save"|tail -10
grep -q 'suite=done' "$save"
