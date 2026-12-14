#!/bin/sh
# android-emulator-runner's heap-size input writes hw.heapSize, which the
# emulator ignores; the AVD's vm.heapSize is what limits the test process
# heap. avdmanager gives the API 29 AVD a heap that is too small for the
# instrumented suite, so raise it before the emulator boots.
set -eu

config="${ANDROID_AVD_HOME}/test.avd/config.ini"

if grep -q '^vm\.heapSize=' "$config"; then
	sed -i 's/^vm\.heapSize=.*/vm.heapSize=512/' "$config"
else
	printf 'vm.heapSize=512\n' >> "$config"
fi
