# API 清單

- 前綴為 `/api/v1`，格式為 JSON。實作後以 Swagger UI 為準，這裡是設計基準。
- 除了註冊與登入，都需要 `Authorization: Bearer <token>`；權限見 [requirements.md](requirements.md#2-角色與權限)。
- 企業 ID 一律取自目前使用者，**不接受由請求傳入**。
- 列表使用 `page`（從 0 開始）與 `size`（預設 20、上限 100；`page` 上限 1,000,000），回傳 `items`、`page`、`size`、`totalItems`。
- 標示 🔑 的端點必須帶 `Idempotency-Key` header。

## 端點

### 會員

| 方法 | 路徑 | 說明 |
|---|---|---|
| POST | `/auth/register` | 建立企業與第一位 `ADMIN`，不需登入 |
| POST | `/auth/login` | 以 email 與密碼取得 token，不需登入 |
| GET | `/me` | 自己的資料與企業名稱 |
| PUT | `/me/password` | 修改自己的密碼 |
| GET | `/members` | 會員列表，可用 `status` 篩選，新的在前（ADMIN） |
| POST | `/members` | 建立會員（ADMIN） |
| GET | `/members/{id}` | 會員詳情（ADMIN） |
| PUT | `/members/{id}` | 修改姓名與角色（ADMIN） |
| POST | `/members/{id}/disable` | 停用（ADMIN） |
| POST | `/members/{id}/enable` | 重新啟用（ADMIN） |
| PUT | `/members/{id}/password` | 重設其他會員的密碼（ADMIN） |

- 註冊帶 `organizationName`、`email`、`name`、`password`；建立會員帶 `email`、`name`、`role`、`password`。成功都回 201 與會員資料，不含 token。
- 企業名稱與姓名必填、最多 100 字；email 最多 254 字。格式或密碼長度不符回 `VALIDATION_FAILED`，email 已被使用回 `DUPLICATE_EMAIL`。
- 會員資料含 `id`、`email`、`name`、`role`、`status`、`createdAt`；`/me` 另含 `organizationName`。
- 登入失敗一律回 `INVALID_CREDENTIALS`，不區分原因，包括連續 5 次密碼錯誤而鎖定 15 分鐘的期間。email 格式不符、密碼超過 72 bytes 也視為登入失敗；只有未填寫 email 或密碼時回 `VALIDATION_FAILED`。
- `PUT /me/password` 帶 `currentPassword` 與 `newPassword`，目前密碼錯誤回 `VALIDATION_FAILED`，`field` 為 `currentPassword`。`PUT /members/{id}/password` 帶 `newPassword`。兩者成功都回 204，該會員先前的 token 全部失效。修改自己的密碼時，若密碼同時被 `ADMIN` 重設或會員被停用，回 `UNAUTHENTICATED`，不會覆蓋。
- 停用自己、修改自己的角色，或以 `/members/{id}/password` 重設自己的密碼，回 `INVALID_STATE`。停用已停用、或啟用已啟用的會員也回 `INVALID_STATE`。
- 其他企業的會員回 `NOT_FOUND`。

### 模板

| 方法 | 路徑 | 說明 |
|---|---|---|
| GET | `/templates` | 列表，可用 `status`、`keyword`（比對名稱）篩選，新的在前 |
| POST | `/templates` | 建立草稿 |
| GET | `/templates/{id}` | 詳情，含內容中的變數名稱 |
| PUT | `/templates/{id}` | 修改 `DRAFT` 或 `ACTIVE`，需帶 `version` |
| POST | `/templates/{id}/activate` | 啟用 `DRAFT` |
| POST | `/templates/{id}/archive` | 封存 `DRAFT` 或 `ACTIVE` |
| POST | `/templates/{id}/preview` | 以 `variables` 預覽內容、編碼、字數（`length`）與則數，任何狀態皆可 |

- 狀態不符回 `INVALID_STATE`。修改、啟用或封存時若同時被他人修改，回 `VERSION_CONFLICT`。
- 預覽時缺少變數或值為空白回 `VALIDATION_FAILED`，`errors` 的 `field` 為 `variables.<名稱>`；超過 5 段回 `MESSAGE_TOO_LONG`。

### 發送

| 方法 | 路徑 | 說明 |
|---|---|---|
| POST | `/messages` 🔑 | 單筆發送 |
| GET | `/messages` | 列表，可用 `status`、`phone`、`batchId`、`from`、`to` 篩選，新的在前 |
| GET | `/messages/{id}` | 詳情，含內容、`attemptCount`、`lastErrorCode` 與每次嘗試紀錄 `attempts` |
| POST | `/messages/{id}/cancel` | 取消未送出的訊息 |
| POST | `/messages/{id}/retry` | 手動重試 `FAILED` 訊息 |
| POST | `/batches` 🔑 | 批次發送 |
| GET | `/batches` | 批次列表，新的在前，不含各狀態數量 |
| GET | `/batches/{id}` | 詳情與各狀態數量 |
| POST | `/batches/{id}/cancel` | 取消批次中未送出的訊息 |

- 單筆發送的 `Idempotency-Key` 最多 100 字。重送相同內容回原訊息（同樣是 202，`status` 為目前狀態），內容不同回 `IDEMPOTENCY_CONFLICT`；同一號碼的兩種寫法視為相同內容。
- 模板不是 `ACTIVE` 回 `INVALID_STATE`。沒填 `templateId` 或 `phone` 回 `VALIDATION_FAILED`；號碼格式錯誤或缺少變數回 `INVALID_RECIPIENTS`，`field` 為 `phone` 或 `variables.<名稱>`。
- 單筆與批次的 `scheduledAt` 選填，須在未來且不超過 90 天，否則回 `VALIDATION_FAILED`。重送時不再檢查，預約時間過後仍能取得原結果。
- 批次的 `Idempotency-Key` 規則與單筆相同，內容包含名稱與收件人順序。重送回原批次的 `id`、`totalCount` 與 `reservedPoints`。
- 批次的 `name` 必填、最多 100 字；`recipients` 為 1 至 1,000 筆，不符回 `VALIDATION_FAILED`。
- 批次會檢查所有收件人後一次回傳錯誤，`field` 為 `recipients[3].phone`、`recipients[3].variables.<名稱>`，內容過長則為 `recipients[3]`。只有內容過長時回 `MESSAGE_TOO_LONG`，其他情況回 `INVALID_RECIPIENTS`。號碼正規化後才檢查重複，錯誤標示在後出現的那一筆。
- 批次詳情的 `statusCounts` 列出所有狀態的數量，沒有訊息的狀態為 0。
- 取消批次成功回批次詳情；沒有可取消的訊息回 `INVALID_STATE`。取消當下為 `PROCESSING` 的訊息不受影響，之後若變成 `RETRY_WAIT` 可再次取消。`cancelledAt` 保留第一次取消的時間。
- 只有 `PENDING` 與 `RETRY_WAIT` 可以取消，其他狀態回 `INVALID_STATE`。成功回訊息詳情。
- 只有 `FAILED` 可以手動重試，其他狀態（包括同時重試時後到的請求）回 `INVALID_STATE`。重試會重新預扣額度，不足時回 `INSUFFICIENT_QUOTA`，訊息維持 `FAILED`。成功回訊息詳情，`status` 為 `PENDING`，並清除上一輪的 `lastErrorCode` 與 `completedAt`。
- `lastErrorCode` 是最近一次失敗的原因，沒有失敗過、已送出或手動重試後為 `null`。背景程序逾時未回寫而被回收時為 `ABANDONED`。
- `completedAt` 是送達、未送達、失敗或取消的時間；`SENT` 時為 `null`，包含超過 24 小時仍無送達結果而停止查詢的訊息。
- `attempts` 依編號排序，每筆含 `attemptNo`、`result`、`errorCode`、`startedAt`、`finishedAt`；`result` 為 `STARTED`、`ACCEPTED`、`RETRYABLE_ERROR`、`PERMANENT_ERROR` 或 `ABANDONED`。階段 5 之前的嘗試沒有紀錄。
- 篩選的 `phone` 接受兩種寫法，須為完整號碼；使用 `+` 時要編碼成 `%2B`。

### 額度

| 方法 | 路徑 | 說明 |
|---|---|---|
| GET | `/quota` | 可用與預扣點數 |
| POST | `/quota/top-ups` 🔑 | 加值（ADMIN） |
| GET | `/quota/transactions` | 異動明細，可用 `type`、`from`、`to` 篩選 |

- 尚未加值過的企業，`available` 與 `reserved` 都是 0。
- 加值的 `points` 為 1 至 1,000,000，`note` 選填、最多 200 字；`Idempotency-Key` 最多 100 字。成功回 201 與該筆明細。
- 重送相同 key 時，`points` 與 `note` 都相同就回原明細（同樣是 201），不同則回 `IDEMPOTENCY_CONFLICT`。
- 明細新的在前；`from` 晚於 `to` 時回 `VALIDATION_FAILED`。

### 報表

| 方法 | 路徑 | 說明 |
|---|---|---|
| GET | `/reports/daily?from=&to=` | 每日統計 |
| GET | `/reports/daily.csv?from=&to=` | 每日統計 CSV |
| GET | `/reports/templates?from=&to=` | 各模板統計 |

- `from`、`to` 必填，含兩端最多 92 天，年份為 1970 至 9998。缺少、格式錯誤、`from` 晚於 `to` 或超過 92 天都回 `VALIDATION_FAILED`。
- JSON 回傳 `from`、`to` 與 `items`。每筆都有 `created`、`accepted`、`delivered`、`undelivered`、`failed`、`cancelled`、`deliveryRate`、`points`，定義見 [requirements.md](requirements.md#35-報表)。
- `deliveryRate` 為 0 至 1 的小數，例如 `0.9524`；沒有已接受的訊息時為 `null`。
- 每日統計另有 `date`，由舊到新，沒有訊息的日期補 0。
- 模板統計另有 `templateId` 與 `templateName`（目前的名稱），只列出區間內有訊息的模板，包含已封存的；`created` 多的在前，相同時依 `templateId`。
- CSV 的日期與數值和每日統計相同，以附件下載，`deliveryRate` 為 `null` 時留空。錯誤仍回 Problem Details。

報表的 `from`、`to` 是台北時區的日期（`2026-12-01`），兩端都包含。其他列表的 `from`、`to` 是含時區的時間，包含 `from`、不包含 `to`。

## 範例

### 登入

`POST /api/v1/auth/login`

```json
{ "email": "admin@example.com", "password": "correct horse battery" }
```

`200 OK`

```json
{ "accessToken": "eyJ...", "tokenType": "Bearer", "expiresIn": 7200 }
```

### 單筆發送

`POST /api/v1/messages`

```json
{
  "templateId": 12,
  "phone": "0912345678",
  "variables": { "name": "小明", "code": "482913" },
  "scheduledAt": "2027-01-05T10:00:00+08:00"
}
```

`202 Accepted`

```json
{
  "id": 9001,
  "status": "PENDING",
  "phone": "+886912345678",
  "encoding": "UCS2",
  "segments": 1,
  "scheduledAt": "2027-01-05T02:00:00Z",
  "createdAt": "2026-12-29T08:30:00Z"
}
```

### 批次發送

`POST /api/v1/batches`

```json
{
  "name": "一月會員通知",
  "templateId": 12,
  "recipients": [
    { "phone": "0912345678", "variables": { "name": "小明", "code": "A1" } },
    { "phone": "0987654321", "variables": { "name": "小華", "code": "B2" } }
  ]
}
```

`202 Accepted`

```json
{ "id": 301, "totalCount": 2, "reservedPoints": 2 }
```

## 錯誤格式

使用 RFC 9457 Problem Details（Spring 的 `ProblemDetail`），並加上 `code`；驗證錯誤再加上 `errors`。

```json
{
  "status": 422,
  "title": "收件人資料有誤",
  "code": "INVALID_RECIPIENTS",
  "errors": [{ "field": "recipients[3].phone", "message": "號碼格式錯誤" }]
}
```

| HTTP | code | 情況 |
|---|---|---|
| 400 | `VALIDATION_FAILED` | 欄位格式錯誤、缺少 `Idempotency-Key` |
| 401 | `UNAUTHENTICATED` | 未登入，或 token 無效、過期、已失效 |
| 401 | `INVALID_CREDENTIALS` | 登入的 email 或密碼錯誤、鎖定中，或會員已停用 |
| 403 | `FORBIDDEN` | 角色權限不足 |
| 404 | `NOT_FOUND` | 不存在，或屬於其他企業 |
| 409 | `INVALID_STATE` | 目前狀態不允許此操作 |
| 409 | `VERSION_CONFLICT` | 模板已被他人修改 |
| 409 | `DUPLICATE_NAME` | 模板名稱重複 |
| 409 | `DUPLICATE_EMAIL` | email 已被使用 |
| 409 | `IDEMPOTENCY_CONFLICT` | 相同 key 但內容不同 |
| 422 | `INSUFFICIENT_QUOTA` | 額度不足 |
| 422 | `INVALID_RECIPIENTS` | 號碼錯誤、重複或缺少變數 |
| 422 | `MESSAGE_TOO_LONG` | 超過 5 段 |
| 500 | `INTERNAL_ERROR` | 未預期的錯誤，不回傳內部細節 |

其他由框架產生的錯誤，`code` 直接使用 HTTP 狀態名稱，例如 405 為 `METHOD_NOT_ALLOWED`。
