# Volume Guard — HarmonyOS NEXT（.hap）

## 殘酷但必要的結論

HarmonyOS NEXT 不是 Android，**APK 一定裝不上**。要支援只有一條路：用 ArkTS 重寫成 `.hap`。

而重寫之後，「鎖住系統音量」這件事仍然做不到，原因是華為把它放在了系統接口：

| 接口 | 是否第三方可用 | 作用 |
|---|---|---|
| `AudioVolumeManager.setVolume(type, v)` | ✗ 系統接口 | 改系統音量（各音頻流） |
| `AudioVolumeManager.getVolume(type)` | ✗ 系統接口 | 讀系統音量 |
| `AudioVolumeManager.setAppVolumePercentage(v)` | ✓ API 19+，支援 TV | 改**本應用**音量（0–100） |
| `AudioVolumeManager.on('appVolumeChange')` | ✓ | 監聽**本應用**音量變化 |
| `AVVolumePanel`（ArkUI 組件） | ✓ | 拉起系統音量面板，由使用者操作 |

要調 `setVolume` 只能拿華為**系統級應用證書**（內部合作 / 系統應用），個人或小團隊無法取得。
所以這一版的功能定位是：**「應用內音量上限」＋ 系統音量面板入口**，而不是 Android 版那種全局守護。

如果你要的是「電視/手機整體不會太大聲」，在 HarmonyOS NEXT 上只能靠系統本身的音量限制，
App 層做不到，這一點我不會寫成「已支援」來誤導。

## 用法（在 DevEco Studio 裡）

1. 新建工程：**Empty Ability**，Compile SDK 選 API 12 或以上，Device Type 勾 `TV`；
2. 把本目錄的 `Index.ets` 內容覆蓋到 `entry/src/main/ets/pages/Index.ets`；
3. 把 `module.json5` 的 `deviceTypes` 改成 `["tv","default","tablet"]`；
4. 簽名：AGC（AppGallery Connect）→ 我的項目 → 申請除錯證書與 Profile →
   DevEco `File → Project Structure → Signing Configs` 勾自動簽名；
5. 部署：
   ```bash
   hdc list targets
   hdc install entry-default-signed.hap
   ```
   電視/裝置需先開啟開發者模式與「USB 除錯 / 無線除錯」。

## 若要真的鎖系統音量（進階，不建議個人嘗試）

1. 向華為申請系統應用資質，取得系統級簽名證書；
2. `module.json5` 申請 `ohos.permission.MANAGE_AUDIO_CONFIG`；
3. 改用 `AudioVolumeGroupManager.setVolume()` / `AudioVolumeManager.setVolume()`；
4. 仍受 HarmonyOS 的後台限制：應用不在前台時無法持續輪詢，除非申請長時任務
   （`ohos.permission.KEEP_BACKGROUND_RUNNING` + `backgroundTaskManager`）。

以上每一步都需要資質審核，不是改 code 就能過。

## 與其他版本對照

| 能力 | Android TV 版 | Tizen 版 | webOS 外部版 | HarmonyOS NEXT 版 |
|---|---|---|---|---|
| 讀系統音量 | ✓ | ✓ | ✓ | ✗ |
| 寫系統音量 | ✓ | ✓ | ✓ | ✗ |
| 開機自動補回 | ✓ | ✗ | 靠主機 | ✗ |
| 現成可安裝包 | ✓ APK | 需自行打包 | Node 腳本 | 需自行打包 |
