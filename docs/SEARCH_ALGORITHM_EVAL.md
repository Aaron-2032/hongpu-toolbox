# 搜歌演算法現況盤點＋用 Claude 額度訓練的評估

> 日期：2026-12-13，基準 v2.17。
> 範圍：`app/src/main/java/com/hongpu/autosilent/features/spotify/` 內與「把一句話變成一首歌」有關的程式（`PersonalLibraryMatcher.kt`、`VoiceCommand.kt`、`PlaybackCommands.kt`、`AiIntent.kt`、`SpotifyLogic.kt`、`SpotifyVoiceActivity.kt`、`LibrarySync.kt`）。
> 方法說明：`2` 的結構與公式來自**實際閱讀原始碼**；`3` 表格中的相似度數字是**用同一公式（`sim = max(lev, (lev+dice)/2)`）另寫腳本計算**的示意值，尚未在 Kotlin 單元測試中逐項驗證，列為「待以測試確認」。

---

## 1. 一句話總結

- 現行演算法是一套**手調參數的規則系統**：N-best 候選 × 拼音／字面雙軌 × 編輯距離＋bigram，沒有任何用資料校準過的權重。
- 它在「歌庫內、字面或同音接近」的情況表現不錯；弱點集中在 **ASR 輸出已經偏離的情況**（風噪缺字、英文被轉成中文諧音、日韓／跨語別名、台灣口音）。
- 這些弱點**幾乎都可以用「評測集 ＋ 規則／辭典／權重迭代」解決，不需要訓練模型權重**。Claude 額度最划算的用法是當「離線資料工廠＋失敗分析師」，不是在手機上跑 LLM。

---

## 2. 現況盤點

### 2.1 資料流
```
語音 N-best（≤5 個整句候選，VoiceBuffer 生成）
   │
   ├─ StopWord 去掉結尾 OK、LocalIntentParser 判斷指令類型
   ▼
VoiceResolver.resolve
   ① 控制指令（下一首／暫停…）          → 直接執行
   ② 隨機／循環／從頭／複合指令           → PlaybackCommands
   ③ 自訂清單關鍵字 matchAlias            → 字面完全相同 → 讀音完全相同
   ④ 清單／歌手指令 matchPlaylist
   ⑤ 單曲：PersonalLibraryMatcher.matchTrack（個人歌庫，門檻 0.80）
   ⑥ 沒命中 → Spotify 全域搜尋（TrackPicker 挑歌名出現在語句中的結果）
```

### 2.2 正規化（`MatchText`）
- `words()`：NFKC → 小寫 → 以空白分詞 → 去標點 → **英文縮寫補全**（`u→you、r→are、n→and、&→and、4→for、2→to、ur→your、luv→love`）。
- `key()`：字面鍵（保留所有 Unicode 字母／數字，含假名、韓文）。
- `phon()`：把整串經 `PhoneticNormalizer` 轉成讀音 → NFD 去音調 → 只留 `[a-z0-9]`（以及殘留漢字）。Android 10+ 為 ICU `Han-Latin`（**無聲調拼音**），單元測試用手刻 `TablePhonetic`，更舊的手機是 `PlainPhonetic`（只小寫）。
- `coreTitle()`：去掉括號內容與 `" - "` 之後的版本資訊（Remastered、feat.、Live…）。

### 2.3 相似度（`MatchText.sim`）
```
lev  = 1 − 編輯距離 / max(長度)
dice = 2·|bigram 交集| / (|A|+|B|)
sim  = 1                         （完全相同）
     = max(lev, (lev + dice)/2)  （否則；bigram 只「補一半」，避免「晴天娃娃」被當成「晴天」）
```
另有 `fuzzyContainDistance(pattern, text)`：pattern 在 text 中「最像的一段」的編輯距離（text 前後多出的字不算）。

### 2.4 個人歌庫搜歌（`matchTrack`）——評分公式

索引（`PersonalLibraryMatcher` 以 `lazy` 建立，**每個 matcher 實例建一次；目前每次語音指令都新建**）：每首歌存 `titleK／titleP`（核心歌名的字面／讀音）、`comboP／comboK`（「**第一位**歌手＋歌名」與「歌名＋歌手」兩種順序）、以及用來粗篩的 bigram 集合。

對每個候選 `q`（最多 5 個）：
1. **粗篩**：`dice(bigrams(qp), grams) ≥ 0.25`，或讀音完全相同；取 dice 前 **40** 名。
2. **基本分**：`s = max( sim(qp, titleP), sim(qk, titleK) )`。
3. **歌手＋歌名組合**：只有「歌名本身有被說到」才算——`fuzzyContainDistance(titleP, qp) ≤ ⌊0.25·|titleP|⌋`；成立時 `s = max(s, sim(qp, comboP*), sim(qk, comboK*))`。（因此只說歌手名，不會誤中他某首短歌名的歌。）
4. **短歌名保護**：`|titleP| < 6` 且 `s < 0.97` 且沒有任何組合分 ≥ 門檻 → `s = min(s, 0.6)`（「愛」這種幾乎要完全一樣才算）。
5. 跨候選取最高分；**≥ `trackThreshold = 0.80`** 才算命中，否則交給 Spotify 全域搜尋。同分時以先遇到者為準（`s > best.score + 1e-9`）。

### 2.5 其他比對
- **清單**（`matchPlaylist`，門檻 0.75）：`max(sim 字面, sim 讀音)`；查詢是清單名子字串時給 `0.9 − 0.01·Δ長度`（字面，Δ 最多 15）或 `0.88 − 0.005·Δ`（讀音，需 ≥4 字母，Δ 最多 30）。
- **自訂關鍵字**（`matchAlias`）：拿掉「播放／馬上播／換成…」前綴與「歌單」後綴後，**字面完全相同，或讀音完全相同（≥2 字母）**；沒有模糊。「已按讚」另有同義詞表（`PlaybackCommands.isLikedWord`）。
- **全域搜尋後挑歌**（`TrackPicker.best`）：結果中「歌名出現在語句裡」者優先（越長越好、歌手也出現加 50 分），都沒有就取第 1 個。目前 `search limit=5, market=TW`（Spotify 2026-02 起 limit 上限 10、預設 5，現行寫法沒問題）。

### 2.6 辨識端與 AI
- 引擎：Google App 優先；zh-TW → 不指定語言 → 手機麥克風；`EXTRA_MAX_RESULTS=5`、`EXTRA_ADDITIONAL_LANGUAGES=en-US`。
- `VoiceBuffer.candidates()`：把多段辨識的 N-best 組合成整句候選，每次只換一段。
- `AiIntent`（選配）：LLM 只做「意圖分類＋乾淨 query」，4 秒逾時；歌庫比對仍由本機規則決定。

---

## 3. 目前盲點（具體案例）

下列「相似度」為依公式計算的示意值（門檻 0.80；**待以單元測試確認**）。

| # | 盲點 | 例子 | 示意結果 | 為什麼 |
|---|---|---|---|---|
| 1 | **風噪截斷前面字** | 說「披星戴月的想你」只辨識出「戴月的想你」 | sim ≈ 0.79 → **差 0.01 沒命中** | 只靠 lev／bigram，沒有「前綴／後綴缺失」專用處理 |
| 2 | **英文歌名被轉成中文諧音** | 「Mojito」→「莫西托」 | mojito vs moxituo ≈ 0.71 → 未命中 | 拼音≈英文發音的對應沒有建模（中文拼音的 x/t/uo 與英文音素不同） |
| 3 | **跨語別名（日／韓／英 ↔ 中文俗名）** | 「紅蓮華」↔「Gurenge」、「夜に駆ける」↔「Yoru ni Kakeru」、「泰勒絲」↔「Taylor Swift」 | honglianhua vs gurenge ≈ 0.18 | 沒有別名辭典；Han-Latin 只給中文拼音，不給日文讀音 |
| 4 | **純假名／純韓文歌名被略過** | 歌名「さよなら」、「뱅뱅」 | `phon()` 結果為空 → `if (qp.isEmpty()) continue` 整題略過（推論） | `phon()` 最後只留 a-z0-9 與漢字，假名／韓文被刪光；這類歌只能靠全域搜尋 |
| 5 | **台灣口音（捲舌不分、前後鼻音）** | 「周杰倫」被辨識成「租杰倫」（zh→z） | zhoujielun vs zujielun ≈ 0.80（剛好壓線） | 無模糊音映射；每個差異都按 1 個編輯算，短歌名更吃虧 |
| 6 | **聲母 n／l、f／h 混淆** | 「想你」→「想里」；「發」→「花」 | xiangni vs xiangli ≈ 0.86；fa vs hua ≈ 0.33 | 同上；f／h 在短字上扣分很重 |
| 7 | **極短歌名** | 「愛」「Yellow」「海」 | ai vs ei = 0.50；`|titleP|<6` 規則要 ≥0.97 | 保護規則避免誤觸，但ASR 稍有偏差就完全找不到 |
| 8 | **同音異字、多音字** | 「晴／情／清」；「樂」le／yue、「行」xing／hang、「重」zhong／chong | 同音字沒問題；多音字取決於 ICU 單字預設讀音 | ICU Han-Latin 不看詞彙脈絡，只有「單字首選讀音」，query 與歌名若走不同讀音就錯開（推論） |
| 9 | **同歌手不同版本的排序** | 「晴天」的原版／Live／Remastered／翻唱 | 核心歌名相同 → 分數相同 → **先遇到者勝** | 無熱門度、近期播放、播放次數、是否在「已按讚」的先驗；`coreTitle()` 還會把版本資訊刪掉 |
| 10 | **只索引第一位歌手** | 「五月天 周杰倫 合唱…」、feat. 作品 | 第二位以後的歌手不會進組合鍵 | `artists.firstOrNull()` |
| 11 | **中英夾雜整句** | 「周杰倫 Mojito」、「告五人 披星戴月的想你」 | 若 ASR 正確輸出，可命中；若英文被轉諧音，則歌手對、歌名錯，組合鍵 gate（titleSaid）也過不了 | 組合只在歌名說得出來時成立 |
| 12 | **「晴天」vs「晴天娃娃」** | 說「晴天」 | sim 0.75；有 dice 補分，但仍需靠門檻與全庫排序 | 已有針對性設計，但完全由手調 |
| 13 | **口語前綴干擾** | 「幫我放一下那個……周杰倫的晴天好不好」 | 依賴 `QueryCleaner／ALIAS_PREFIX／PLAYLIST_A` 正則 | 前後綴靠手寫清單；沒涵蓋的口語會污染 query |
| 14 | **門檻沒有校準** | 0.80／0.75／0.97／0.25（dice）／40（shortlist）／25%（titleSaid） | 不知道誤觸率與漏判率 | 全為經驗值 |
| 15 | **效能** | 每次指令重建索引、對最多 6000 首算拼音 | 未量測 | 有 8000 筆 LRU 緩解，但缺實測數字 |
| 16 | **Android 9 以下沒有拼音** | `AndroidPhonetic` SDK<29 退回小寫 | 同音字失效 | 目前已知取捨 |

> **誤觸 vs 漏判的取捨**：騎車時「放錯歌」比「找不到、改走全域搜尋」更令人惱火。評測要把**誤觸率**當第一指標（見 `5.3）。

---

## 4. 「用 Claude 額度訓練」——誠實評估

### 4.1 先講結論
1. **Claude 不能微調自己的權重**，也沒辦法直接替「Android 語音辨識引擎」或「Spotify 搜尋」做 fine-tuning。
2. 但 Claude 額度非常適合做 **「離線演算法訓練閉環」**：它擅長產生大量多樣、貼近真實的測試資料、讀失敗案例並歸納規律、寫規則與辭典。**真正執行、打分的是 JVM 單元測試（毫秒級、免費）**。
3. 手機上**不需要**每次呼叫 LLM：Claude 歸納出的規則、辭典、權重，沉澱成端上程式碼，零線上成本、延遲極低、離線可用。
4. 小型本機模型（ONNX embedding、Whisper LoRA）**目前不是優先事項**，見 `4.6。

### 4.2 閉環全貌（Eval Harness）
```
 ① 合成黃金評測集（Claude）          ② JVM 評測 harness（免費、毫秒級）
 1,500 題：口語＋N-best＋正解 ──────▶ 跑 PersonalLibraryMatcher + LocalIntentParser
                                          │  輸出：各類別 Top-1／誤觸率／p95 延遲／失敗清單
                                          ▼
 ④ 把改動寫回程式（規則／辭典／權重）  ③ 失敗分析（Claude）
 ◀────── 只看 train 切分的失敗題 ────── 歸納失敗模式、提出特徵與規則
                                          │
        重跑 ② 直到達標 → 最後用 hold-out（Claude 從未看過）驗收
```

### 4.3 階段 1：合成黃金評測集（Golden Benchmark）

**目標 1,500 題**（可擴到 3,000）。每題一個 JSON 行：
```json
{"id":"g-0421","lib":"lib07","category":"zh_en_mix",
 "nbest":["周杰倫 mojito","周杰倫 莫西托","周杰倫 摩吉托"],
 "intent":"queue_track","expect_uri":"synthetic:trk:lib07:112",
 "noise":"wind","note":"英文歌名被轉諧音"}
```
負樣本：`"expect_uri": null`（正確行為＝**不命中個人歌庫**，交給全域搜尋或不動作）。

建議分佈（共 1,500）：

| 類別 | 題數 | 說明 |
|---|---|---|
| 國語歌名／歌手＋歌名 | 250 | 乾淨與口語前綴（「幫我放一下…」「來一首…」） |
| 英文歌名 | 150 | 含縮寫（u／ur／luv）、斷詞差異 |
| 中英夾雜 | 200 | 「周杰倫 Mojito」「告五人 披星戴月的想你」；英文被轉諧音 |
| 日韓歌＋中文俗名／羅馬拼音 | 200 | 「紅蓮華／Gurenge」「夜に駆ける」「Yoru ni Kakeru」 |
| 風噪缺字／截斷 | 150 | 前兩字消失、尾字消失、中間缺字 |
| 同音錯字／多音字 | 150 | 晴／情／清；樂／行／重 |
| 台灣口音模糊音 | 150 | zh/z、ch/c、sh/s、n/l、en/eng、in/ing、f/h |
| 極短歌名 | 80 | 一～二個字／四個字母以下 |
| 同歌手多版本／翻唱 | 70 | 期望選已按讚或原版 |
| **負樣本（防誤觸）** | 100 | 閒聊、導航、不在歌庫的歌、與庫內歌名部分重疊（「晴天娃娃」vs「晴天」） |

**合成歌庫（不得使用 Spotify 內容）**：以 **MusicBrainz／Wikidata** 的公開資料（歌名、歌手、別名、語言）建立 20 份各約 300 首的假歌庫（涵蓋華語、英語、日韓、混合），**不要呼叫 Spotify API 取得歌名來建評測集**——Spotify 開發者政策禁止以其內容訓練或餵入 ML／AI 模型，也禁止拿它做 benchmarking（見 MARKET_RESEARCH）。

**讓題目貼近真實**：
- 規定 Claude 依「ASR 真實會犯的錯」產生 N-best：同音字、漏前綴、英文轉諧音、連讀、把英文拆成單字、簡繁混用。
- **校準**：Claude 憑空想像的錯誤分佈 ≠ 真實分佈。第 2 階段起用 **TTS 合成語音 ＋ 風噪／安全帽噪音 ＋ 真實 ASR** 產生一批「真 ASR 輸出」（這步用本機／雲端 ASR，不耗 Claude 額度）作為校準集；再以 opt-in 的真實回饋逐步取代合成題。
- 每題由**另一個獨立的 Claude 呼叫**驗證（「這個 N-best 像不像 ASR 會產生的？正解是否唯一？」），不合格丟棄。

### 4.4 階段 2：自動化評分與迭代（Hill-Climbing）

**harness**（`app/src/test/java/.../eval/GoldenEvalTest.kt`）：
- 讀 `eval/golden/*.jsonl` ＋ `eval/catalogs/*.json`，用 `PersonalLibraryMatcher` ＋ `VoiceResolver` 跑，不經 Android。
- JVM 測試改用 **`icu4j`**（`testImplementation`）做 Han-Latin，才與手機同一套拼音；不要用手刻 `TablePhonetic`。
- 輸出 `eval/reports/<日期>.md`：各類別 Top-1、**誤觸率（負樣本與錯命中）**、漏判率、p50／p95 延遲、與上一版比較。

**迭代規則**：
1. Claude 只能看 **train** 切分（80%）的失敗題；**hold-out（20%）封存**，只在每個階段結束時跑一次，防止過擬合。
2. 每輪流程：跑評測 → 失敗題依類別彙整（每類最多 30 題）→ Claude 歸納失敗模式 → 提出**可測試**的改動（特徵、權重、辭典、規則）→ 實作 → 重跑。
3. **參數掃描不要花 Claude 額度**：門檻、bigram 權重、shortlist 大小、短歌名保護線等數值參數，用腳本做 grid／coordinate search（毫秒級），Claude 只負責提出「該加什麼特徵」。
4. 每個改動必須：train 上進步、hold-out 不退步、誤觸率不升、p95 延遲仍達標。
5. **達標定義**（建議）：整體 Top-1 ≥ 95%（排除不可能題）、誤觸率 ≤ 1%、p95 < 30 ms（JVM，6000 首歌庫）。

**可探索的特徵／改動（由失敗分析決定優先順序）**：
- 台灣口音**模糊音正規化**後再比對：`zh/z、ch/c、sh/s、n/l、en/eng、in/ing、f/h、r/l`，並讓「模糊音造成的差異」代價低於一般錯字。
- **前綴／後綴缺失容忍**（風噪截斷）：把 query 當成歌名的後綴／前綴時給補償分。
- **英文諧音映射**：把英文歌名轉成「中文 ASR 可能產生的拼音」索引（例如 mojito→mo xi tuo／mo ji tuo／mo ji tou）。
- **假名／韓文羅馬字化**（ICU `Hiragana-Latin、Katakana-Latin、Hangul-Latin`），修正盲點 4。
- **跨語別名辭典**（見 `4.5）。
- **先驗分數**：已按讚、近期播放、同歌手的播放頻率 → 解決同名多版本的 tie-break。
- **多歌手索引**：所有歌手都進組合鍵。
- **N-best 融合**：依候選排名加權（目前取各候選最大值）。
- **持久化索引**：避免每次重建。

### 4.5 階段 3：知識蒸餾到端上（零線上成本）
把 Claude 歸納出的東西落成可審查的檔案：
- `aliases.tsv`：跨語別名辭典（中文俗名／日韓原名／羅馬字／英文名）。**每筆必須有來源（MusicBrainz 別名、Wikidata）或人工抽查**，不能只信 Claude 的記憶（防幻覺）。
- `fuzzy_initials.kt`：台灣口音模糊音映射與其代價。
- `asr_confusions.tsv`：常見 ASR 錯字／諧音對照（來自 golden 失敗＋真實回饋）。
- 調校後的權重／門檻常數與對應的評測報告。
手機端只多出幾個小資料檔與幾十行比對邏輯，**不需要任何 LLM 呼叫**。

### 4.6 選配進階：什麼時候才需要真的訓練小模型？

| 方案 | 何時值得 | 成本 | 結論 |
|---|---|---|---|
| **規則＋拼音＋模糊音＋辭典（本文主線）** | 歌庫 ≤ 1～2 萬首、ASR 錯誤型態可列舉 | 幾乎 0（Claude 額度＋工程時間） | **優先做完** |
| **辨識偏置**（`RecognizerIntent.EXTRA_BIASING_STRINGS`，Android 13+） | 想直接降低 ASR 端錯誤 | 實機實驗 | **Week 1 就試**；是否被引擎採用需實測（我未在本次查證其行為） |
| 本機 **字元／音節 embedding**（ONNX，約 5～30 MB） | 規則版 Top-1 停在約 90% 附近、剩下是長尾語意／音近錯誤；歌庫 > 1 萬首且需要排序品質 | 需要 GPU（Claude 額度**不能**代替）、訓練資料可用 Claude 合成；APK +5～30 MB、手機推論約數十 ms | 規則版平台期之後再評估 |
| **Whisper LoRA／自訓 ASR** | 真的要解 ASR 層（風噪、台灣口音）、且有 ≥ 數十小時真實行車音檔 | 需要音檔、GPU、標註；模型 40～150 MB 以上；耗電 | 屬 B2B 長線，現在不做 |
| 雲端 LLM 即時重排 | 想用 LLM 補上最後一哩 | 每次指令有延遲與成本；需網路；且 Spotify 政策禁止把其內容餵入 AI 模型，須確認送出的內容不含 Spotify Content | 只當 fallback，不當主路 |

**判斷原則**：先把 harness 與規則版做到平台期，再看「剩下的錯」是 ASR 層（要音檔與模型）還是比對層（要規則與特徵）。

### 4.7 Claude 額度／Token 預估

> **重要免責**：以下是**工程估算**，不是 Anthropic 的官方配額數字。方案的實際額度隨時變動，且 Claude Code 的 agent 迴圈會**重複讀取上下文**，實際扣額度通常是「內容 token」的數倍。**第 1 天先跑 50 題 pilot，量實際用量再外推**。

假設：golden 每題輸出約 140 tokens；每批 25 題；失敗分析每輪約 150 個失敗題。

| 階段 | 工作 | 輸入 tokens | 輸出 tokens | 小計（內容） | 備註 |
|---|---|---|---|---|---|
| A | harness＋icu4j＋載入器（Claude Code 寫程式） | 0.25～0.5 M | 0.05～0.1 M | **0.3～0.6 M** | 一次性 |
| B | 別名種子（約 1,500 首跨語歌曲 × 約 140 tokens） | 0.1 M | 0.12 M | **≈ 0.2 M** | MusicBrainz 腳本不耗額度 |
| C1 | 生成 1,500 題（60 批 × 3 k 提示＋25×140 輸出） | 0.18 M | 0.23 M | **≈ 0.4 M** | 用 prompt caching 降低提示成本 |
| C2 | 獨立驗證每題（1,500 × 約 180） | 0.23 M | 0.05 M | **≈ 0.3 M** | 不合格題重生 |
| D | 10 輪迭代（每輪：失敗報告 8 k＋原始碼 12 k 輸入、約 8 k 輸出） | 0.2 M | 0.08 M | **≈ 0.3 M** | 含 agent 重讀，實際約 ×3～5 → 1～1.5 M |
| E | 辭典 2,000 筆生成＋驗證 | 0.25 M | 0.15 M | **≈ 0.4 M** | 需對照 MusicBrainz |
| F | hold-out 驗收、回歸、報告 | 0.1 M | 0.05 M | **≈ 0.15 M** | |
| **合計** | | | | **≈ 2～2.5 M（內容）／實際扣額度約 5～9 M** | |

**可跑多快（粗估，需實測校準）**：
- 若有 Claude Max 級額度：約 **2～4 天**可完成 A～F 的第一個完整循環。
- 若只有 Pro 級額度：每個 5 小時視窗大約處理 1 批生成或 1～2 輪迭代，約 **7～14 天**（可平行排程）。
- 之後每增加一輪 golden（500 題）約 0.3～0.5 M 內容 token。

**不浪費額度的批次設計**：
1. **Pilot 先行**：50 題 → 檢查品質與每題實際 token → 再放量。
2. **固定 system prompt ＋ prompt caching**，每批只換類別與種子歌曲。
3. **JSONL 逐批寫檔＋斷點續跑**（記錄已完成批次與雜湊，重跑不重複花錢）；每筆 schema 驗證，失敗只重生該筆。
4. **分層抽樣**：每批指定類別、歌庫、噪音型態，避免模型重複同類題。
5. **去重**：對 `nbest[0]` 正規化後雜湊去重；與既有題相似度過高的丟棄。
6. **先用 baseline 過濾「太簡單」的題**（baseline 100% 且所有類別分數高的類別減少生成量），把額度花在「baseline 會錯」的區域。
7. **hold-out 永遠不給 Claude 看**，避免自己出題自己考。
8. **失敗分析只餵「每類 30 題」摘要**，不要整份報告。
9. 所有數值參數用本機腳本掃描，不用 Claude。
10. 每階段結束輸出一頁報告（指標表＋改動清單），方便下個 session 無痛接續。

### 4.8 風險與限制
- **合成≠真實**：Claude 想像的 ASR 錯誤與真實風噪錯誤分佈不同，必須用真 ASR（TTS＋噪音）與 opt-in 真實回饋校準，否則會優化到錯的地方。
- **辭典幻覺**：別名必須有外部來源或人工抽查。
- **過擬合評測集**：嚴守 train／hold-out。
- **授權／政策**：評測歌庫不得來自 Spotify 內容；真實使用者語料需 opt-in、只存文字、可刪除，並符合隱私法規。
- **ASR 才是天花板**：若 ASR 輸出已完全偏離（例如整句辨識成不相干的字），比對層救不回來——這部分靠辨識偏置、換引擎、或長期的自訓 ASR。

---

## 5. 驗收指標與工具

### 5.1 指標
| 指標 | 目標（建議） |
|---|---|
| 整體 Top-1（有解題） | ≥ 95% |
| 各類別 Top-1 | 無類別 < 85%（極短歌名可例外並單獨追蹤） |
| **誤觸率**（錯誤命中個人歌庫＋負樣本誤命中） | ≤ 1% |
| p95 比對延遲（JVM，6000 首） | < 30 ms |
| 手機端 p95（含索引） | < 100 ms |
| hold-out 與 train 差距 | < 3 個百分點 |

### 5.2 建議新增的檔案
- `app/src/test/java/com/hongpu/autosilent/features/spotify/eval/GoldenEvalTest.kt`
- `eval/golden/*.jsonl、eval/catalogs/*.json、eval/reports/*.md`
- `tools/eval/gen_golden.py`（批次生成＋驗證＋斷點續跑）、`tools/eval/sweep_params.py`
- `engine/src/main/resources/aliases.tsv` 等辭典

### 5.3 防誤觸優先
把「誤觸」定義為：負樣本命中個人歌庫、或有正解卻命中**另一首**。任何改動若使誤觸率上升，即使 Top-1 提升也不得合併。

---

## 6. 下一步（可立即開工）
1. 加 `icu4j`、寫 `GoldenEvalTest` harness，用手寫 300 題 v0 跑出 baseline 報告。
2. 做 50 題 Claude 生成 pilot，量 token 與品質。
3. 實機試 `EXTRA_BIASING_STRINGS` 的效果。
4. 針對 baseline 最差的 2～3 個類別開第一輪迭代。
