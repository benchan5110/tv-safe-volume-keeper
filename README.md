# 音量守衛 / Volume Guard

**Android TV / Google TV / 國內智能電視（AOSP 衍生）用嘅「安全音量三項設定」守護工具。**
純 Framework、單 Activity、無網路權限、無常駐背景服務。

Keeps the three Android *safe volume* global settings pinned after boot, standby and app updates.
Plain framework API, single Activity, no INTERNET permission, no always-on service.

```
safe_media_volume_enabled      = 0
audio_safe_volume_state        = 3
audio_safe_csd_next_warning    = 4102444800
```

---

## 為什麼需要

Android 的「安全音量」（把最大音量夾在 60%、每次開機彈一次警告）會把電視音量鎖死，
每次開機都要手動解鎖。三項 global 設定可以關掉它，但：

- 系統更新、部分 ROM 的「電視管家」清理、出廠重設都會把它改回；
- 很多教程給的指令（`settings put global ... 999999.0`）寫的是**小數**，而系統用
  `getLong()` 讀同一個 key，會拋 `NumberFormatException` —— 這是部分機型「開機卡死 / 冇聲 /
  系統界面不停重啟」的真正原因；
- 粗暴寫一個常駐服務每分鐘檢查，反而會令低階機頂盒卡頓。

本 App 的做法：只寫真正偏離的值、失敗就自我暫停、開機與更新後補一次、其餘時間零寫入。

## 功能

- 一鍵套用 / 一鍵還原（還原＝三鍵全部刪除，回到出廠值）
- 開機、App 更新後、每 6 小時低頻檢查；值正確時**不寫任何東西**
- 連續 3 次寫入失敗自動暫停，避免拖慢系統
- **每日看門狗**：就算國產 ROM 把 job 清掉，最壞 24 小時內也會自癒（一日一次喚醒）
- 每個 key 的實際值、狀態、上次成功／上次檢查時間一目瞭然，並顯示排程是否仍然存活
- 三語界面：English / 简体中文 / 繁體中文（跟隨系統語言）
- 遙控器 DPAD 導航（明確四向焦點、聚焦白邊）
- 1080p / 720p 電視自動切換緊湊排版
- 普通 APK 安裝，**免 root、免 ADB 常駐**

> 為什麼要「每日看門狗」：國產 ROM 的「電視管家 / 省電」會把 JobScheduler 的 job 直接 cancel，
> 被 cancel 之後系統**不會**再叫它，App 又不在跑 —— 守護會靜靜死亡，直到你下次開 App 才發現。
> 看門狗是一個 24 小時的非精確鬧鐘（`setAndAllowWhileIdle`，不需要 `SCHEDULE_EXACT_ALARM` 權限），
> 醒來只做「檢查排程 + 必要時補一次」，代價是一日一次喚醒，換來最壞 24 小時內自癒。

## 兼容性

| 系統 | 狀態 |
|---|---|
| Google TV / Android TV（AOSP、Sony、TCL Google TV、Chromecast） | 支援（Plan A 授權即可）；**若該機根本未實作安全音量（入門級 Google TV 常見），v3.5 會直接標示「未實作」並停止排程** |
| 國內 AOSP 衍生（小米、海信、康佳、創維、TCL 國內版等） | 支援；`pm grant` 被拒時用 Plan B |
| Android 5.0 – 14（API 21–34） | 支援 |
| Samsung Tizen TV | **另版移植**：`platforms/tizen`（`.wgt`，可真正鎖音量） |
| HarmonyOS NEXT / 鴻蒙原生 | **另版移植**：`platforms/harmony`（`.hap`，第三方只能控制應用自身音量） |

> Tizen 與 HarmonyOS NEXT 都不是 Android，**APK 一定裝不上**，必須各自打包成
> `.wgt` / `.hap`。移植細節與平台能力對照見 [`platforms/PORTING.md`](platforms/PORTING.md)。

### 跨 ROM 兼容策略

只有 `safe_media_volume_enabled = 0` 當作**核心條件**（所有 AOSP 衍生 ROM 都有，直接決定
夾不夾音量）；`audio_safe_volume_state` 與 `audio_safe_csd_next_warning` 只做 best-effort —
部分 ROM 的 state 值域是 0..2，寫 3 會被改回，這種情況只顯示提示，**不算失敗、不會觸發自動暫停**。
所有寫入都會回讀驗證，被 ROM 改回就明確報錯，不會假裝成功。

### 能力探測（v3.5）

寫入之前先確認**本機到底有沒有這個功能**：開啟安全音量的機型，開機時 AudioService 一定會寫
`safe_media_volume_enabled`（1 或 0）。三條 key 全部不存在 = 系統從來沒有載入這個機制
（Android TV / Google TV 十分常見，因為電視用 HDMI／光纖出聲，沒有耳機音量場景）。

這種情況舊版會照寫、回讀又真的讀到 0，於是顯示「已生效」——**假成功**：寫的是一個死 key，
音量提示不會消失。v3.5 改為：

- 直接顯示「此電視未實作安全音量，無需守衛」；
- **取消所有排程**（不再每 6 小時 + 每日叫醒電視，對 1 GB RAM 的入門機尤其重要）；
- 保留「強制套用（進階）」按鈕，給少數會延後建立 key 的 ROM 一個出口。

想知道自己的電視屬於哪種，開 App 看「能力：」那一行，或用 adb：

```bash
adb shell settings get global safe_media_volume_enabled   # null = 未實作
```

### Google TV 專項（v3.6）

電視同手機最大分別：**它一日有十幾小時在待機，而 Google TV 會主動限制少用的 sideload App**。
所以「排程存在」不等於「排程會跑」。App 內「背景：」與「自動移除權限：」兩行就是量這三件事：

| 指標 | 取法 | 對守護的影響 |
|---|---|---|
| 電池優化 / App Standby | `PowerManager.isIgnoringBatteryOptimizations` + `UsageStatsManager.getAppStandbyBucket` | 未豁免時 6 小時檢查會被丟進 maintenance window，可能一日只跑一次 |
| 待機群組 | 同上（exempt / active / working set / frequent / rare / **restricted**） | `restricted` = job 幾乎不跑，等於守護已死 |
| 自動移除未使用權限 | AppOps `android:auto_revoke_permissions_if_unused` | 閒置數月後連 `WRITE_SECURE_SETTINGS` 一併撤銷，連 watchdog 都救不回（App 已不允許運行） |

兩個按鈕都只是「帶你去開關」，不會偷偷改系統：

- **允許背景運行** → `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`（多數 Google TV 有這個對話框，**免 adb**），
  不支援時退回「電池優化」清單頁。
- **應用程式設定** → 本 App 的系統詳情頁，關掉「如果未使用則暫停應用程式活動」／「移除權限」。
  注意部分 Google TV 把這選項收在「應用程式 → 特殊應用程式存取權」。

> 為此 manifest 增加 `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` 權限。上 Google Play 會被政策擋，
> 本 App 是 sideload 工具，不受此限。

## 安裝

1. 下載 Releases 內的 APK，傳到電視安裝（普通 APK）。
2. 開 App → 按「複製 adb 腳本」→ 在電腦執行 **Plan A**：

```bash
adb shell pm grant com.chank.tvsafevolume android.permission.WRITE_SECURE_SETTINGS
```

3. 回電視按「重新檢查」→「立即套用」，狀態顯示「守護中，設定已生效」。

### Plan B（某些國內 ROM 會拒絕 `pm grant`）

```bash
adb shell settings put global safe_media_volume_enabled 0
adb shell settings put global audio_safe_volume_state 3
adb shell settings put global audio_safe_csd_next_warning 4102444800
adb shell settings get global safe_media_volume_enabled
```

Plan B 直接由 adb 寫入，App 只負責檢查與顯示，不需要任何權限。

### 移除

App 內按「停用並還原」（三鍵刪除，回出廠值），再解除安裝即可。
如果之前被舊版寫壞過，先清掉非法小數值：

```bash
adb shell settings delete global audio_safe_csd_next_warning
```

## 其他平台（Tizen / HarmonyOS NEXT）

兩個平台都**不是 Android**，APK 裝不上；而且「安全音量三項設定」只存在於 AOSP，
所以移植的是**功能**（音量上限 / 預設音量還原），不是設定鍵。

| 平台 | 目錄 | 能鎖系統音量？ | 開機自啟 | 打包 |
|---|---|---|---|---|
| Samsung Tizen TV | `platforms/tizen` | ✓（`tizen.tvaudiocontrol` 0–100） | ✗ 需 partner 證書 | `tizen package -t wgt` |
| HarmonyOS NEXT | `platforms/harmony` | ✗ `setVolume` 為系統接口 | ✗ | DevEco + AGC 簽名 |

```bash
# Tizen
cd platforms/tizen && tizen package -t wgt -s <profile>
```

完整說明、限制與簽名步驟：[`platforms/PORTING.md`](platforms/PORTING.md)。

### CI：自動打包 Tizen `.wgt`

`.github/workflows/tizen-wgt.yml` 會在 GitHub Actions 上靜默安裝 Tizen Studio CLI
（`web-cli_Tizen_Studio_5.5_ubuntu-64.bin`）、簽名、打包並上傳 artifact：

- 觸發：手動 `workflow_dispatch`、推送 `tizen-v*` tag、或改動 `platforms/tizen/**`；
- 簽名：有 Secrets 就用你的三星作者證書，沒有就即棄自簽（只適合開發模式電視／模擬器）；
- 產物：Artifact `VolumeGuard-wgt`；打 tag 時自動附到 Release。

要接上自己的證書，在倉庫 Secrets 加兩個：

| Secret | 內容 |
|---|---|
| `TIZEN_AUTHOR_P12_BASE64` | 作者證書 `author.p12` 的 base64（`base64 -w0 author.p12`） |
| `TIZEN_AUTHOR_P12_PASSWORD` | 該 p12 的密碼 |

> Tizen 與 HarmonyOS NEXT 不做 CI：前者已在 Actions 上打包（見下），後者要華為 AGC 證書 + DevEco，
> 在公開 runner 上無法可靠完成，維持本機打包。

已驗證的產物：[`tizen-v1.0.0`](https://github.com/benchan5110/tv-safe-volume-keeper/releases/tag/tizen-v1.0.0)
（`VolumeGuard.wgt`，15.4 KB，內含 `author-signature.xml` + `signature1.xml`）。

CI 上有兩個坑已處理掉，改 workflow 時不要踩：

1. `tizen certificate` 沒有輸出路徑參數，`-f author` 會固定寫到 `<tizen-studio-data>/keystore/author/author.p12`
   （而且它會自動補 `.p12`，所以 `-f author.p12` 會變成 `author.p12.p12`）；
2. `tizen` 用 GNOME keyring 加密 profile 內的密碼，`security-profiles add` 與 `tizen package`
   必須在同一個已解鎖的 keyring session 內，否則報 `Invaild password`。workflow 用
   `dbus-run-session` + `gnome-keyring-daemon --replace --unlock` 包住，並重試 3 次。

## 編譯

不需要 Gradle，只要有 JDK 17 + Android SDK（build-tools 34.0.0、platform android-34）：

```powershell
.\scripts\build.ps1 -AndroidSdk "D:\sdk" -JdkHome "C:\jdk17"
```

```bash
ANDROID_HOME=/path/to/sdk JDK_HOME=/path/to/jdk17 bash scripts/build.sh
```

> `aapt2` 不支援非 ASCII 路徑，請把專案放在純英文路徑（例如 `C:\tsv_build`）再編譯。
> Windows 用 `build.ps1`（`-AndroidSdk` / `-JdkHome` / `-Keystore` / `-Variant`），
> macOS / Linux 用 `build.sh`（對應環境變數 `ANDROID_HOME` / `JDK_HOME` / `KEYSTORE` / `VARIANT`）。

簽名用的 keystore **不納入版本控制**（`.gitignore` 已排除 `*.jks` / `*.keystore`）。
同一把 key 才能在舊版之上覆蓋安裝並保留已授予的權限，請自行備份。

## 版本歷史

| 版本 | 重點 |
|---|---|
| v3.6 | Google TV 專項：量度並顯示電池優化／App Standby 群組／「自動移除未使用權限」，兩個一鍵按鈕帶你去開關（免 adb）；順手修 v3.5 判定「未實作」後畫面仍顯示「待補回」的時序問題 |
| v3.5 | 修正**假成功**：寫入前先探測本機有無實作安全音量，沒有就標示「未實作」、停止一切寫入與排程（不再叫醒 1 GB RAM 的電視），另加「強制套用」出口與能力診斷行 |
| v3.4 | 補強最弱的一環 —— 排程可靠性：新增 **每日看門狗**（job 被 ROM 清掉後，最壞 24 小時內自癒）、`ensure()` 會補掛被清掉的看門狗、UI 新增「排程存活」與「上次檢查」診斷行；`build.ps1` 補上 README 一直寫住但唔存在的 `-JdkHome`，`build.sh` 支援 `VARIANT` / `JDK_HOME` |
| v3.3 | 修 5 項狀態一致性問題：還原對「key 本來不存在」誤報失敗、還原只驗證一鍵、「失敗計數＋暫停」非原子寫入、UI 與背景 job 的寫入交錯、開 App 見到「待補回」卻不會即場補；「立即套用」失敗時不再丟失已自動暫停狀態 |
| v3.2 | 修 8 項殘留問題：開機補回後冇續期（JobScheduler 不可用的機型守護永久斷）、停用後仍每 6 小時叫醒系統、開機 job 無法跨重啟、`cancel()` 未清排程時間戳、「重新檢查」顯示舊結論、處理中仍被舊刷新覆寫、暫停次數顯示 0、已停用機型每次開機仍排一次無用 job |
| v3.1 | 修 9 項會令電視卡頓／ANR／守護失效的隱患（主執行緒讀寫設定、開機廣播直接寫入、排程被 ROM 清掉後永久失效、暫停原因誤報、還原靜默失敗等）；新增 Tizen `.wgt` 版（真正鎖音量）、HarmonyOS NEXT ArkTS 參考實作與平台能力對照文件 |
| v3.0 | 跨 ROM 兼容層（核心鍵 / 加固鍵分離）、Plan A + Plan B 雙授權路徑、三語界面、機型資訊列 |
| v2.2 | 修 `csd` 寫入失敗造成「假故障自動暫停」、修 1080p 電視底部被切走（~790dp → ~420dp）、還原改為三鍵刪除 |
| v2.1 | 修自動暫停狀態睇唔到原因、重裝後守護靜默失效、主執行緒寫設定、JobScheduler fallback、DPAD 焦點 |
| v2.0 | 修 `putString("999999.0")` 造成的 `NumberFormatException` 崩潰循環、15 分鐘無限重寫、開機廣播 ANR |
| v1.0 | 初版 |

<details>
<summary>v3.6 修的是「在電視上靜靜死掉」（點擊展開）</summary>

問題不在程式碼錯，而在**電視的使用模式與手機完全不同**：一日十幾小時待機、記憶體少、
系統會主動收拾「不常用的 sideload App」。於是三件事會令守護無聲無息停擺，
而 App 之前完全冇量度，用戶只見「守護中」卻其實早就斷了。

| 死法 | 原因 | v3.6 的處理 |
|---|---|---|
| job 被丟進 maintenance window | 未豁免電池優化，Doze／App Standby 把 6 小時 job 壓到一日一次甚至不跑 | 顯示「背景：未豁免（standby: rare）」，一鍵「允許背景運行」（免 adb） |
| 被降到 RESTRICTED | 系統判定極少使用，job 幾乎不執行 | 顯示 RESTRICTED 並明確提示「守護幾乎跑不動」＋去應用程式設定 |
| 閒置數月被撤銷權限 | 「如果未使用則暫停應用程式活動」／自動移除權限，連 `pm grant` 的都收走 | 顯示「自動移除權限：未豁免」，帶去系統詳情頁關掉 |

技術取法：`PowerManager.isIgnoringBatteryOptimizations()`、
`UsageStatsManager.getAppStandbyBucket()`、AppOps `android:auto_revoke_permissions_if_unused`。
全部是本機唯讀查詢，不上傳、不改設定；只有你按下按鈕才會開系統頁。

另外修好一個 v3.5 遺留的時序問題：`Guard.run()` 判定「未實作」後會清 `enabled`，
但畫面用的快照是判定前讀的，於是會短暫顯示「守護中，設定待補回」，要再刷新一次才正確。

</details>

<details>
<summary>v3.5 修的是「假成功」（點擊展開）</summary>

問題不在寫入邏輯，而在**寫入之前沒有確認本機到底有沒有這個功能**。

Android TV / Google TV 預設不會開啟 `config_safe_media_volume_enabled`（電視用 HDMI／光纖輸出，
沒有「戴耳機聽太大聲」這個場景），所以 AudioService 從頭到尾沒有建立過那三條 key。
舊版照寫 `enabled = 0`，回讀又真的讀到 `0` → 顯示「守護中，設定已生效」。

實際上寫進去的是一個**沒有任何人讀取**的死值，音量提示照樣會彈。

| 情況 | v3.4 | v3.5 |
|---|---|---|
| 機型有實作（多數國內 AOSP / Sony 等） | 正常 | 正常，行為不變 |
| 機型冇實作（入門 Google TV，如 TCL S5K） | 顯示「已生效」（假成功），仍然每 6 小時 + 每日叫醒電視 | 顯示「此電視未實作安全音量，無需守衛」，**取消全部排程**，另留「強制套用（進階）」 |
| 想自己核實 | 要自己用 adb 查 | 開 App 看「能力：」一行 |
| 之後 ROM 更新真的加上了功能 | — | 偵測到 key 出現就自動清掉「未實作」標記，可以正常使用 |

對 1 GB RAM 的入門機（例如 TCL S5K 這類 1 GB + 8 GB 的 FHD QLED）意義最大：
連每日一次的無意義喚醒都不再有。

</details>

<details>
<summary>v3.4 補強了什麼（點擊展開）</summary>

問題不是單一 bug，而是整體最弱的一環：**排程一旦被 ROM 清掉，就沒有任何東西會把它拉回來**。

| 弱點 | 之前的行為 | 現在 |
|---|---|---|
| job 被 ROM 清理 | 只有下次開 App 的 `ensure()` 才會發現；幾日不開 App 就一直冇守護 | 每日看門狗鬧鐘，最壞 24 小時內自癒 |
| 看門狗／鬧鐘被清 | 無從得知 | `ensure()` 每次都會補掛看門狗 |
| 用戶無法判斷守護有冇斷 | 只看到「上次成功」，而值一直正確時它不會更新 | 新增「上次檢查」＋「排程：6 小時 job ✓ / 每日看門狗 ✓」診斷行 |
| README 寫 `build.ps1 -JdkHome` | 參數根本不存在，照抄會報錯 | 真正加上 `-JdkHome` |
| `build.sh` 輸出固定叫 `音量守衛.apk` | 打多個版本時互相覆蓋 | 支援 `VARIANT`（預設 `v3.4`）與 `JDK_HOME` |

</details>

<details>
<summary>v3.3 修掉的 5 項（點擊展開）</summary>

| # | 問題 | 後果 | 修法 |
|---|---|---|---|
| 1 | `restore()` 用 `delete()` 的回傳行數判斷成功 | key 本來唔存在時回傳 0 → 當成失敗，再 `putString(null)`（部分 ROM 對 null 拋 `IllegalArgumentException`）→ 明明已還原都報「還原失敗」 | 一律以「回讀係 null」為成功標準，失敗再寫 null 重試 |
| 2 | 還原只驗證 `safe_media_volume_enabled` | `state` / `csd` 刪唔掉會靜靜留低，等於半還原 | 三鍵逐一回讀，仍存在就報 `ERR_WRITE` |
| 3 | 「失敗計數 + 暫停」分兩次 `apply()` | 程序在中間被 ROM 殺掉 → `fail=3` 但 `paused=false`，之後每 6 小時再白試三次 | 新增 `Prefs.recordFailure()`，一次 commit 寫齊 |
| 4 | 只有 `Guard.run()` 加鎖，`enable()` / `disable()` 冇 | 6 小時 job 正在寫入時用戶按「停用並還原」，兩邊寫入交錯 → 可能「還原完又被寫回 0」 | 三個入口全部 `synchronized` |
| 5 | 開 App 見到「守護中，設定待補回」時唔會補 | 要等 6 小時 job 或用戶手動按鈕，白等 | 開 App 即場 `Guard.run()` 一次（失敗照樣計入 3 次上限） |

另外：「立即套用」之前會先清 `paused`，失敗時就把「已自動暫停」狀態靜靜抹掉；現在只在真正成功時才清。

</details>

<details>
<summary>v3.2 修掉的 8 項（點擊展開）</summary>

| # | 問題 | 後果 | 修法 |
|---|---|---|---|
| 1 | `KeepAlarmReceiver` 的開機補回分支沒有續期週期排程 | JobScheduler 被 ROM 精簡的機型，開機跑完一次就永久斷守護 | 兩條路徑（job / alarm）成功後都 `Scheduler.schedule()` |
| 2 | `KeepJobService` 在守護已停用／暫停時仍保留 6 小時週期 job | 每 6 小時無意義叫醒 CPU，省電 ROM 會更積極殺 App | 非 active 時 `Scheduler.cancel()` |
| 3 | 開機補回 job 設 `setPersisted(false)` | 電視在 45 秒窗口內被拔電／重啟，補回直接漏掉 | 改持久 job，重啟後仍會補一次 |
| 4 | `Scheduler.cancel()` 沒清 `lastSchedule` | API 21–23 的 `ensure()` 以為「仍在排程」，之後不再重排 | cancel 時清零時間戳 |
| 5 | 「重新檢查」的 toast 讀上一輪渲染的結果 | 剛改完狀態立即按，會顯示舊結論 | 刷新帶 callback，用新快照出 toast |
| 6 | `startBusy()` 沒有令在飛的刷新失效 | 舊刷新回來時把「處理中…」覆寫成舊狀態，看起來像按了沒反應 | `startBusy()` 遞增 token |
| 7 | 暫停狀態的失敗次數可能為 0（舊版升級／SP 寫入失敗） | 顯示「連續 0 次失敗」 | 顯示時取 `max(fail, MAX_FAIL)` |
| 8 | 已停用（或已暫停）的機型每次開機仍排一個無用 job | 多一次 45 秒喚醒 | 只在「啟用中」或「從未初始化」時排 |

</details>

<details>
<summary>v3.1 修掉的 9 項（點擊展開）</summary>

| # | 問題 | 後果 | 修法 |
|---|---|---|---|
| 1 | `MainActivity` 在主執行緒做 6~9 次 `Settings.Global` 讀取（含 `refresh()` 內再讀 3 次） | 低端電視盒開 App／返回前台卡頓，甚至 ANR | 改為背景執行緒讀一次快照，`runOnUiThread` 純文字渲染，並用 token 丟棄過期結果 |
| 2 | `BootReceiver` 在開機廣播內直接寫系統設定 | 開機時 SettingsProvider／AudioService 未就緒會阻塞，`goAsync` 約 10 秒預算用完即被殺，寫入可能做一半 | 廣播只排一個 45 秒後的一次性 job，等系統穩定才 adopt + 補寫 |
| 3 | 國產 ROM 的清理／省電會 cancel job，periodic job 被 cancel 後不會自己回來 | 守護開機後跑一次就永久失效 | 新增 `Scheduler.ensure()`：開 App、每次檢查後自檢排程是否存在，缺就重排（API 24+ 用 `getPendingJob`，21–23 用上次排程時間） |
| 4 | 自動暫停後 UI 讀 `Keeper.errCode()`，而該值已被下次調用重置為 `ERR_NONE` | 明明寫入被拒，卻顯示「系統限制」 | 暫停時把錯誤碼／明細寫入 `Prefs`，UI 改讀 Prefs |
| 5 | `restore()` 只用 `ContentResolver.delete()` | 部分 ROM 拋 `SecurityException` 或靜默無效 → 按了還原但安全音量仍被關掉 | delete 失敗則 `putString(key, null)`，最後回讀驗證 `enabled != 0` |
| 6 | `ensureCsd()` 寫完不回讀 | 寫不進去也當成功 | 加回讀，不符即記 soft error（不觸發自動暫停） |
| 7 | `finishBusy()` 只檢查 `isFinishing()` | Activity 已銷毀仍操作 View | 加 `isDestroyed()` 檢查（含 `applyBtn.post` 與刷新回呼） |
| 8 | `versionCode=5` 不變 | 無法覆蓋升級 | 升 `versionCode=6` / `versionName="3.1"`，五個語系 `version` 同步改 `v3.1` |
| 9 | `BootReceiver` 用同一個 60 秒去重變數 | `BOOT_COMPLETED` 會把 `MY_PACKAGE_REPLACED` 吞掉，App 更新後 job 被清卻不補 | 按 action 分開去重 |

</details>

<details>
<summary>v1.0 的具體 bug（點擊展開）</summary>

| # | 問題 | 後果 |
|---|---|---|
| 1 | `audio_safe_csd_next_warning` 用 `putString` 寫 `"999999.0"` | 系統用 `getLong()` 讀，`Long.parseLong` 拋 `NumberFormatException`；部分 ROM 在音頻服務 / system_server 內直接拋出 → 開機卡死、冇聲、介面重啟 |
| 2 | `isApplied()` 字串比對 `"999999.0"` | 值被存成整數後永遠對不上 → 每 15 分鐘重寫 |
| 3 | 先寫 `state=3` 再寫 `enabled=0` | 中間態令開機時音量仍可能被夾 |
| 4 | 每 15 分鐘 `setInexactRepeating(ELAPSED_REALTIME)` | 待機不響、喚醒時又無謂寫 settings |
| 5 | `BootReceiver` 主執行緒同步寫 3 個 global | 開機時 SettingsProvider 未就緒，>10 秒即 ANR → 卡在開機畫面 |
| 6 | 還原寫 `state=0`（非法值） | 留下奇怪狀態 |
| 7 | 還原後再開 App 又自動排程 | 等於冇還原 |
| 8 | `BootReceiver exported="true"` | 任何 App 都能觸發系統設定寫入 |

</details>

## License

見 [LICENSE](LICENSE)。
