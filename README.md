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

關掉的是系統的**聽力保護**機制。長時間大音量收聽（尤其耳機、藍牙）的損害由使用者自負。除此之外不會改動系統分區、不影響畫質、解碼、OTA 更新。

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

### Warning

This disables the system's hearing-protection behaviour. Prolonged loud listening — especially on headphones or Bluetooth — is at your own risk. Nothing else is touched: no system partitions, no effect on video, decoding or OTA updates.

### License

MIT
