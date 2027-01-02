<p align="center"><img src="logo.svg" width="120" alt="sepay logo"></p>

<h1 align="center">sepay</h1>

<p align="center">NFC 拍卡餘額系統 · NTAG213 · 商戶扣款充值，用戶拍卡睇餘額</p>

---

<p align="center"><a href="https://deploy.workers.cloudflare.com/?url=https://github.com/lcyeric123/sepay"><img src="https://deploy.workers.cloudflare.com/button" alt="Deploy to Cloudflare"></a></p>


## ✨ 功能

- 🛒 **商戶版**：拍卡扣款、充值、發卡；強制扣款／充值要管理員密碼
- 👤 **用戶版**：拍卡大字顯示餘額同讀取記錄，唔會改卡
- 🔐 **密鑰簽名**：卡上面嘅簽名用商家密鑰計算，用戶自己改餘額過唔到驗證
- 🧮 **密鑰計算器**：入帳號、餘額、序號、密鑰，計出簽名寫入卡
- 💾 **儲存自己揀**：Cloudflare KV、D1，或者本地儲存
- 🏷️ **名稱自己改**：標題填自己個名，sepay、乜乜 pay 都得

## 🚀 第一次使用

1. 將 `worker.js` 部署到 Cloudflare Workers。
2. 綁定儲存：KV 變數名 `LEDGER`，或 D1 變數名 `DB`（用本地儲存就唔使綁）。
3. 新增以下變數（唔改都得，有預設值）：

| 變數 | 說明 | 範例 |
|---|---|---|
| `USER` | 用戶名單 | `["user1","user2"]` |
| `USERPASS` | 用戶密碼 | `{"user1":"123456","user2":"123456"}` |
| `TITLE` | 標題 | `sepay` |
| `SECRET` | 商戶密鑰，計卡簽名同保護賬本 | 自己生成一串隨機字 |
| `ADMINPASSWORD` | 管理員密碼，登入同強制扣款要用 | `123456` |
| `STORAGE` | 儲存方式（填 kv 存 KV、填 d1 存 D1、填 ls 存本地，填乜存邊）：`kv` / `d1` / `ls`（本地） | `kv` |

4. 開網址使用：商戶版根目錄、用戶版 `/user`、密鑇計算器 `/calc`。

## 🃏 卡片格式

NTAG213 用戶可用 144 bytes，卡入面存 JSON：

```json
{"v":1,"a":"A001","b":100,"n":1,"k":"簽名頭16位"}
```

帳號唔喺商家數據庫入面就唔可以正常扣款，必須用強制扣款，防止用戶自己整卡呃充值。

## 📜 協議

本項目採用自訂協議，唔係開源協議：只允許用戶自己使用，不允許商用；商用必須聯繫我們並得到授權；不準克隆子項目，需要克隆子項目請聯繫我們。詳情見 LICENSE。
