#!/bin/sh
# android-emulator-runner's heap-size input writes hw.heapSize, which the
# emulator ignores; vm.heapSize feeds dalvik.vm.heapsize and lets largeHeap
# processes exceed the default growth limit, so set it before boot.
set -eu

config="${ANDROID_AVD_HOME}/test.avd/config.ini"

if grep -q '^vm\.heapSize=' "$config"; then
	sed -i 's/^vm\.heapSize=.*/vm.heapSize=512/' "$config"
else
	printf 'vm.heapSize=512\n' >> "$config"
fi
