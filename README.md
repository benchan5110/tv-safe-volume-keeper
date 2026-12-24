# 音量守衛 · Safe Volume Keeper

[繁體中文](#繁體中文) · [English](#english)

---

## 繁體中文

### 這是什麼

Android TV / Google TV 上的小工具 App：**開機後自動維持三項「安全音量」設定**，令電視唔會再跳音量警告、唔會自動壓低音量。

它只做三件事，全部寫入 `Settings.Global`：

| Key | 值 | 作用 |
|---|---|---|
| `audio_safe_volume_state` | `3` | 標記「已確認安全音量提示」 |
| `safe_media_volume_enabled` | `0` | 關閉「累計聆聽 20 小時自動降音量」 |
| `audio_safe_csd_next_warning` | `999999.0` | 把 CSD 聲音劑量警告門檻推到極高（Android 14+） |

本來用 adb 打三行就搞定，但重啟後部分 ROM 會復原，每次都要重新連 adb。這個 App 就是為了省掉這一步。

### 為什麼需要一次性授權

寫 `Settings.Global` 需要 `WRITE_SECURE_SETTINGS`，屬系統級權限，App 自己申請不到，必須經 adb 授權一次：

```bash
adb shell pm grant com.chank.tvsafevolume android.permission.WRITE_SECURE_SETTINGS
```

**只需要做一次。** 之後無論開機、待機、拔電，App 都會自己補回，唔需要電腦、唔需要 root。

---

## ⚠️ 安全事項（必讀）

### 1. 這次授權等於交出一把「改系統設定」的萬用鑰匙

`WRITE_SECURE_SETTINGS` 屬簽名級（signature-level）權限。取得它的 App 可以改寫**任何** `settings global` / `secure` / `system` 項目，不限於本 App 用的三項。所以：

- 只對你信得過的 APK 執行 `pm grant`
- 不要把同一句指令套用在來源不明的 APK 上
- 授權可以隨時收回：

```bash
adb shell pm revoke com.chank.tvsafevolume android.permission.WRITE_SECURE_SETTINGS
```

### 2. 本 App 會做什麼、不會做什麼

**會做：**

- 讀寫上述三項 `Settings.Global`
- 接收開機廣播，設定一個 15 分鐘重複的鬧鐘做檢查

**不會做：**

- 沒有 `INTERNET` 權限（Manifest 只申請 `WRITE_SECURE_SETTINGS` 與 `RECEIVE_BOOT_COMPLETED`），無網絡請求、無上報、無統計
- 沒有背景常駐服務、無 root、不碰 system / vendor 分區

自行核實的方法：

```bash
aapt2 dump permissions 音量守衛.apk
```

或直接看 repo 內的 `app/AndroidManifest.xml`。

### 3. 被關掉的是「系統聽力保護」

- `safe_media_volume_enabled=0` 與被推遠的 CSD 警告，代表系統不再因為「聽太久／太大聲」而自動降音量或彈提醒
- 長時間大音量收聽（尤其耳機、藍牙耳機）造成的聽力損傷**不可逆**，風險自負
- 建議日常維持在 60% 以下音量；用耳機時另行開啟系統或耳機自帶的音量上限
- 家中有小朋友使用這台電視的話，建議不要套用，或改用電視端的兒童模式／音量上限

### 4. 不會影響的部分（可以放心）

- 不改動 system / vendor 分區、不解鎖 bootloader、不需要 root
- 不影響畫質、解碼、HDR、開機速度、OTA 更新
- 三項都只是普通的 global 設定值，性質等同在系統設定頁調音量級別

### 5. 保固與合規

修改系統設定由使用者自行承擔。本 App 以 MIT 授權「按現狀（AS IS）」提供，不附任何明示或暗示保證。

---

## 注意事項

1. **授權只做一次，但並非永久免疫**：更換簽名重裝、恢復原廠設定、刷寫固件之後，`pm grant` 會失效，需要重做一次。
2. **部分廠商 ROM 會寫死**：如果 ROM 每次開機都由系統服務重設這幾項，App 只能在開機後補回，中間可能有幾秒是原值；少數 ROM 甚至會反覆覆蓋。
3. **深度待機會延後檢查**：15 分鐘週期用的是 inexact alarm，電視深度休眠時可能延後到喚醒後才執行，屬正常行為，不是失效。
4. **主要針對電視喇叭**：Android 14+ 的 CSD 聲音劑量機制主要作用於耳機／藍牙輸出，內建喇叭多數不觸發，因此這一項對電視的實際影響有限。
5. **可能與其他音量類 App 衝突**：SoundAssistant、音量增強／等化器類工具若同時修改同一批 key，會互相覆蓋，出現「改了又彈返」屬預期現象。
6. **多用戶／訪客帳戶**：`global` 設定是全機共用，但 App 只在安裝它的那個用戶下接收開機廣播，切換用戶後可能不會自動補回。
7. **還原方法**：App 內按「還原預設」，或手動執行：

```bash
adb shell settings put global audio_safe_volume_state 0
adb shell settings put global safe_media_volume_enabled 1
adb shell settings delete global audio_safe_csd_next_warning
```

8. **不建議在手機上照搬**：這套設定是為「固定場所、喇叭輸出」的電視而設。手機戴耳機時關掉聽力保護，風險高得多。

---

### 安裝

1. 下載 Release 內的 APK，用電視上的檔案管理器安裝（或 `adb install -r 音量守衛.apk`）
2. 開 App，畫面上會顯示「權限：未取得 ✘」
3. 用電腦或手機 Termux 執行上面那句 `pm grant`
4. 回 App 按「重新檢查」→ 見到「權限：已取得 ✔ / 狀態：設定已生效」即成

手機免電腦做法：

```bash
pkg install android-tools
adb connect 192.168.1.210:5555
adb shell pm grant com.chank.tvsafevolume android.permission.WRITE_SECURE_SETTINGS
```

### App 內操作

- **立即套用** — 手動寫入三項設定
- **還原預設** — 改回 `0 / 1` 並刪除 CSD key，同時停掉定時檢查
- **重新檢查** — 重新讀取權限與目前值
- **複製授權指令** — 把 adb 指令複製到剪貼板

### 自動維持機制

- `BOOT_COMPLETED` / `LOCKED_BOOT_COMPLETED` / `QUICKBOOT_POWERON` 廣播後重寫
- 另外每 15 分鐘檢查一次（`AlarmManager` inexact repeating），值被改走就寫回
- 開 App 時亦會即時套用

### 系統需求

- Android 5.0（API 21）或以上，已測試目標 Android 14（API 34）
- 支援遙控器方向鍵操作，已加入 Leanback banner，會出現在 Android TV 主畫面

### 編譯

不需要 Gradle，直接用 Android SDK 的 build-tools 手動建置。

Windows：

```powershell
.\scripts\build.ps1 -AndroidSdk "C:\path\to\sdk"
```

Linux / macOS / CI：

```bash
ANDROID_HOME=/path/to/sdk bash scripts/build.sh
```

兩者都會輸出已簽名的 `out/音量守衛.apk`。

> 專案內附 `tvkey` 自簽 keystore 腳本邏輯；正式發佈請換成自己的 keystore。

### 風險提示

完整的安全與注意事項見上文「⚠️ 安全事項（必讀）」與「注意事項」兩節。一句話總結：**關掉的是系統聽力保護，長時間大音量（尤其耳機）的損害自負；其餘系統行為不受影響。**

### License

MIT

---

## English

### What it is

A tiny Android TV / Google TV app that **keeps three "safe volume" global settings pinned after every boot**, so the TV stops nagging with volume warnings and stops auto-limiting the volume.

It writes only these three `Settings.Global` keys:

| Key | Value | Effect |
|---|---|---|
| `audio_safe_volume_state` | `3` | Marks the safe-volume prompt as acknowledged |
| `safe_media_volume_enabled` | `0` | Disables the "20 hours of listening" auto volume reduction |
| `audio_safe_csd_next_warning` | `999999.0` | Pushes the CSD sound-dose warning threshold out of reach (Android 14+) |

Doing it by hand takes three adb commands, and on many ROMs the values revert on reboot. This app removes that chore.

### One-time permission

Writing `Settings.Global` requires `WRITE_SECURE_SETTINGS`, a signature-level permission that must be granted once over adb:

```bash
adb shell pm grant com.chank.tvsafevolume android.permission.WRITE_SECURE_SETTINGS
```

After that, no PC and no root are needed — the app re-applies the values on boot and every 15 minutes.

### Install

1. Grab the APK from Releases and sideload it (`adb install -r`, or any file manager on the TV)
2. Open the app — it will report the permission as missing
3. Run the `pm grant` command above from a PC or Termux
4. Tap **Recheck** — status turns green

### How it stays applied

- Rewrites on `BOOT_COMPLETED`, `LOCKED_BOOT_COMPLETED`, `QUICKBOOT_POWERON`
- Re-checks every 15 minutes via an inexact `AlarmManager` repeat
- Applies immediately when the app is opened

### Requirements

- Android 5.0 (API 21)+, targets API 34
- D-pad friendly UI, Leanback banner included, appears on the Android TV home screen

### Build

No Gradle required — plain `aapt2` / `javac` / `d8` / `apksigner` pipeline.

```powershell
.\scripts\build.ps1 -AndroidSdk "C:\path\to\sdk"      # Windows
```

```bash
ANDROID_HOME=/path/to/sdk bash scripts/build.sh       # Linux / macOS / CI
```

Output: signed `out/音量守衛.apk`.

## ⚠️ Safety & Cautions

**The one-time grant is powerful.** `WRITE_SECURE_SETTINGS` is a signature-level permission: any app holding it can rewrite **any** `settings global` / `secure` / `system` value, not just the three used here. Only grant it to APKs you trust, and revoke it any time with:

```bash
adb shell pm revoke com.chank.tvsafevolume android.permission.WRITE_SECURE_SETTINGS
```

**What this app does / does not do.**

- Does: read and write the three `Settings.Global` keys above; listen for boot broadcasts; set one repeating 15-minute alarm.
- Does not: request `INTERNET` (the manifest only declares `WRITE_SECURE_SETTINGS` and `RECEIVE_BOOT_COMPLETED`), make network calls, collect data, run a resident background service, use root, or touch system/vendor partitions. Verify yourself with `aapt2 dump permissions` or by reading `app/AndroidManifest.xml`.

**Hearing protection is what gets disabled.** With `safe_media_volume_enabled=0` and the CSD warning pushed out of reach, the system will no longer lower the volume or nag after long loud sessions. Hearing damage from prolonged loud listening — especially on headphones or Bluetooth — is irreversible and is at your own risk. Keep everyday levels below ~60%, keep an earphone-side volume cap enabled, and skip this app if children use the TV.

**Not affected:** system partitions, bootloader, root status, picture quality, decoding, HDR, boot time, OTA updates. The three keys are ordinary global settings, equivalent in nature to changing a sound level in the system settings UI.

**Cautions.**

1. The grant is not permanent: re-signing, factory reset or flashing firmware invalidates it — re-run `pm grant`.
2. Some vendor ROMs rewrite these keys on every boot; the app can only restore them after boot, and a few ROMs fight back.
3. The 15-minute check uses an inexact alarm, so it may slip in deep standby — this is normal, not a failure.
4. On Android 14+ the CSD dose mechanism mainly targets headphone/Bluetooth output; built-in speakers rarely trigger it.
5. Other volume tools (SoundAssistant, equalizers) that write the same keys will fight this app.
6. `global` settings are per-device, but the boot receiver runs only under the installing user; switching users may skip the auto-restore.
7. Restore at any time: tap **還原預設** in the app, or run the three `settings put` / `settings delete` commands shown above.
8. This is built for a fixed TV with built-in speakers. Copying it onto a phone with earphones carries far higher risk.

**Warranty.** Provided "AS IS" under MIT, with no warranty of any kind. You are responsible for what you change.

### License

MIT
