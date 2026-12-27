# CLAUDE.md — 給 Claude Code 的專案說明

> 一打開 repo 先讀這份，再依需求讀 `HANDOFF.md`、`docs/SEARCH_ALGORITHM_EVAL.md`、`docs/MARKET_RESEARCH.md`。
> 文件日期：2026-12-13（以 v2.17 為基準）；2026-12-15 補記 v2.18「銀行模式」；2026-12-19 補記：改名為「小工具總開關」並反轉開關方向（v2.21）；2026-12-23 補記：v2.22 新增三種即時切換前端風格（Apple／瑞士／粗獷）套用全 App 頁面；2026-12-24 補記：v2.23 新增「台大圖書館入館 QR」（桌面小工具＋全螢幕 QR／設定頁＋自動調亮）；2026-12-27 補記：v2.24 新增「防無意識滑動」，v2.25 新增「貓咪大戰爭」並支援四個 App 獨立選擇「開啟就跳出」或「滿 N 分鐘跳出」；v2.26 修復三星 One UI 7 全螢幕遊戲（貓咪大戰爭）未觸發阻擋問題（改用 TYPE_ACCESSIBILITY_OVERLAY、修正 ForegroundWindowResolver 與暫態浮層過濾、橫向版面與無障礙即時診斷），並精簡設定頁文字改以圓形 i 資訊圖示彈出詳情；v2.27 為「小工具總開關」新增指定 App 自動暫停與離開緩衝自動恢復（本機 App 選擇器＋UsageStats 監看器＋圓形 i 精簡頁），並於「防無意識滑動」補上總開關暫停提醒列；v2.28 全站所有可見頁面完成文字瘦身，移除常駐長篇說明並統一收納至區塊標題右側的圓形 i 資訊彈窗；v2.29 為「防無意識滑動」新增「停手冷卻鎖」（預設 10 分鐘，各 App 獨立且持久化，冷卻內重開立刻阻擋並顯示剩餘冷卻時間）。

## 1. 這個專案是什麼

**現況**：「小工具箱」（hongpu-toolbox）是一個 Android 工具中樞 App，套件名 `com.hongpu.autosilent`，首頁是功能卡片，每個功能是 `features/` 底下的獨立模組。

**接下來的方向（維護者已決定）**：把其中最有價值的 **Spotify 語音點歌** 打造成 **「專為駕駛設計的歌曲播放辨識」**——汽車、機車／安全帽藍牙耳機、單車等免手持行車情境。

| 階段 | 目標 |
|---|---|
| 短期 | 取得一定數量的真實使用者與行車回饋（尤其是辨識失敗的案例） |
| 中長期 | 取得 Spotify 正式 API 存取（Business tier）——**但請先讀 HANDOFF.md `5，政策有重大阻礙** |
| 長期 | 擴展到其他串流 App（YouTube Music、Apple Music、KKBOX…），或把語音辨識／搜歌技術授權、賣給串流平台、車機、安全帽耳機廠 |

## 2. 目前版本與規模

- 版本：**v2.29**（`versionCode=31`，見 `version.properties`）
- 單元測試：**297 個**，全部在 JVM 跑（不需要手機／模擬器）
- 語言：Kotlin；minSdk／targetSdk 以 `app/build.gradle.kts` 為準
- 介面文字、註解、commit 訊息一律**繁體中文**
- **UI 文案規範（v2.28 起）**：所有新頁面與既有頁面的常駐畫面保持極簡短字（1 行以內），禁止放置多行教學或長篇頁尾；詳細說明統一使用 `Ui.group(..., info = ...)` 或 `Ui.infoButton(...)` 收納進圓形 `i` 資訊彈窗。

## 3. 模組地圖（`app/src/main/java/com/hongpu/autosilent/`）

| 模組 | 路徑 | 做什麼 | 與「駕駛語音點歌」的關係 |
|---|---|---|---|
| `core` | `core/AppTheme.kt`、`core/Features.kt`、`core/Ui.kt` | 三種前端風格（Apple／瑞士／粗獷）、功能註冊表、共用 UI | 首頁入口與全頁主題 |
| `spotify` | `features/spotify/` | 耳機三連點／助理觸發 → 語音辨識 → 解析 → 個人歌庫比對 → Spotify Web API 播放 | **核心，優先投入** |
| `voicemsg` | `features/voicemsg/` | 騎車時用耳機唸 IG／LINE 等通知、語音回覆（先唸草稿、說「送出」才發）、唸訊息時暫停音樂 | 駕駛場景延伸；含私人通知資料，**不要對外公開散佈** |
| `linerpa` | `features/linerpa/` | 無障礙服務抓取 LINE 聊天室、通知記錄、分享接收附件、Webhook 回傳 | **與駕駛無關**，屬私人自動化；Google Play 對無障礙服務有嚴格限制，之後必須獨立拆出 |
| `autosilent` | `features/autosilent/` | 藍牙／時段自動靜音 | 與駕駛無關 |
| `nfccard` | `features/nfccard/` | NFC 名片（HCE 模擬） | 與駕駛無關 |
| `marquee` | `features/marquee/` | 跑馬燈小工具／浮動視窗 | 與駕駛無關 |
| `scrollguard` | `features/scrollguard/` | 防無意識滑動：共用 `LineRpaAccessibilityService`，監控 IG／Threads／YouTube 滑動與看片（不擋打字、私訊、發文），滿 3 分鐘彈出捲動跑馬燈＋三種互動阻擋（長按遞增／手打清醒句禁貼上／心算 3 題），附設定頁三風格與預覽測試 | 與駕駛無關 |
| `library` | `features/library/` | 台大圖書館入館 QR：使用者自行貼上的 LINE 入館連結（lineid 只存本機 `library_qr`，**絕不可寫進程式或文件**）、桌面小工具 `LibraryQrWidgetProvider`、`LibraryBrightnessController`（點一下調最亮，到期／關螢幕／離開頁面切回自動亮度，需 `WRITE_SETTINGS`） | 與駕駛無關 |
| `bankmode` | `features/bankmode/` | 「小工具總開關」（v2.18 叫「銀行模式」）：快速設定磚／桌面捷徑／首頁一鍵暫停 LINE 抓取的無障礙服務（與懸浮鈕），已用 ADB 授權 `WRITE_SECURE_SETTINGS` 時可一併關閉並自動恢復 USB 偵錯／無線偵錯（不動開發人員選項）。總開關「開啟」＝小工具正常運作，「關閉」＝暫停；使用者看得到的文字一律不出現「銀行模式」；為了讓銀行 App 不再報「裝置存在風險」 | 私人用，與駕駛無關；隨 linerpa 一起拆出 |
| `update` | `update/` | 讀 GitHub Release 的 `version.json` 一鍵更新 | 私人散佈用；上架 Play 後要移除 |

### Spotify 模組關鍵檔案（細節見 HANDOFF.md）

`MediaKeyInterceptService.kt`（耳機按鍵）、`AssistServices.kt`（預設助理觸發）、`SpotifyVoiceActivity.kt`（收音／N-best／流程）、`VoiceCommand.kt`（`LocalIntentParser` 規則解析、`VoiceBuffer`）、`PlaybackCommands.kt`（隨機／循環／從頭／已按讚）、`PersonalLibraryMatcher.kt`（個人歌庫比對＋`VoiceResolver`）、`AiIntent.kt`（選配的 Gemini／OpenAI 語意解析）、`SpotifyLogic.kt`（PKCE、查詢清理、辨識引擎排序）、`Spotify.kt`（Web API）、`LibrarySync.kt`／`PersonalLibrary.kt`（歌庫同步與快取）。

## 4. 建置、測試、發佈

```bash
# 需要 JDK 17 與 Android SDK（local.properties 不入版控，自行建立 sdk.dir）
./gradlew testDebugUnitTest lintDebug      # 目前 250 個測試，必須全綠
./gradlew assembleDebug                    # 產生 debug APK
```

- 純邏輯請放在不依賴 Android 的 class（像 `MatchText`、`LocalIntentParser`、`VoiceResolver`），才能用 JVM 單元測試快速驗證。**改演算法前先補測試。**
- 另有 GitHub Actions（`.github/workflows/build.yml`）：推到 main 時若 `version.properties` 的版本還沒發佈，會用 `CHANGELOG.txt` 自動發佈；`release.sh` 會先建立 Release，CI 看到已發佈就只打包。兩種方式都要同步更新 `CHANGELOG.txt`。
- 發佈用 `./release.sh "更新說明"`：會自動 versionCode+1、編譯簽章、**`git add -A` 後 push 到 `main`**、建立 GitHub Release。**除非維護者明確要求，不要執行發佈**；執行前先 `git status` 確認沒有不該提交的檔案。
- 簽章金鑰在 `signing/`（已在 `.gitignore`），**必須沿用同一把**，否則已安裝的手機無法更新。金鑰由維護者以安全方式另外交付，不在 repo 內。

## 5. 安全紅線（這是**公開 repo**）

- **絕對不可 commit**：keystore／`signing/`、`local.properties`、任何 API key／Token（Spotify Client ID 由使用者在 App 內自行輸入、只存手機）、Webhook 網址、個人電話／信箱／地址、與本產品無關的客戶或第三方名稱、真實使用者的語音內容或歌庫。
- 提交前：`git status`、`git diff --cached`，並跑 `gitleaks detect`（若有安裝）。
- 收集使用者回饋資料時：預設**不上傳**；只能 opt-in、只收辨識文字（不收音檔）、可一鍵刪除。

## 6. 優先開發重心（建議順序）

1. **建立離線評測機制**（golden benchmark ＋ JVM 評測 harness），讓每次改演算法都有數字可比——見 `docs/SEARCH_ALGORITHM_EVAL.md`。
2. **確認 Spotify 政策與技術路線**——Spotify 開發者政策（2027-01-07 生效）有一條禁止「讓使用者用語音控制 Spotify 的代理／助理」，這直接影響整個產品路線，需要先向 Spotify 書面確認。見 `docs/MARKET_RESEARCH.md`。
3. **把「駕駛語音點歌引擎」拆成獨立純 Kotlin 模組**（匹配、解析、評測），與 Android 外殼分離，方便測試、授權與換串流平台。
4. 補上真實行車回饋管道（opt-in 錯誤回報）。
5. 其他模組（linerpa、nfccard、marquee、autosilent）**凍結**，不再擴充，也不應進入對外散佈版本。

## 7. 工作守則

- 維護者以 AI 協作開發為主：請用**白話**說明決策、取捨與風險，不要預設對方熟悉底層術語。
- 小步提交、每次提交前測試全綠；大改動前先提出計畫。
- 不確定的外部事實（API 政策、配額、價格）**先查官方來源再下結論**，並在文件註明來源與日期。
