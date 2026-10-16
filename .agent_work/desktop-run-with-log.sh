#!/usr/bin/env bash
# 桌面端运行 + 全量日志落盘（用于抓「登录后崩溃」的堆栈）
# 用法（Git Bash）：
#   cd /d/AndroidStudioProjects/Arco
#   bash .agent_work/desktop-run-with-log.sh
# 日志会同时打到屏幕和 .agent_work/desktop-run.log（覆盖写，追加模式见下）
# 复现步骤：扫码登录 → 进主界面 → 等它自己崩（或做你刚才做的事）
set -u
cd "$(dirname "$0")/.." || exit 1

export JAVA_HOME="C:/Users/oscur/.jdks/ms-21.0.12.1"
LOG=".agent_work/desktop-run.log"

echo "=== $(date '+%F %T') 启动 :desktop:run，日志写入 $LOG ==="
# 2>&1 合并 stderr；tee -a 追加不清历史；--console=plain 让 Gradle 不染色的原文进日志
./gradlew :desktop:run --console=plain 2>&1 | tee -a "$LOG"
echo "=== $(date '+%F %T') 进程结束，退出码 ${PIPESTATUS[0]} ==="
