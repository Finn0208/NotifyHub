# 分段開發計畫

每個階段對應一個 GitHub Issue、一個分支與一個 PR。前一階段測試通過並合併後，再開始下一階段。

會員模組原本應該最先做，但影迷地的程式碼尚未取得，所以先用 `CurrentUserProvider` 隔開，業務功能不必等它。額度比發送更早做，因為建立訊息時就要在同一個交易內預扣。

| 階段 | 內容 | 依賴 |
|---|---|---|
| 1 | 專案骨架 | 無 |
| 2 | 模板管理 | 1 |
| 3 | 額度帳戶 | 1 |
| 4 | 單筆發送與 mock 供應商 | 2、3 |
| 5 | 失敗重試與當機復原 | 4 |
| 6 | 批次與預約發送 | 5 |
| 7 | 送達回報 | 5 |
| 8 | 報表 | 6、7 |
| 9 | 會員、權限、JWT | 1，以及影迷地 repo |

## 階段 1：專案骨架

- Spring Boot 專案（Java 25）、Maven Wrapper、`compose.yaml`（SQL Server 2022 Developer，密碼由 `.env` 提供且不提交）
- 建立 `notifyhub` 資料庫並開啟 `READ_COMMITTED_SNAPSHOT`（官方映像檔不會自動建立資料庫）
- Flyway 建立 `organizations`，`dev` profile 載入示範企業
- `CurrentUserProvider` 與僅限 `dev`、`test` 的固定使用者
- 統一錯誤格式、Swagger UI、GitHub Actions 執行測試

**完成條件**：clone 後依 README 可啟動並開啟 Swagger UI；CI 通過；沒有 `dev` 或 `test` profile 時，不會載入假使用者。

## 階段 2：模板管理

- 模板 CRUD、狀態轉換、樂觀鎖
- 變數解析與渲染、編碼與則數計算、預覽

**完成條件**：則數計算測試涵蓋 160/161、70/71、GSM-7 延伸字元與表情符號；無法存取其他企業的模板。

## 階段 3：額度帳戶

- 帳戶、明細、加值、查詢
- 供其他模組使用的 `reserve`、`capture`、`release`

**完成條件**：併發預扣測試證明不會超扣；由明細重算的結果等於帳戶餘額；重送相同加值請求只入帳一次。

## 階段 4：單筆發送與 mock 供應商

- `SmsProvider` 介面與 `MockSmsProvider`
- 單筆發送、冪等、查詢、取消；帶 `scheduledAt` 先回 400，階段 6 才開放
- 訊息詳情回傳 `attemptCount` 與 `lastErrorCode`，在階段 5 之前也看得到失敗原因
- 用新的 migration 為 `quota_transactions.message_id` 加上外鍵（階段 3 時還沒有 `messages` 表）
- 額度測試改為先建立訊息，以符合新的外鍵
- 背景領取與發送；此階段任何錯誤都直接 `FAILED` 並退還額度

`SmsProvider` 有兩個方法：`send` 與 `queryStatus`。mock 依號碼末四碼決定結果，方便展示與測試：

| 末四碼 | 結果 |
|---|---|
| `0001` | `INVALID_NUMBER`，永久失敗 |
| `0002` | 永遠 `TIMEOUT` |
| `0003` | 每輪前兩次 `PROVIDER_UNAVAILABLE`，第三次成功 |
| `0004` | 接受，但回報未送達 |
| 其他 | 接受並送達 |

mock 的 `provider_message_id` 由訊息 ID 與預定結果組成，例如 `mock-D-9001`。同一則重送會得到相同 ID，重啟後也能查詢結果。

**完成條件**：兩個 worker 同時執行，每則只被領取一次；重複請求不重複建立或扣點；取消與領取同時發生時只有一方成功。

## 階段 5：失敗重試與當機復原

- 建立 `message_attempts`，並在訊息詳情加入嘗試紀錄
- 錯誤分類、指數退避與隨機值
- 逾時領取的回收、手動重試

**完成條件**：以可控制的 `Clock` 測試，不用 `sleep`；末四碼 `0003` 最終成功且只扣一次；`0002` 用完次數後退還額度；過期的 worker 回寫時不影響狀態與額度。

## 階段 6：批次與預約發送

- 批次建立、全有或全無驗證、統計、取消
- 單筆與批次的 `scheduledAt`，並將它納入單筆的 `request_hash`
- 用新的 migration 為 `messages.batch_id` 加上外鍵（階段 4 時還沒有 `message_batches` 表），並開放訊息列表的 `batchId` 篩選

**完成條件**：1,000 筆可建立並全部處理完成；有一筆錯誤時不留下任何資料；預約時間未到不會發送。

## 階段 7：送達回報

- 排程呼叫 `queryStatus`，更新為 `DELIVERED` 或 `UNDELIVERED`
- 查詢間隔逐次拉長，24 小時後停止

**完成條件**：末四碼 `0004` 變成 `UNDELIVERED` 且不退點；重複查詢不影響最終狀態。

## 階段 8：報表

- 每日統計、模板統計、CSV 匯出

**完成條件**：測試涵蓋台北時區跨日；分母為 0 時送達率為 `null`；CSV 的文字欄位能防止公式注入。

## 階段 9：會員、權限、JWT

**開始前需要**：影迷地的 repo 存取權，以及隊友同意在公開 repo 使用（或只參考設計後重寫）。

- 閱讀影迷地後，先補上規格、資料表與 API，再實作
- 以真實登入取代固定使用者，並補上 `created_by` 外鍵
- 依 [requirements.md](requirements.md#2-角色與權限) 的權限表，為所有既有端點補上角色檢查，不足時回 403 `FORBIDDEN`：
  - `VIEWER` 只能查詢，不可建立、修改、啟用、封存模板，也不可發送、取消或手動重試
  - 只有 `ADMIN` 可以加值
  - 在此之前的階段只做企業隔離，不檢查角色
- 恢復 README 的 `SPRING_DATASOURCE_*` 說明：沒有 `dev` profile 時，如何以環境變數指定資料庫

**完成條件**：每個端點都有權限測試，涵蓋各角色允許與拒絕的情況；跨企業存取回 404；JWT 金鑰只來自環境變數。
