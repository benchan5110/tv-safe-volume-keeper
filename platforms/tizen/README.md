# Volume Guard — Tizen TV 版

Samsung 智能電視的原生音量上限守衛。功能對應 Android 版的「音量守衛」，但**沒有** Android 的安全音量
設定鍵可用（Tizen 沒有這些 key），所以這裡改用官方 `TVAudioControl` API 直接讀寫絕對音量。

## 功能

- 設定音量上限（0–100），目前音量超過上限自動壓回；
- 「用目前音量做上限」一鍵取樣；
- 上限與開關存 `localStorage`，下次開啟沿用；
- 遙控器：← → 每次 ±1，↑ ↓ 每次 ±5，Enter 套用，Return 離開；
- 1080p 電視一屏顯示，不需要滾動。

## 依賴

`config.xml` 已宣告權限：

```xml
<tizen:privilege name="http://tizen.org/privilege/tv.audio"/>
```

API：`tizen.tvaudiocontrol.getVolume()` / `setVolume(0–100)`（Tizen 2.3+，權限等級 public，
5.0 起標記 deprecated 但仍可用）。

## 打包與安裝

```bash
# 電視端：Apps 面板輸入 12345 → Developer mode 開啟 → 重啟電視
# 取得證書（只需一次）
tizen certificate -a ChankVG -p 1234 -f chankvg.p12
tizen security-profiles add -n chankvg \
  -a ~/tizen-studio-data/keystore/author/chankvg.p12 -p 1234

cd platforms/tizen
tizen package -t wgt -s chankvg

sdb connect <電視IP>:26101
sdb devices
tizen install -n VolumeGuard.wgt -t <device-name>
```

安裝後在 Apps 列表找「Volume Guard」。

## 限制（平台本身，不是 bug）

1. **不能開機自啟**。Tizen 只有 Samsung 合作夥伴（partner）證書的 App 能設定
   `http://tizen.org/privilege/tv.appcontrol` 級別的自啟；個人證書做不到。
   所以只有你開著這個 App 的時候音量才會被守護。
2. **沒有音量變化事件**。第三方拿不到全局音量鍵，所以用 1.5 秒輪詢；App 退到背景就停。
3. **部分機型沒有 TVAudioControl**（TV model group 沒開放時）。App 會顯示
   「此機型無 TVAudioControl」而不是假裝成功。
