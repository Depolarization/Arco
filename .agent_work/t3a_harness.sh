#!/usr/bin/env bash
# T3a 隔离 harness：只编译 domain/stats + domain/model + data/gateway{ProtoCodec,GameRecordsDecoder} + 单测，
# 直接跑 JUnit —— 绕开并发代理在改的 ui/**（当前 :app:compileDebugKotlin 被它们挡死）。
# 正式 gradle 命令收工前仍要跑一遍。
set -euo pipefail
cd /d/AndroidStudioProjects/Arco

M2="/c/Users/oscur/.gradle/caches/modules-2/files-2.1"
JAVA_BIN="${JAVA_HOME:-C:/Users/oscur/.jdks/ms-21.0.12.1}/bin/java.exe"
[ -x "$JAVA_BIN" ] || { echo "MISSING JAVA: $JAVA_BIN"; exit 1; }
find_jar() { find "$M2/$1" -name "$2" | head -1; }

CC=$(find_jar org.jetbrains.kotlin "kotlin-compiler-embeddable-2.1.20.jar")
STDLIB=$(find_jar org.jetbrains.kotlin "kotlin-stdlib-2.1.20.jar")
COROUTINES=$(find_jar org.jetbrains.kotlinx "kotlinx-coroutines-core-jvm-*.jar")
TROVE=$(find_jar org.jetbrains.intellij.deps "trove4j-*.jar")
JB_ANNOTATIONS=$(find_jar org.jetbrains "annotations-13.0.jar")
SCRIPT_RT=$(find_jar org.jetbrains.kotlin "kotlin-script-runtime-2.1.20.jar")
JUNIT=$(find_jar junit "junit-4.13.2.jar")
HAMCREST=$(find_jar org.hamcrest "hamcrest-core-1.3.jar")
for v in CC STDLIB COROUTINES TROVE JUNIT HAMCREST; do
  [ -n "${!v}" ] || { echo "MISSING JAR: $v"; exit 1; }
done

SRC=app/src/main/java/com/gimw/arco
OUT=.agent_work/t3a_out
rm -rf "$OUT"

"${JAVA_BIN}" -cp "$CC:$STDLIB:$COROUTINES:$TROVE:$SCRIPT_RT:$JB_ANNOTATIONS" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
  -no-stdlib -jvm-target 17 \
  -cp "$STDLIB:$JB_ANNOTATIONS:$JUNIT:$HAMCREST" \
  -d "$OUT" \
  "$SRC/domain/ArcoConstants.kt" \
  "$SRC/domain/model/LevelFieldMapping.kt" \
  "$SRC/domain/model/TimeWindow.kt" \
  "$SRC/domain/stats/Match.kt" \
  "$SRC/domain/stats/MatchStats.kt" \
  "$SRC/data/gateway/ProtoCodec.kt" \
  "$SRC/data/gateway/GameRecordsDecoder.kt" \
  app/src/test/java/com/gimw/arco/domain/stats/*.kt

"${JAVA_BIN}" -cp "$OUT:$STDLIB:$JUNIT:$HAMCREST:app/src/test/resources" \
  org.junit.runner.JUnitCore "$@"
