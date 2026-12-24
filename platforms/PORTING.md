# 其他平台移植說明（Tizen / HarmonyOS NEXT）

先講結論：**APK 不可能裝到這兩個平台**，而且兩者能力差很遠。同一個「守護音量」功能，
在各平台上的可行性完全不同 —— 下面的表是查證過官方 API 之後的結果，不是猜的。

## 能力對照

| 平台 | 打包格式 | 能否鎖住系統音量 | 關鍵 API | 開機自啟 | 簽名 / 安裝 |
|---|---|---|---|---|---|
| Android TV / Google TV | `.apk` | 可以（`Settings.Global` 三鍵） | `WRITE_SECURE_SETTINGS` | 可以（`BOOT_COMPLETED`） | 普通 APK，adb 授權 |
| Samsung Tizen TV | `.wgt` | **可以**（絕對音量 0–100） | `tizen.tvaudiocontrol.setVolume()` | 不可以（需 partner 權限） | Tizen Studio 三星證書 + sdb |
| HarmonyOS NEXT | `.hap` | **不可以**（`setVolume` 是系統接口） | `setAppVolumePercentage()`、`AVVolumePanel` | 受限 | DevEco + AGC 簽名 + hdc |

一句話版本：

- **Tizen**：真正可移植，功能最接近 Android 版。
- **HarmonyOS NEXT**：第三方簽名做不到鎖系統音量，只能控制自己 App 的音量 / 拉起系統音量面板；
  要真鎖音量只能系統級簽名（個人開發者拿不到）。硬要上架，就只能當成「音量快捷入口」。

## 目錄

```
platforms/
  tizen/        完整可打包的 Tizen TV Web App（音量上限守衛）
  harmony/      HarmonyOS NEXT 的 ArkTS 參考實作（應用內音量 + 限制說明）
  PORTING.md    本文件
```

## 為什麼不直接把 Android 的「三鍵」搬過去

`safe_media_volume_enabled` / `audio_safe_volume_state` / `audio_safe_csd_next_warning`
是 **AOSP AudioService 專用**的 global 設定。Tizen（Linux + EFL）、
HarmonyOS（自研微內核）根本沒有這些 key，也沒有等價概念。

所以移植的正確目標是「**音量上限守衛**」：

- 記住一個上限值（例如 30）；
- 偵測目前音量超過上限就壓回去；
- 重開 App / 重開機後自動補回。

這在 Tizen 一定做得到（有絕對音量讀寫），在 HarmonyOS NEXT 做不到（見上表）。

## 各平台打包速查

### Tizen（Samsung）

```bash
# 1. 電視開啟開發者模式：Apps → 輸入 12345 → Developer mode ON → 重開電視
# 2. 電腦安裝 Tizen Studio（含 TV Extension），取得三星證書
tizen certificate -a ChankVG -p 1234 -f chankvg.p12
tizen security-profiles add -n chankvg -a ~/tizen-studio-data/keystore/author/chankvg.p12 -p 1234
# 3. 打包與安裝
cd platforms/tizen
tizen package -t wgt -s chankvg            # 產出 VolumeGuard.wgt
sdb connect <電視IP>:26101
tizen install -n VolumeGuard.wgt -t <device-name>
```

### HarmonyOS NEXT

1. DevEco Studio 新建 Empty Ability（API 12+，TV 裝置類型）；
2. 把 `platforms/harmony/Index.ets` 的內容貼進 `entry/src/main/ets/pages/Index.ets`；
3. `module.json5` 加上 `deviceTypes: ["tv"]`；
4. 簽名：AGC 建立應用 → 申請除錯/發布證書與 Profile → DevEco 自動簽名；
5. `hdc install entry-default-signed.hap`（電視需開啟開發者模式 + USB/網絡除錯）。

## 已知限制（不要當成 bug）

- Tizen 第三方 App **不能開機自啟**；只有 Samsung 合作夥伴（partner）簽名的 App 可以。
  所以 App 只在你開啟它、或它在前台時守護。
- Tizen 沒有「音量變化」的全局監聽（App 不在前台收不到遙控器音量鍵），
  所以只能在前台用 1.5 秒輪詢。
- HarmonyOS NEXT 的 `AudioVolumeManager.setVolume()` 標註為「系統接口」，
  第三方簽名調用會失敗；`setAppVolumePercentage()` 只改本 App 的音量。
