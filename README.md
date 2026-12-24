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
- 每個 key 的實際值、狀態、上次成功時間一目瞭然
- 三語界面：English / 简体中文 / 繁體中文（跟隨系統語言）
- 遙控器 DPAD 導航（明確四向焦點、聚焦白邊）
- 1080p / 720p 電視自動切換緊湊排版
- 普通 APK 安裝，**免 root、免 ADB 常駐**

## 兼容性

| 系統 | 狀態 |
|---|---|
| Google TV / Android TV（AOSP、Sony、TCL Google TV、Chromecast） | 支援（Plan A 授權即可） |
| 國內 AOSP 衍生（小米、海信、康佳、創維、TCL 國內版等） | 支援；`pm grant` 被拒時用 Plan B |
| Android 5.0 – 14（API 21–34） | 支援 |
| HarmonyOS NEXT / 鴻蒙原生 | 不支援（非 Android） |
| Tizen / webOS 等自研 TV OS | 不支援（非 APK 範圍） |

### 跨 ROM 兼容策略

只有 `safe_media_volume_enabled = 0` 當作**核心條件**（所有 AOSP 衍生 ROM 都有，直接決定
夾不夾音量）；`audio_safe_volume_state` 與 `audio_safe_csd_next_warning` 只做 best-effort —
部分 ROM 的 state 值域是 0..2，寫 3 會被改回，這種情況只顯示提示，**不算失敗、不會觸發自動暫停**。
所有寫入都會回讀驗證，被 ROM 改回就明確報錯，不會假裝成功。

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

## 編譯

不需要 Gradle，只要有 JDK 17 + Android SDK（build-tools 34.0.0、platform android-34）：

```powershell
.\scripts\build.ps1 -AndroidSdk "D:\sdk" -JdkHome "C:\jdk17"
```

```bash
ANDROID_HOME=/path/to/sdk bash scripts/build.sh
```

> `aapt2` 不支援非 ASCII 路徑，請把專案放在純英文路徑（例如 `C:\tsv_build`）再編譯。

簽名用的 keystore **不納入版本控制**（`.gitignore` 已排除 `*.jks` / `*.keystore`）。
同一把 key 才能在舊版之上覆蓋安裝並保留已授予的權限，請自行備份。

## 版本歷史

| 版本 | 重點 |
|---|---|
| v3.0 | 跨 ROM 兼容層（核心鍵 / 加固鍵分離）、Plan A + Plan B 雙授權路徑、三語界面、機型資訊列 |
| v2.2 | 修 `csd` 寫入失敗造成「假故障自動暫停」、修 1080p 電視底部被切走（~790dp → ~420dp）、還原改為三鍵刪除 |
| v2.1 | 修自動暫停狀態睇唔到原因、重裝後守護靜默失效、主執行緒寫設定、JobScheduler fallback、DPAD 焦點 |
| v2.0 | 修 `putString("999999.0")` 造成的 `NumberFormatException` 崩潰循環、15 分鐘無限重寫、開機廣播 ANR |
| v1.0 | 初版 |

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
