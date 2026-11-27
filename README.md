# 小工具箱 (hongpu-toolbox)

自用的 Android 工具中樞 App。首頁是功能卡片，每個功能是獨立模組（`app/src/main/java/com/hongpu/autosilent/features/`），在 `core/Features.kt` 註冊。

目前功能：
- 🔕 自動靜音：每晚切靜音、早上恢復響鈴（只改鈴聲模式，不開勿擾）

## 更新
App 會讀取 `https://github.com/Aaron-2032/hongpu-toolbox/releases/latest/download/version.json`，
有新版就下載 APK 並交給系統安裝。發佈新版：`./release.sh "更新說明"`。

> 這是公開 repo：程式碼與 APK 任何人都能下載。簽章金鑰不在 repo 裡。
