# 前端規格

面試展示用的管理後台，讓人不必透過 Swagger UI 就能看到發送、重試、計費與報表。程式放在同一個 repo 的 `frontend/`，分階段實作，見 [plan.md](plan.md#階段-10前端骨架與登入)。

第一版只在本機執行，**不修改後端**。不做手機版專用畫面、深色模式、多國語言、收件人檔案上傳與瀏覽器自動化測試，也不部署。

## 技術

| 用途 | 選擇 |
|---|---|
| 執行環境 | Node.js 24 LTS |
| 框架 | Vue 3.5（`<script setup>`）、Vite 8、JavaScript，以 `create-vue` 建立 |
| 換頁與登入狀態 | Vue Router 5、Pinia 4 |
| 畫面元件 | PrimeVue 4、`@primeuix/themes` 2（Aura）、`primeicons` 7、`primelocale`（`zh_TW`） |
| 圖表 | Chart.js 4，透過 PrimeVue 的 `Chart` 使用 |
| 解析貼上的收件人 | Papa Parse 5 |
| 測試 | Vitest、Vue Test Utils |

**PrimeVue 固定使用第 4 版。** 第 5 版起改為[商業與社群雙授權](https://primeui.dev/nextchapter)，需要授權金鑰，社群授權每年要更新；這個 repo 是公開的，不能提交金鑰。第 4 版是 MIT 授權，已發布的版本不受影響。`@primeuix/themes` 3 與 `primeicons` 8 也改了授權，因此安裝時一定要寫主版本：

```powershell
npm.cmd install primevue@4 "@primeuix/themes@2" primeicons@7 primelocale@2 chart.js@4 papaparse@5
```

PowerShell 預設可能禁止執行 `npm.ps1`，因此文件中的指令一律寫成 `npm.cmd`。

## 結構

```
frontend/src/
  api/          client.js 與各功能的 API 函式
  stores/       登入狀態
  router/       路由與權限檢查
  layouts/      選單與頁首
  views/        每個畫面一個檔案
  components/   兩個以上畫面共用的元件
  utils/        時間、狀態名稱、收件人解析
```

## 畫面與角色

| 路徑 | 畫面 | ADMIN | OPERATOR | VIEWER |
|---|---|:-:|:-:|:-:|
| `/login`、`/register` | 登入、註冊企業 | 不需登入 | 不需登入 | 不需登入 |
| `/` | 總覽：點數、今日數量、最近 7 天、最近的訊息 | ✓ | ✓ | ✓ |
| `/send` | 單筆發送：變數、預覽、預約 | ✓ | ✓ | |
| `/batches` | 批次紀錄 | ✓ | ✓ | ✓ |
| `/batches/new` | 批次發送：貼上收件人、標示錯誤 | ✓ | ✓ | |
| `/batches/:id` | 批次詳情與各狀態數量 | ✓ | ✓ | 不能取消 |
| `/messages` | 訊息紀錄與篩選 | ✓ | ✓ | ✓ |
| `/messages/:id` | 訊息詳情與嘗試紀錄的時間軸 | ✓ | ✓ | 不能取消、重試 |
| `/templates` | 模板管理與預覽 | ✓ | ✓ | 只能查看與預覽 |
| `/quota` | 餘額、異動明細、加值 | ✓ | 不能加值 | 不能加值 |
| `/reports` | 每日圖表、模板統計、下載 CSV | ✓ | ✓ | ✓ |
| `/members` | 會員管理 | ✓ | | |

- 修改自己的密碼放在右上角的使用者選單，三種角色都可使用。
- 沒有權限的畫面不出現在選單；直接輸入網址時回到總覽。沒有權限的按鈕不顯示。這只是方便使用，真正的權限檢查在後端。

## 呼叫 API

所有請求都經過 `api/client.js`，畫面不直接使用 `fetch`。

- **開發代理**：Vite 把 `/api` 轉送到 `http://localhost:8080`，瀏覽器視為同一來源，後端不需要設定 CORS。
- **token**：放在 `sessionStorage`，重新整理仍保持登入，關閉分頁就清除。惡意程式碼若能在頁面執行就能讀到 token，因此不使用 `v-html`。
- **啟動時**：有 token 就先讀取 `/me`，取得姓名、角色與企業名稱，完成後才顯示畫面。角色不從 token 解析。
- **`UNAUTHENTICATED`**：清除 token 並回登入頁，登入後回到原本的畫面；只接受站內路徑。`INVALID_CREDENTIALS` 同樣是 401，但只在登入頁顯示錯誤。
- **`FORBIDDEN`**：重新讀取 `/me` 並更新選單，因為角色可能剛被修改。
- **其他錯誤**：依 `code` 顯示中文訊息；`VALIDATION_FAILED` 等帶有 `errors` 的回應，標示在對應欄位。
- **註冊**：回應不含 token，成功後以剛輸入的帳號密碼呼叫登入。
- **修改自己的密碼**：成功後先前的 token 全部失效，因此以新密碼重新登入。
- **`Idempotency-Key`**：單筆、批次與加值都以 `crypto.randomUUID()` 產生。送出後沒有收到回應時，以相同內容重試要沿用同一個 key；內容改變或已成功才換新的。送出期間停用按鈕。
- **CSV**：下載需要 `Authorization` header，不能用一般連結。以 `fetch` 取得檔案後，再用暫時的網址觸發下載。
- **自動更新**：訊息詳情與批次詳情每 5 秒重新讀取，分頁在背景時暫停，離開畫面或所有訊息都已是最終狀態就停止。`SENT` 還會等送達結果，因此不算最終狀態，但送出超過 10 分鐘後停止自動更新，改由使用者重新整理。

## 顯示規則

- 時間一律顯示台北時間，不使用電腦的時區。
- 訊息與額度明細的 `to` 不包含該時間點，因此使用者選的結束日期要換成隔天台北時間 0 點。報表的 `from`、`to` 直接使用日期，兩端都包含。
- 送達率為 `null` 時顯示「—」，不顯示 0%。
- 額度明細的 `points` 都是正數，以類型區分：加值、預扣、扣款、退還。
- 預約時間以台北時間輸入，送出時換成含時區的 ISO 8601。PrimeVue 的日期元件使用電腦的時區，換算集中在 `utils/`。
- 批次只回傳 `templateId`，詳情頁另外讀取模板名稱，列表不顯示。
- 預覽的內容、字數與則數以後端為準，前端不自行計算。
- 發送畫面標示 mock 供應商的[末四碼規則](plan.md#階段-4單筆發送與-mock-供應商)，方便展示。

| 狀態 | 顯示 | | 狀態 | 顯示 |
|---|---|---|---|---|
| `PENDING` | 待發送 | | `DELIVERED` | 已送達 |
| `PROCESSING` | 處理中 | | `UNDELIVERED` | 未送達 |
| `RETRY_WAIT` | 等待重試 | | `FAILED` | 失敗 |
| `SENT` | 已送出 | | `CANCELLED` | 已取消 |

## 批次收件人

使用者從 Excel 複製後貼上，因此以 Tab 分隔，也接受逗號。

- 第一列是欄位名稱，`phone` 為號碼，其餘欄位對應模板變數。欄位順序不拘，多餘的欄位忽略，缺少欄位時不能送出。
- 所有值都視為文字。Excel 會去掉號碼開頭的 0，遇到 9 碼且以 9 開頭的號碼時自動補上，並顯示補了幾筆。
- 前端只檢查欄位、筆數與空白；號碼格式、重複與內容長度由後端檢查。
- 後端錯誤的 `recipients[3].phone` 從 0 起算，畫面顯示為第 4 位並標示該筆。任何一筆有錯時整批都不會建立，也不扣點。

## 之後可以加強

- 訊息詳情回傳 `nextAttemptAt`，畫面才能倒數下次重試的時間。
- 對外開放前，先補上[登入保護](requirements.md#36-會員與登入)，再規劃部署。
