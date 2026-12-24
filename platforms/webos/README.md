# Volume Guard — LG webOS TV 版（App 內）

## 先看清楚限制

LG 官方文件 `luna://com.webos.audio` 對第三方 App 只列三個方法：

| 方法 | 作用 |
|---|---|
| `volumeUp` | 音量 +1 |
| `volumeDown` | 音量 −1 |
| `setMuted` | 靜音 / 取消靜音 |

**沒有** `setVolume`（設絕對值）、**沒有** `getVolume`（讀目前音量）。
所以在 webOS 的 App 沙盒裡，根本讀不到「現在音量是多少」，「超過上限就壓回」這件事無法成立。

這個 App 因此只做能力範圍內的事：

- 音量 ±1 快速步進；
- 靜音切換；
- 一鍵降 15 級 / 25 級（「我覺得太大聲」的急救鍵）。

UI 上有明確標示，不會假裝成功。

## 打包與安裝

```bash
npm i -g @webosose/ares-cli

ares-setup-device          # 新增裝置：選 ssh，host 填電視 IP，port 9922，user prj
ares-setup-device --list

cd platforms/webos
ares-package .             # → com.chank.volumeguard_1.0.0_all.ipk
ares-install --device <裝置名> com.chank.volumeguard_1.0.0_all.ipk
ares-launch  --device <裝置名> com.chank.volumeguard
```

電視端：LG Content Store 安裝「Developer Mode」App → 登入 LG 帳號 → 開啟 Developer Mode 與 Key Server → 重啟。

## 真正要鎖音量 → 用 `platforms/webos-ssap`

SSAP（Second Screen）協定的 `ssap://audio/getVolume` / `ssap://audio/setVolume`
支援絕對音量讀寫，但只能從**外部裝置**（同網段的 PC / 樹莓派 / NAS / Android 盒子）呼叫，
不能在電視上的 App 裡用。詳見 `../webos-ssap/README.md`。

## 為什麼不寫成「App 內偷偷用 SSAP」

`ssap` 走 TV 自己的 3000/3001 埠，但 webOS App 沙盒的 socket 權限與 SSAP 授權流程
（需要在電視上彈出配對視窗並保存 client-key）不是給 App 自己用的；實務上從 App 內部
發起會失敗或每次都要重新配對。所以不在這裡硬做。

## 已知限制

- 拿不到目前音量，所以沒有「守護中」狀態可顯示；
- 第三方 App 不能開機自啟；
- webOS 6.0 以下舊機的 `PalmServiceBridge` 路徑已備援，但仍以實機為準。
