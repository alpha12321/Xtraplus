#!/bin/bash
set -eu
cd "$(dirname "$0")/.."
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
chat=app/src/main/java/com/github/andreyasadchy/xtra/ui/chat
coroutines=${COROUTINES_JAR:-"$(dirname "$(realpath "$(command -v kotlinc)")")/../lib/kotlinx-coroutines-core-jvm.jar"}
kotlinc -cp "$coroutines" "$chat/ChatTiming.kt" "$chat/SmoothChatScrollController.kt" "$chat/LiveChatRecovery.kt" "$chat/../../repository/ResumeFile.kt" "$chat/../../util/ReleaseVersion.kt" checks/*.kt checks/sim/*.kt -d "$tmp/tests.jar"
for entry in ChatTimingCheckKt TestKt RecoveryCheckKt; do
    kotlin -cp "$tmp/tests.jar:$coroutines" "com.github.andreyasadchy.xtra.ui.chat.$entry"
done
kotlin -cp "$tmp/tests.jar:$coroutines" ReleaseSyncCheckKt
