#!/bin/bash
# 發佈新版：./release.sh "這次更新了什麼" [versionName]
#   - 自動把 versionCode +1（versionName 預設 主版號.0，例如 3.0），編譯、簽章（signing/debug.keystore）
#   - 產生 version.json，推送原始碼並建立 GitHub Release（APK + version.json）
#   - App 內「一鍵更新」會讀取 latest release 的 version.json
# 環境變數：NO_BUMP=1 不加版號（重發目前版本）；DRY_RUN=1 只編譯與產生檔案、不上傳
set -euo pipefail
cd "$(dirname "$0")"
REPO="Aaron-2032/hongpu-toolbox"
CHANGELOG="${1:?用法：./release.sh \"更新說明\" [versionName]}"
export JAVA_HOME=~/jdk17 ANDROID_HOME=~/android-sdk PATH=~/jdk17/bin:$PATH

[ -f signing/debug.keystore ] && [ -f signing/keystore.properties ] || { echo "缺少 signing/debug.keystore 或 signing/keystore.properties（必須與已安裝版本同一把簽章）"; exit 1; }

code=$(grep '^versionCode=' version.properties | cut -d= -f2)
if [ "${NO_BUMP:-0}" != "1" ]; then code=$((code + 1)); fi
name="${2:-$code.0}"
printf 'versionCode=%s\nversionName=%s\n' "$code" "$name" > version.properties
echo "== 版本 v$name (versionCode $code)"

./gradlew testReleaseUnitTest assembleRelease --no-daemon -q
APK=app/build/outputs/apk/release/app-release.apk
OUT=release-out; rm -rf "$OUT"; mkdir -p "$OUT"
cp "$APK" "$OUT/toolbox.apk"
mkdir -p /workspace/auto-silent-apk
cp "$APK" "/workspace/auto-silent-apk/hub-v$code.apk"
sha=$(sha256sum "$OUT/toolbox.apk" | cut -d' ' -f1)
TAG="v$name"
python3 - "$code" "$name" "$sha" "$CHANGELOG" "https://github.com/$REPO/releases/download/$TAG/toolbox.apk" > "$OUT/version.json" <<'PY'
import json, sys
code, name, sha, log, url = sys.argv[1:]
print(json.dumps({"versionCode": int(code), "versionName": name, "apkUrl": url,
                  "sha256": sha, "changelog": log}, ensure_ascii=False, indent=2))
PY
cat "$OUT/version.json"

if [ "${DRY_RUN:-0}" = "1" ]; then echo "== DRY_RUN：未上傳"; exit 0; fi

# 第一次：建立公開 repo
if ! gh repo view "$REPO" >/dev/null 2>&1; then
  gh repo create "$REPO" --public --description "個人 Android 工具箱 App（小工具箱）"
fi
[ -d .git ] || git init -q -b main
git remote get-url origin >/dev/null 2>&1 || git remote add origin "https://github.com/$REPO.git"
gh auth setup-git >/dev/null 2>&1 || true
git add -A
git -c user.name="Aaron-2032" -c user.email="Aaron-2032@users.noreply.github.com" \
  commit -q -m "Release $TAG: $CHANGELOG" || true
git push -q -u origin HEAD:main

gh release create "$TAG" "$OUT/toolbox.apk" "$OUT/version.json" \
  --repo "$REPO" --title "小工具箱 $TAG" --notes "$CHANGELOG" --latest
echo "== 已發佈：https://github.com/$REPO/releases/tag/$TAG"
echo "== version.json：https://github.com/$REPO/releases/latest/download/version.json"
