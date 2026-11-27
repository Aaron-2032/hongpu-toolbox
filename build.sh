#!/bin/bash
# 只編譯、不發佈（輸出 release-out/toolbox.apk 與 /workspace/auto-silent-apk/hub-v<版號>.apk）
cd "$(dirname "$0")" && NO_BUMP=1 DRY_RUN=1 ./release.sh "${1:-local build}" "$(grep '^versionName=' version.properties | cut -d= -f2)"
