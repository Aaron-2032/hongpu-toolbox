# HANDOFF.md — 技術＋產品交接總覽

> 對象：接手的 Claude Code。日期：2026-12-13，基準版本 v2.17（versionCode 19）。
> 2026-12-15 補記：v2.18（versionCode 20）新增「銀行模式」（`features/bankmode/`），測試 244 個；見下方 `9。
> 2026-12-23 補記：v2.22（versionCode 24）新增三種可即時切換的前端設計風格（`core/AppTheme.kt`、`core/Ui.kt`：Apple／瑞士字體排印風／新粗獷機能風），套用至 App 內全部 12 個可見頁面，單元測試 256 個。
> 2026-12-24 補記：v2.23（versionCode 25）新增「台大圖書館入館 QR」（`features/library/`）：`POST https://sms.lib.ntu.edu.tw/rest/ntu/member/api/verificationLogs/line?snsId=<lineid>` 不需 authToken，回傳 `code`（QR 內容）與 `validDate`（`yyyy/MM/dd HH:mm:ss`，台灣時間，約 60 秒後到期）。單元測試 267 個。
> 2026-12-27 補記：v2.24（versionCode 26）新增「防無意識滑動」（`features/scrollguard/`）：共用 `LineRpaAccessibilityService`，區分滑動／看片與打字／DM／發文，滿時彈出跑馬燈＋三種輪流互動阻擋（長按 10→20→30s／手打清醒句禁貼上／心算 3 題），單元測試 277 個。
> 2026-12-27 補記：v2.25（versionCode 27）擴充「防無意識滑動」：新增貓咪大戰爭（台／日／英三版 package，預設開啟就跳出），四個 App 皆可獨立設為「開啟就跳出」或「滿 1/2/3/5/10 分鐘跳出」，跑馬燈預設文案依情境智慧適配，單元測試 281 個。
> 2026-12-27 補記：v2.26（versionCode 28）修復「防無意識滑動」在三星 One UI 7 全螢幕遊戲（貓咪大戰爭）未觸發阻擋（`TYPE_ACCESSIBILITY_OVERLAY`、`ForegroundWindowResolver`、`TransientOverlayFilter`、橫向版面、無障礙即時診斷），並精簡設定頁文字改用圓形 `i` 資訊彈窗（`Ui.infoButton`），單元測試 284 個。
> 2026-12-28 補記：v2.27（versionCode 29）升級「小工具總開關」：新增本機可搜尋 App 選擇器（`AutoPausePickerActivity`）、進入名單內 App 立即靜默自動暫停（`BankModeAutoWatcher`）、離開緩衝（5/15/30s，預設 15s）自動恢復（`AutoResumeEngine` + `UsageStatsManager`，區分手動暫停不誤蓋）、設定頁圓形 `i` 精簡化，以及「防無意識滑動」總開關暫停提醒列；單元測試 291 個。
> 2026-12-28 補記：v2.29（versionCode 31）於「防無意識滑動」新增「停手冷卻鎖」（`reopenCooldownMinutes`，可選 0/5/10/15/30 分，預設 10 分）：按「不滑了，回桌面」即對該 App 記錄持久化冷卻截止時間，冷卻內重開立刻跳鎖並顯示剩餘時間，解鎖即清除、再按回桌面則刷新，各 App 彼此獨立；單元測試 297 個。
> 2026-12-28 補記：v2.28（versionCode 30）全站頁面 UI 文字瘦身＋圓形 `i` 資訊彈窗：涵蓋首頁（`MainActivity`、`Features`、`UpdateCard`）、自動靜音、Spotify 語音切歌、NFC 名片／名片模式、桌面跑馬燈／樣式設定、LINE 抓取／紀錄頁、台大圖書館 QR，零殘留長篇頁尾，單元測試 291 個。
> 2026-12-28 補記：v2.29（versionCode 31）於「防無意識滑動」新增「停手冷卻鎖」（`reopenCooldownMinutes`，可選 0/5/10/15/30 分，預設 10 分）：按「不滑了，回桌面」即對該 App 記錄持久化冷卻截止時間，冷卻內重開立刻跳鎖並顯示剩餘時間，解鎖即清除、再按回桌面則刷新，各 App 彼此獨立；單元測試 297 個。
> 相關文件：`CLAUDE.md`（快速導覽）、`docs/SEARCH_ALGORITHM_EVAL.md`（搜歌演算法評估）、`docs/MARKET_RESEARCH.md`（市場與政策調查）。

## 0. 先讀這 5 點

1. **產品目標**：專為駕駛設計的歌曲播放辨識（汽車／機車安全帽耳機／單車）。短期拿使用者與回饋 → 中長期取得 Spotify 正式 API → 長期擴展其他串流或技術授權。
2. **最大風險不是演算法，是 Spotify 政策**：Spotify 開發者政策（2027-01-07 生效）第 III 節第 3 條寫明「不得建立讓使用者用語音（或眼睛、觸覺、其他手勢）控制 Spotify 的代理或助理」。目前所有語音點歌都建立在 Spotify Web API 上，**取得 Business tier 不等於被允許做語音控制**。詳見 `5 與市場調查。
3. **Dev Mode 上限已經不是 25 人**：Spotify 在 2026-03-09 起對所有既有 Development Mode 整合套用「擁有者需 Premium、每位開發者 1 個 Client ID、每個 Client ID 最多 5 位授權使用者」；2026-12-08 起 Development Mode 改名 Personal tier。
4. **現有「耳機三連點」依賴 ADB 授權的隱藏權限**（`SET_MEDIA_KEY_LISTENER`），一般使用者無法使用、也無法上架 Google Play。公開產品必須換成合規的觸發方式（見 `6）。
5. **這個 repo 是私人工具箱**，混有與駕駛無關、含私人資料的模組（LINE 抓取、通知讀取）。對外散佈前必須抽離。

## 1. 端到端架構（Spotify 語音切歌）

```
 觸發                         收音／辨識                      解析                         比對／決策                       執行
┌──────────────────┐   ┌─────────────────────────┐   ┌───────────────────┐   ┌───────────────────────────┐   ┌──────────────────┐
│MediaKeyIntercept │   │SpotifyVoiceActivity     │   │LocalIntentParser  │   │VoiceResolver.resolve      │   │Spotify.kt        │
│Service           │──▶│ ·SpeechRecognizer(引擎  │──▶│ (規則，0 延遲)     │──▶│ 1 控制指令(下一首/暫停…)   │──▶│ Web API：        │
│ 耳機「上一首」鍵  │   │  排序＋zh-TW/en-US 備援)│   │ AiIntent(選配,     │   │ 2 隨機/循環/從頭/複合指令 │   │ play/queue/      │
│ (三連點)         │   │ ·藍牙 SCO 麥克風路由    │   │  Gemini/OpenAI,    │   │ 3 自訂清單關鍵字(alias)    │   │ shuffle/repeat/  │
│AssistService     │   │ ·N-best 最多 5 候選     │   │  逾時 4 秒即退回)  │   │ 4 清單／歌手              │   │ seek/search      │
│ 預設助理／耳機長按│   │ ·VoiceBuffer 多段累積   │   └───────────────────┘   │ 5 PersonalLibraryMatcher  │   └──────────────────┘
└──────────────────┘   │ ·結尾說「OK」才收音結束 │                           │ 6 找不到 → Spotify 全域搜尋│
                       └─────────────────────────┘                           └───────────────────────────┘
```

### 1.1 觸發
- **`MediaKeyInterceptService`**：前景服務，透過隱藏 API `MediaSessionManager.setOnMediaKeyListener` 攔截耳機的 `KEYCODE_MEDIA_PREVIOUS`（三連點＝上一首）。只在有藍牙耳機連線且功能開啟時攔；`MediaKeyFilter` 負責「攔了就連同長按重複與 UP 一起吃掉」＋ 1.5 秒防連發。需要用 ADB 授權：`adb shell pm grant com.hongpu.autosilent android.permission.SET_MEDIA_KEY_LISTENER`。
- **`AssistService / AssistSession`**：讓 App 可設為預設數位助理，耳機長按或助理手勢直接開語音畫面（鎖屏也可）；附 `ProxyRecognitionService` 把辨識轉給 Google 引擎。

### 1.2 辨識（`SpotifyVoiceActivity`，約 970 行）
- 引擎排序 `RecognizerRank`（Google App ＞ Google 語音服務 ＞ 其他 ＞ 系統智慧），`RecognizerPlan.attempts` 依序嘗試「zh-TW → 不指定語言 →（走藍牙麥克風時）改用手機麥克風」，全部失敗才開系統語音視窗。
- `RecognizerIntent`：`LANGUAGE_MODEL_FREE_FORM`、`EXTRA_MAX_RESULTS=5`、中文時額外帶 `EXTRA_ADDITIONAL_LANGUAGES=en-US`。
- 「說完 OK 才結束」：`StopWord` 偵測結尾 OK；`ContinuationPolicy` 控制每段結束後是否續聽（連續 2 次空白、總長 40 秒、靜音 12 秒就收尾）。
- `VoiceBuffer.candidates()`：N-best 整句候選——第 1 個是主結果，之後每次只替換「一段」的其他候選，最多 5 個。
- 音訊：藍牙 SCO／`setCommunicationDevice` 路由麥克風；收音時暫時靜音音樂，結束後還原。

### 1.3 解析（`VoiceCommand.kt` ＋ `PlaybackCommands.kt` ＋ `AiIntent.kt`）
- `LocalIntentParser.parse()`：正則規則解析成 `VoiceIntent`（`PlayTrack / QueueTrack / PlayPlaylist / PlayArtist / NextTrack / PreviousTrack / Pause / Resume / SetShuffle / SetRepeat / RestartCurrent / PlayCollection`…）。**預設單首歌是「加入待播序列」，只有說「馬上／立刻播」才立即播**。
- `PlaybackCommands`：開／關隨機、循環、從頭、「已按讚」同義詞（`isLikedWord`）、複合指令「先關隨機再播 2026」。
- `AiIntent`：選配。使用者自填 Gemini／OpenAI Key（只存手機），4 秒逾時，任何失敗回 null 並退回內建規則。控制指令（下一首等）不等 AI。

### 1.4 比對（`PersonalLibraryMatcher.kt` 內的 `PersonalLibraryMatcher` ＋ `VoiceResolver`）
決策順序（`VoiceResolver.resolve`）：控制指令 → 隨機／循環／從頭 → 自訂清單關鍵字（alias）→ 清單／歌手 → **個人歌庫搜歌** → Spotify 全域搜尋（`TrackPicker` 挑「歌名有出現在語句裡」的結果，`market=TW`，`limit=5`）。

個人歌庫搜歌的評分細節與盲點見 `docs/SEARCH_ALGORITHM_EVAL.md`。

### 1.5 歌庫同步（`LibrarySync.kt`／`PersonalLibrary.kt`）
- 同步「已按讚」（上限 2000）＋勾選「優先搜歌」的清單（每清單 1000、合計 6000），存 App 私有目錄的 JSON，24 小時視為過期。
- 中文轉拼音用 Android 10+（SDK 29）內建 ICU `Han-Latin`（`AndroidPhonetic`，含 8000 筆 LRU）；更舊的手機退回只比字面。
- 「已按讚的歌曲」用 `spotify:user:<id>:collection` 當 context 播放。

### 1.6 Spotify Web API（`Spotify.kt`）
- 授權：PKCE，Client ID **由使用者自行在 App 內輸入**（BYO Client ID，不內建），redirect `com.hongpu.autosilent://spotify-callback`；scope：`user-modify-playback-state user-read-playback-state playlist-read-private playlist-read-collaborative user-library-read`。
- 播放／佇列／隨機／循環／seek 皆走 `/me/player/*`；沒有使用中裝置時會找手機裝置、必要時喚醒 Spotify App 再播。

## 2. 已知強項

- 全部關鍵邏輯是純 Kotlin、有 244 個 JVM 測試（v2.18）保護，改演算法回歸成本低。
- N-best 多候選＋字面／拼音雙軌比對，對「同音錯字」「英文縮寫（u→you）」已有基本韌性。
- 兩階段搜歌：個人歌庫優先（命中不必走網路），找不到才走全域搜尋，延遲與穩定度佳。
- 預設「加入待播」而非「立刻切歌」，騎車時誤辨識的代價較低。
- 完整的失敗退路：AI 失敗→內建規則；引擎失敗→換引擎／語言→系統視窗。
- 控制指令（下一首／暫停）不依賴網路與 AI。

## 3. 已知限制

| 類別 | 限制 | 影響 |
|---|---|---|
| 辨識 | 依賴 Android `SpeechRecognizer`（通常是 Google 引擎）；風噪、安全帽、藍牙 SCO 窄頻（8/16 kHz）下容易漏字、截斷前兩個字、把英文歌名轉成中文諧音 | 準確率瓶頸在 ASR，不在比對 |
| 演算法 | 門檻（0.80／0.75／0.97）為手調、沒有數據校準；拼音只有「無聲調 Han-Latin」，沒有台灣口音模糊音；沒有日韓羅馬拼音／跨語別名；沒有熱門度／近期播放先驗 | 詳見 SEARCH_ALGORITHM_EVAL |
| 平台政策 | Spotify Personal tier：擁有者需 Premium、每位開發者 1 個 Client ID、最多 5 位授權使用者；語音控制條款（見 `5） | **無法公開散佈**，路線需重新設計 |
| 觸發 | 耳機三連點依賴 ADB 授權的隱藏權限與隱藏 API | 一般使用者不可用、不能上架 |
| 打包 | 私人模組（LINE 無障礙、通知讀取）與駕駛功能混在同一個 APK | 上架與隱私審查不可行 |
| 效能 | `PersonalLibraryMatcher` 每次語音指令都重建索引（對最多 6000 首做拼音） | 需實測延遲，考慮持久化索引 |
| 資料 | 沒有任何真實行車錯誤語料；沒有回饋管道 | 無法用數據改進 |
| 平台覆蓋 | 只支援 Spotify | 台灣 Spotify 以外還有 KKBOX、Apple Music、YouTube Music |

## 4. 目標拆解（建議的產品路線）

1. **引擎化**：把「語音文字 → 歌曲／指令」做成與 Android、與 Spotify 都解耦的純 Kotlin 引擎（輸入：N-best 字串＋歌庫索引；輸出：決策＋信心分數）。這是長期「技術授權」的核心資產。
2. **數據化**：建立 golden benchmark 與每次提交自動跑的評測（見 SEARCH_ALGORITHM_EVAL）。
3. **合規化**：與 Spotify 確認政策；準備不依賴 Spotify Web API 的路徑（`5）。
4. **產品化**：把駕駛功能抽成獨立 App（無私人模組）、合規觸發方式、opt-in 回饋、隱私政策、上架 Google Play 封閉測試。
5. **多平台化**：以 `MusicProvider` 介面抽象播放與歌庫，逐一接 YouTube Music／KKBOX／Apple Music（先驗證各家 API 條件，見市場調查）。

## 5. Spotify 政策與路線（務必先處理）

> 以下引用 Spotify 官方頁面，擷取於 2026-12-13，完整來源在 `docs/MARKET_RESEARCH.md`。

- **Personal tier（原 Dev Mode）**：擁有者需 Spotify Premium；最多 5 位授權使用者；僅限個人、非商業。
- **Business tier（原 Extended Quota）**：2026-12-08 起取消「25 萬 MAU」門檻，改為「已登記的公司 ＋ KYB 驗證 ＋ 整合通過審查」。
- **開發者政策（2027-01-07 生效）III.3**：「Do not create an agent or assistant (including any AI agent or AI assistant) or any SDA that enables a user to control Spotify with their voice, eyes, haptics, or any other gesture or biological output」。另有「不得用 Spotify Platform 或 Spotify Content 訓練機器學習／AI 模型」、「不得產生替代 Spotify 核心體驗的產品」。
- 政策對**既有開發者**同樣適用（2027-01-07 起所有新舊應用須合規）。**連目前的私人工具箱都落在灰色地帶**，請維護者知情。

**建議做法（Week 1 就做）**：
1. 以公司或個人身分，向 Spotify for Developers 支援／社群書面詢問：「以使用者在自己的手機上、透過耳機口說指令來播放『自己的歌庫內容』的 App，是否落入 III.3？Personal tier 是否適用？」保留書面答覆作為產品路線依據。
2. 同時準備 **Plan B（不依賴 Spotify Web API）**：
   - 播放控制：Android `MediaController／MediaSession`（系統層級的上一首／下一首／暫停，不屬 Spotify Platform）。
   - 搜歌喚起：以 `MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH` 或 Spotify 深層連結（`spotify:search:…`）交給 Spotify App 自己處理——**是否符合政策與實際成功率需實機驗證**。
   - 歌庫來源：使用者自行從 Spotify「帳戶資料下載」匯入（含音樂庫），**完全不呼叫 API**——內容與格式需實際下載驗證。
   - 其他平台：YouTube Music（無公開 API，走 MediaSession／Intent）、KKBOX／Apple Music（需另行驗證 API 條件）。
3. 不要在得到答覆前投入大量 Business tier 申請成本；申請本身需要已登記公司與 KYB。

## 6. 從「自用工具箱」到「可公開散佈的駕駛語音點歌」的抽離清單

- [ ] 新 Gradle 模組 `:engine`（純 Kotlin／JVM）：`MatchText`、`PersonalLibraryMatcher`、`LocalIntentParser`、`VoiceResolver`、`VoiceBuffer`、`StopWord`、評測 harness。
- [ ] 新 App 模組（或新 repo）只含駕駛功能：語音點歌、（可選）唸通知。**不含** linerpa／nfccard／marquee／autosilent／update。
- [ ] 觸發方式合規化：預設助理角色（`ROLE_ASSISTANT`／`VoiceInteractionService`）、自家 `MediaSession` 接收耳機按鍵、通知快捷／Widget；ADB 隱藏權限僅留給開發者模式。
- [ ] 移除 `Updater`（自行更新）改走 Google Play。
- [ ] 隱私：隱私政策、資料最小化、opt-in 回饋、一鍵刪除；通知讀取屬敏感功能，需獨立評估。
- [ ] 簽章與 applicationId 規劃（新 App 可用新的 id，避免與私人版衝突）。

## 7. 行動清單（可直接照表開工）

### 第 1 週：奠基與決策
| # | 事項 | 產出／驗收 |
|---|---|---|
| 1 | clone、建置、跑 `./gradlew testDebugUnitTest lintDebug` | 244 測試全綠 |
| 2 | 讀 `SEARCH_ALGORITHM_EVAL.md`，在 JVM 測試加入 `icu4j`（`testImplementation`），讓單元測試用與 Android 相同的 Han-Latin 拼音（取代手刻 `TablePhonetic`） | 同一個字串在 JVM 與手機的拼音一致 |
| 3 | 建立評測 harness：`app/src/test/.../eval/GoldenEvalTest.kt` 讀 `eval/*.jsonl`，輸出各類別 Top-1／誤觸率／延遲 | 產出 baseline 報告 `eval/reports/baseline.md` |
| 4 | 手寫 golden v0（約 300 題，含各類別與負樣本）＋ 20 份合成歌庫（資料來源用 MusicBrainz／Wikidata，**不要用 Spotify 內容**） | `eval/golden/v0.jsonl` |
| 5 | 向 Spotify 書面確認政策（`5）；同時實機驗證 Plan B（MediaSession、PLAY_FROM_SEARCH） | 書面答覆＋Plan B 可行性紀錄 |
| 6 | 在 Android 13+ 實機試 `RecognizerIntent.EXTRA_BIASING_STRINGS`（用歌庫歌名做辨識偏置）是否被 Google 引擎採用 | 前後 A/B 辨識結果 |

### 第 2 週：用 Claude 額度擴充評測、第一輪演算法迭代
| # | 事項 | 產出／驗收 |
|---|---|---|
| 7 | 依 `SEARCH_ALGORITHM_EVAL.md `4` 的批次腳本生成 1,500 題 golden（含 20% hold-out 封存、不給 Claude 看） | `eval/golden/v1-train.jsonl`、`v1-holdout.jsonl` |
| 8 | 失敗分類 → 迭代 1～5 輪：台灣口音模糊音、短歌名門檻、tie-break 先驗 | 每輪 PR 附 before/after 指標表 |
| 9 | 修正已知問題：純假名／韓文歌名 `phon()` 為空導致整題被略過、只索引第一位歌手 | 新增測試＋評測進步 |

### 第 3 週：跨語與資料
| # | 事項 | 產出／驗收 |
|---|---|---|
| 10 | 跨語別名辭典（紅蓮華↔Gurenge、周杰倫↔Jay Chou…）：先取 MusicBrainz 別名，再由 Claude 補，**每筆需有來源或人工抽查** | `engine/src/main/resources/aliases.tsv` |
| 11 | 日文假名／韓文羅馬字化（ICU `Hiragana-Latin、Katakana-Latin、Hangul-Latin`） | 假名／韓文題 Top-1 提升 |
| 12 | 英文歌名的「中文諧音」處理（ASR 常把英文轉成中文字） | 中英夾雜題提升 |

### 第 4 週～第 1 個月：產品化與回饋
| # | 事項 | 產出／驗收 |
|---|---|---|
| 13 | 抽出 `:engine` 模組、持久化索引、量測 p95 延遲（目標 <30ms JVM／<100ms 手機） | 延遲報告 |
| 14 | opt-in「辨識錯誤回報」：只存辨識候選文字＋最終結果＋使用者是否糾正，本機匯出、可刪除 | 回饋管道上線 |
| 15 | 招募 20～50 位種子駕駛／騎士封閉測試（路線見市場調查），每週彙整 top 錯誤 | 第一份真實行車錯誤報告 |
| 16 | 根據 Spotify 答覆決定路線 A（Web API）／B（MediaSession＋Intent）／C（其他平台優先），更新本文件 `5 | 路線決策紀錄 |

## 8. 不要做的事

- 不要 commit 金鑰、Token、Webhook 網址、個人資料、真實使用者語料。
- 不要用 Spotify API 回傳的內容（歌名、歌手…）去批次訓練或建構 AI／ML 資料集（政策禁止）；評測歌庫用 MusicBrainz／Wikidata／自行撰寫的資料。
- 不要在沒有書面確認前，把產品公開宣稱為「Spotify 語音助理」或使用 Spotify 商標。
- 不要擴充 linerpa 等私人模組。

## 9. v2.18 銀行模式（私人用模組）

- **為什麼**：某企業網銀 App 拒絕執行，訊息為「系統偵測到您目前的登入裝置存在風險」。可能原因：側載 App（小工具箱）的無障礙服務（LINE 抓取）開著、它的懸浮鈕、開發人員選項＋USB 偵錯（當初為了 ADB 授權媒體鍵監聽而開）。
- **入口**：快速設定磚「銀行模式」、桌面捷徑（長按 App 圖示／設定頁「加到桌面」）、首頁「銀行模式」頁、開啟中的提醒通知（可直接「關閉銀行模式」）。切換都走不公開的 `BankModeToggleActivity`，其他 App 叫不到。
- **開啟**：收掉懸浮鈕；有 `WRITE_SECURE_SETTINGS` 時從 `ENABLED_ACCESSIBILITY_SERVICES` 移除我們的服務（保留其他服務），沒有就呼叫 `disableSelf()`；有權限且設定「一併關閉 USB 偵錯」（預設開）時關掉 `adb_wifi_enabled`、`ADB_ENABLED`、`DEVELOPMENT_SETTINGS_ENABLED`，只記下「原本開著、被我們關掉」的項目。
- **關閉**：有權限就把服務加回清單並設 `ACCESSIBILITY_ENABLED=1`、只恢復我們關掉的偵錯設定；沒權限就開協助工具設定頁並提示「請把小工具箱的協助工具打開」。
- **權限**：`adb shell pm grant com.hongpu.autosilent android.permission.WRITE_SECURE_SETTINGS`（一次性）。ADB 授權的 development 權限存在套件管理員裡，關掉 USB 偵錯／開發人員選項、重開機、更新都不會消失，移除 App 才會；`SET_MEDIA_KEY_LISTENER` 同理。小米／HyperOS 需另開「USB 偵錯（安全性設定）」才能 `pm grant`。
- **純邏輯與測試**：`BankModeLogic.kt`（`A11yList` 冒號清單編輯、`BankModePlanner` 開關計畫），測試在 `app/src/test/.../bankmode/BankModeTest.kt`。尚未在實機驗證該銀行 App 是否因此放行。

## 10. v2.21 「小工具總開關」與通知清理（2026-12-19）

> 版本說明：需求原寫 v2.19，但筆電端已發佈 v2.19（名片模式）與 v2.20（語音點歌），所以順延為 v2.21（versionCode 23）。測試 250 個。

- **改名與方向**：使用者看得到的「銀行模式」全部改成「小工具總開關」（首頁、設定頁、快速設定磚、桌面捷徑、通知、Toast）。總開關「開啟」（預設）＝小工具正常運作；「關閉」＝已暫停（協助工具、懸浮鈕，已授權時連 USB 偵錯／無線偵錯）。內部套件、類別、SharedPreferences `bankmode` 的 `on`（＝已暫停）不變，升級平滑；已固定在桌面的舊捷徑圖示名稱可能仍顯示舊字，重新加入即可。
- **開發人員選項**：不再寫 `DEVELOPMENT_SETTINGS_ENABLED`（Android 15 實機：關得掉、開不回來）。舊版若曾關掉它，暫停狀態的頁面上會提示使用者自己開回來。
- **開發人員選項／USB 偵錯列**：開發人員選項關著時不開 `ACTION_APPLICATION_DEVELOPMENT_SETTINGS`（三星會跳英文「Turn on Developer options first.」），改顯示中文提示。
- **自動靜音**：不再發任何通知；舊頻道 `silence_events`（通知 id 1）在開 App、更新後清除。自動靜音靠鬧鐘廣播，沒有前景服務，靜音／恢復邏輯不變。
- **點左耳三下**：移除前景服務「耳機三連點語音切歌待命中」通知與頻道 `mediakey_idle`。媒體鍵監聽改掛在系統綁定的 `LineNotificationService`（`onListenerConnected` 註冊，`MediaKeyHost`），不需要通知。**代價：必須開啟「通知讀取權限」**，沒開時狀態顯示「請開啟通知讀取權限」。舊的 `MediaKeyInterceptService` 保留為空殼，只為停掉升級前還在跑的舊服務。尚未實機驗證。

