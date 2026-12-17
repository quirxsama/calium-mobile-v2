#!/usr/bin/env bash
# Keep Android and desktop jobs within one machine's memory budget.
set -euo pipefail
cd "$(dirname "$0")/.."
cpus=$(nproc)
memory=$(awk '/^MemTotal:/ {printf "%.0f", $2 * 1024}' /proc/meminfo)
# A container or a systemd slice can impose a tighter limit than /proc/meminfo.
group="/sys/fs/cgroup$(awk -F: '$1 == "0" {print $3}' /proc/self/cgroup)"
while [[ "$group" == /sys/fs/cgroup/* ]]; do
    if [[ -r "$group/memory.max" ]]; then
        read -r limit < "$group/memory.max"
        if [[ "$limit" =~ ^[0-9]+$ ]] && (( limit < memory )); then memory=$limit; fi
    fi
    if [[ -r "$group/cpu.max" ]]; then
        read -r quota period < "$group/cpu.max"
        if [[ "$quota" != max ]]; then
            budget=$(( (quota + period - 1) / period ))
            if (( budget < cpus )); then cpus=$budget; fi
        fi
    fi
    group=${group%/*}
done
mib=$((memory / 1048576))
if (( mib < 12000 )); then
    rust=2 workers=2 heap=4
elif (( mib < 24000 )); then
    rust=4 workers=3 heap=5
else
    rust=8 workers=6 heap=8
fi
if (( rust > cpus )); then rust=$cpus; fi
if (( workers > cpus )); then workers=$cpus; fi
export CARGO_BUILD_JOBS=${CARGO_BUILD_JOBS:-$rust}
export RUST_TEST_THREADS=${RUST_TEST_THREADS:-$CARGO_BUILD_JOBS}
export CARGO_PROFILE_DEV_DEBUG=${CARGO_PROFILE_DEV_DEBUG:-line-tables-only}
export CARGO_PROFILE_TEST_DEBUG=${CARGO_PROFILE_TEST_DEBUG:-line-tables-only}
export CARGO_TARGET_DIR=${CARGO_TARGET_DIR:-"$PWD/desktop/target"}
workers=${CALIUM_GRADLE_WORKERS:-$workers}
heap=${CALIUM_GRADLE_HEAP_GIB:-$heap}
echo "Linux: $cpus CPUs, $mib MiB, Cargo jobs=$CARGO_BUILD_JOBS, Gradle workers=$workers, JVM heap=${heap}G"
android() {
    if [[ -z ${ANDROID_HOME:-} && -d "$HOME/Android/Sdk" ]]; then export ANDROID_HOME="$HOME/Android/Sdk"; fi
    JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:-} -Duser.language=en -Duser.country=US" \
        ./gradlew --max-workers="$workers" --build-cache --configuration-cache \
          "-Dorg.gradle.jvmargs=-Xmx${heap}G -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g" \
          -Pkotlin.compiler.execution.strategy=in-process -Pnuvio.android.distribution=full "$@"
}
rust_tests() {
    cargo test --locked --manifest-path desktop/Cargo.toml
    cargo test --locked --manifest-path desktop/discord-rpc/Cargo.toml
}
mode=${1:-help}
if (( $# )); then shift; fi
case "$mode" in
    info) ;;
    cargo) cd desktop; cargo "$@" ;;
    gradle) android "$@" ;;
    rust-test) rust_tests ;;
    android-test) android :composeApp:testAndroidHostTest "$@" ;;
    mobile) android :androidApp:assembleFullDebug -PCALIUM_BACKEND_ORIGIN=fixture "$@" ;;
    tv) android :androidApp:assembleTvDebug -PCALIUM_BACKEND_ORIGIN=live "$@" ;;
    test) rust_tests; android :composeApp:testAndroidHostTest "$@" ;;
    *) echo 'Usage: scripts/linux-build.sh {info|cargo|gradle|rust-test|android-test|mobile|tv|test} [arguments]' >&2; exit 2 ;;
esac
