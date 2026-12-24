#!/bin/sh
# Android 10's init can start zygote before init.ranchu.rc copies the
# emulator's heap size into dalvik.vm.heapsize. Zygote then falls back to
# -Xmx16m and the test process runs out of memory. Warm-restart zygote after
# boot so it reads the configured heap size.
set -eu

adb root
adb wait-for-device
adb shell setprop ctl.restart zygote

# Wait for the new zygote and system server to come up.
sleep 5
attempts=0
until adb shell pm path android >/dev/null 2>&1; do
	attempts=$((attempts + 1))
	if [ "$attempts" -ge 60 ]; then
		echo "System server did not restart" >&2
		exit 1
	fi
	sleep 2
done
