# WebOS 外部 SSAP 音量守衛

LG 電視上**唯一**能真正做到「音量超過上限就壓回去」的做法。

| 做法 | 絕對音量讀 | 絕對音量寫 | 需要什麼 |
|---|---|---|---|
| webOS App（`luna://com.webos.audio`） | ✗ | ✗ | 無 |
| **本腳本（SSAP 3000/3001）** | ✓ `ssap://audio/getVolume` | ✓ `ssap://audio/setVolume` | 一台常開機器 + 一次配對 |

## 安裝

```bash
cd platforms/webos-ssap
npm install
```

## 使用

```bash
# 第一次：電視會彈出配對視窗，用遙控器按「是」
node guard.js --host 192.168.1.50 --cap 30

# 只想看電視音量、不寫入
node guard.js --host 192.168.1.50 --cap 30 --dry

# 舊電視 / 只開 3000 埠
node guard.js --host 192.168.1.50 --cap 30 --plain --port 3000
```

成功後會看到：

```
2026-12-24 23:40:01 連線 wss://192.168.1.50:3001
2026-12-24 23:40:03 已註冊，開始訂閱音量
2026-12-24 23:40:03 已保存 client-key
2026-12-24 23:40:04 音量 22 / 上限 30 正常
```

client-key 存在同目錄 `.client-key`（許可權 600），之後重開不用再配對。
**不要**把這個檔案提交到 git。

## 讓它開機就生效

- Windows：`shell:startup` 放一個 `guard.bat`：
  ```bat
  @echo off
  cd /d C:\path\to\webos-ssap
  node guard.js --host 192.168.1.50 --cap 30 >> guard.log 2>&1
  ```
- Linux / 樹莓派：寫一個 `systemd` unit（`Restart=always`）。

## 已知限制

- 電視與控制器必須同網段；跨 VLAN 要放行 3000/3001。
- 電視關機（待機）後連線會斷，腳本內建 8 秒重連；電視喚醒後自動恢復。
- 如果電視重新安裝系統或重置，client-key 失效，要重新配對一次。
- **這是「壓制」而不是「禁止」**：音量鍵按下後會在 1.5 秒內被壓回，會有短暫的超標聲。
