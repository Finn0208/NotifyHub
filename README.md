# NotifyHub

[![CI](https://github.com/Finn0208/NotifyHub/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/Finn0208/NotifyHub/actions/workflows/ci.yml)

企業簡訊/通知發送平台。企業以模板發送單筆或批次簡訊，系統在背景發送、失敗時自動重試，並追蹤每一則的狀態與花費。

這個專案的重點是**可靠的背景發送**（併發領取、重試、當機復原）與**正確的額度計算**（不超扣、不漏退）。

> 簡訊供應商是 mock 實作，**不會發送真實簡訊**。所有功能都可以在管理後台操作，也可以透過 Swagger UI 呼叫 API。

![管理後台的總覽：點數、今日數量、最近 7 天與最近的訊息](docs/images/overview.png)

**技術**：Java 25、Spring Boot 4.2、Spring Security（JWT）、Spring Data JPA、SQL Server 2022、Flyway、Testcontainers、GitHub Actions；前端為 Vue 3、PrimeVue、Vite、Vitest

**開發方式**：開發時使用 Claude Code 協助撰寫程式、測試與文件。

**目錄**：[功能](#功能) · [架構](#架構) · [技術重點](#技術重點) · [操作示範](#操作示範) · [本機啟動](#本機啟動) · [測試](#測試) · [範圍與限制](#範圍與限制) · [文件](#文件)

## 功能

- **模板**：以 `{{name}}` 帶入變數，預覽內容、編碼與計費則數
- **發送**：單筆或一批最多 1,000 位收件人，可預約、取消
- **重試**：暫時性錯誤自動重試，失敗後可手動重試，並保留每次嘗試的紀錄
- **送達回報**：定期向供應商查詢送達結果
- **額度**：建立時預扣、接受時扣款、失敗或取消時退還，每次異動都有明細
- **報表**：每日與模板統計，可匯出 CSV
- **管理後台**：以上功能都有對應的畫面，另有總覽、狀態自動更新，以及每次嘗試的時間軸
- **會員**：註冊、登入、會員管理，以及 `ADMIN`、`OPERATOR`、`VIEWER` 三種角色；各企業的資料互相隔離。`VIEWER` 只能查看，`OPERATOR` 可以發送與管理模板，只有 `ADMIN` 可以加值與管理會員

## 架構

```mermaid
flowchart LR
    web["管理後台（Vue 3）<br/>瀏覽器"]
    vite["Vite 開發伺服器<br/>轉送 /api"]
    client["API 使用者<br/>Swagger UI"]

    subgraph app["NotifyHub（Spring Boot）"]
        security["JWT 驗證與角色檢查"]
        api["業務功能<br/>模板、發送、額度、報表、會員"]
        subgraph jobs["背景排程"]
            dispatcher["發送<br/>每 1 秒"]
            recovery["回收逾時的領取<br/>每 30 秒"]
            receipt["查詢送達結果<br/>每 1 秒"]
        end
        provider["SmsProvider 介面<br/>目前為 mock"]
    end

    db[("SQL Server<br/>資料與發送佇列")]

    web --> vite --> security
    client --> security --> api
    api -->|"同一交易：建立訊息並預扣額度"| db
    dispatcher <-->|"領取、回寫"| db
    recovery <--> db
    receipt <-->|"領取、回寫"| db
    dispatcher -->|"交易外呼叫"| provider
    receipt -->|"交易外呼叫"| provider
```

發送 API 只負責建立訊息並立即回 `202`，實際發送由背景排程完成。`messages` 資料表本身就是佇列，因此「建立訊息」與「預扣額度」能在同一個交易內完成，不會扣了額度卻沒有排入發送。代價是吞吐量受限於資料庫。

一則訊息的狀態變化：

```mermaid
stateDiagram-v2
    [*] --> PENDING: 建立並預扣額度
    PENDING --> PROCESSING: 背景程序領取
    RETRY_WAIT --> PROCESSING: 到達重試時間
    PROCESSING --> SENT: 供應商接受，正式扣款
    PROCESSING --> RETRY_WAIT: 暫時性錯誤或逾時未完成
    PROCESSING --> FAILED: 永久性錯誤或次數用完，退還額度
    PENDING --> CANCELLED: 取消，退還額度
    RETRY_WAIT --> CANCELLED: 取消，退還額度
    SENT --> DELIVERED: 回報已送達
    SENT --> UNDELIVERED: 回報未送達
    FAILED --> PENDING: 手動重試，重新預扣
```

## 技術重點

### 1. 多個 worker 同時領取，不重複也不互等

以 `UPDLOCK, READPAST` 選出到期的訊息：已被其他 worker 鎖定的資料列直接跳過，不必等待。每次領取都產生新的 `claim_token`，回寫結果時必須比對它，過期的 worker 因此無法覆蓋新的結果。

呼叫供應商時不持有資料庫交易。流程分成「短交易領取 → 交易外呼叫 → 短交易回寫」，供應商變慢時不會占住資料庫的鎖。

程式：[`MessageClaimService`](src/main/java/com/notifyhub/message/MessageClaimService.java)、[`MessageRepository`](src/main/java/com/notifyhub/message/MessageRepository.java)　測試：[`MessageDispatcherTests`](src/test/java/com/notifyhub/dispatch/MessageDispatcherTests.java)

### 2. 找出並修正 SQL Server 的鎖定問題

這些問題的 SQL 邏輯都正確，原因在於 SQL Server 選擇的執行計畫：

| 現象 | 原因 | 修正 |
|---|---|---|
| CI 偶爾失敗：第二個 worker 應領到 10 則，實際為 0 則 | 單一 `UPDATE` 搭配 `TOP` 時，有時會在 `TOP` 之前排序或暫存，把所有到期的訊息都鎖住 | 在同一個交易內分成兩句：先選出並鎖定，再依主鍵更新 |
| 兩個程序同時領取送達查詢時死結 | 資料表小時，依主鍵更新可能改為掃描整張表，去等待對方鎖住的資料列 | 在 CTE 內加上 `FORCESEEK`，只讀取要更新的資料列 |
| 建立批次與背景回寫互等而死結 | 多列 `INSERT` 額度明細時，外鍵檢查可能掃描整張 `messages` | 改以 JDBC batch 送出單列 `INSERT` |

所有流程也都依「訊息 → 嘗試紀錄 → 額度帳戶」的相同順序更新，以相同順序取得鎖。完整說明見[發送佇列的設計](docs/database.md#發送佇列)。

### 3. 重試、退避與當機復原

- 只有暫時性錯誤（逾時、限流、服務中斷）會重試，號碼錯誤等永久性錯誤直接失敗。
- 每輪最多嘗試 4 次，間隔為 30 秒、2 分鐘、10 分鐘，各加減 20% 隨機值，避免大量訊息同時重試。
- 領取時設定 2 分鐘期限。程式在發送途中當機時，逾期的訊息會由回收排程重新處理。
- 保證「至少一次」發送。每次呼叫供應商都帶相同的訊息 ID，供支援去重的供應商辨識重送。

程式：[`RetryPolicy`](src/main/java/com/notifyhub/dispatch/RetryPolicy.java)、[`MessageRecovery`](src/main/java/com/notifyhub/dispatch/MessageRecovery.java)　測試：[`MessageRecoveryTests`](src/test/java/com/notifyhub/dispatch/MessageRecoveryTests.java)

### 4. 額度不超扣，每一點都查得到

預扣以單一條件式更新完成，不先查再扣：

```sql
UPDATE quota_accounts
SET available = available - :n, reserved = reserved + :n
WHERE organization_id = :orgId AND available >= :n;
```

更新 0 筆就代表額度不足。訊息狀態與額度在同一個交易內更新；狀態更新 0 筆代表已被其他程序處理，就不再動額度，因此同一則不會重複扣款或退款。

明細只新增、不修改，並以測試確認由明細重算的餘額等於帳戶餘額。發送與加值都要求 `Idempotency-Key`，網路逾時後重送也不會重複扣點或入帳。

程式：[`QuotaAccountRepository`](src/main/java/com/notifyhub/quota/QuotaAccountRepository.java)　測試：[`QuotaTests`](src/test/java/com/notifyhub/quota/QuotaTests.java)

### 5. 企業隔離與登入安全

- 企業 ID 只取自登入的會員，不接受由請求傳入。存取其他企業的資料一律回 `404`，不透露資料是否存在。
- token 只含會員 ID 與版本。每個請求都讀取會員目前的狀態與角色，因此停用、降級、修改密碼會立即生效，代價是多一次主鍵查詢。
- 連續 5 次密碼錯誤就鎖定 15 分鐘。帳號不存在、停用或鎖定時回相同的錯誤，且都執行一次雜湊比對，避免被推測帳號狀態。
- 日誌不含完整號碼、簡訊內容、密碼、token 或 email。SQL Server 的重複鍵值錯誤會帶出號碼，因此記錄前先移除欄位值。

程式：[`SecurityConfig`](src/main/java/com/notifyhub/member/SecurityConfig.java)、[`LogSafeException`](src/main/java/com/notifyhub/common/LogSafeException.java)　測試：[`EndpointPermissionTests`](src/test/java/com/notifyhub/member/EndpointPermissionTests.java)

## 操作示範

在管理後台一次發送 5 則，觀察成功、重試、失敗與退點。請先完成[本機啟動](#本機啟動)並註冊企業。

mock 依號碼末四碼決定結果：

| 末四碼 | 結果 | 額度 |
|---|---|---|
| `0001` | 號碼錯誤，直接失敗 | 退還 |
| `0002` | 每次都逾時，嘗試 4 次後失敗 | 退還 |
| `0003` | 前兩次服務中斷，第三次成功 | 扣 1 次 |
| `0004` | 供應商接受，但最後未送達 | 扣 1 次 |
| 其他 | 接受並送達 | 扣 1 次 |

1. **加值**：在「額度」加值 100 點。
2. **建立模板**：在「模板管理」新增以下模板，存成草稿後按「啟用」。

   ```
   {{name}} 您好，您的優惠碼為 {{code}}，歡迎使用。
   ```

3. **單筆發送**（選做）：選擇模板、填入號碼與變數，預覽內容與計費則數後發送。會另外扣 1 點，下方表格的點數不含這一則。
4. **批次發送**：選擇模板，貼上從 Excel 複製的收件人。以下用逗號分隔，也可以直接貼上：

   ```
   phone,name,code
   0900000001,甲,A001
   0900000002,乙,A002
   0900000003,丙,A003
   0900000004,丁,A004
   0900000005,戊,A005
   ```

   ![批次發送：貼上收件人並檢查](docs/images/batch-send.png)

5. **觀察結果**：批次詳情每 5 秒自動更新。前 5 點先全部預扣，最後只扣除供應商接受的 3 則，失敗的 2 則退還。

   | 發送後約 | 批次狀態 | 可用 | 預扣 |
   |---|---|---|---|
   | 5 秒 | 已送出 2、等待重試 2、失敗 1 | 96 | 2 |
   | 1 分多鐘 | 已送達 1、未送達 1、等待重試 2、失敗 1 | 96 | 2 |
   | 4 分鐘 | 已送達 2、未送達 1、等待重試 1、失敗 1 | 96 | 1 |
   | 15 分鐘 | 已送達 2、未送達 1、失敗 2 | 97 | 0 |

   ![批次詳情：各狀態的數量](docs/images/batch-detail.png)

6. **查看重試紀錄**：開啟末四碼 `0003` 的訊息，前兩次是暫時性錯誤，第三次由供應商接受。

   ![訊息詳情：每次嘗試的時間軸](docs/images/message-detail.png)

7. **手動重試**：開啟末四碼 `0001` 的失敗訊息，按「重試」。系統重新預扣 1 點，再次失敗後退還。
8. **對帳與報表**：在「額度」查看每一點的預扣、扣款與退還，在「報表」查看每日與模板統計，並可下載 CSV。

   ![額度：餘額與異動明細](docs/images/quota.png)

   ![報表：每日與模板統計](docs/images/reports.png)

9. **會員與權限**：在「會員管理」新增操作人員與檢視者，重新登入後比較可用的功能。

   ![會員管理](docs/images/members.png)

<details>
<summary>改以 Swagger UI 操作 API</summary>

先依[以 Swagger UI 登入](#以-swagger-ui-登入)取得 token，再依序執行。

![Swagger UI 的發送與批次端點](docs/images/swagger-ui.png)

1. **加值 100 點**：`POST /api/v1/quota/top-ups`，`Idempotency-Key` 填 `demo-topup-1`

   ```json
   { "points": 100, "note": "示範加值" }
   ```

2. **建立模板**：`POST /api/v1/templates`，記下回應的 `id`

   ```json
   { "name": "活動通知", "content": "{{name}} 您好，您的優惠碼為 {{code}}，歡迎使用。" }
   ```

3. **啟用模板**：`POST /api/v1/templates/{id}/activate`

4. **批次發送**：`POST /api/v1/batches`，`Idempotency-Key` 填 `demo-batch-1`，`templateId` 換成步驟 2 的 `id`

   ```json
   {
     "name": "示範批次",
     "templateId": 1,
     "recipients": [
       { "phone": "0900000001", "variables": { "name": "甲", "code": "A001" } },
       { "phone": "0900000002", "variables": { "name": "乙", "code": "A002" } },
       { "phone": "0900000003", "variables": { "name": "丙", "code": "A003" } },
       { "phone": "0900000004", "variables": { "name": "丁", "code": "A004" } },
       { "phone": "0900000005", "variables": { "name": "戊", "code": "A005" } }
     ]
   }
   ```

   回應為 `{ "id": 1, "totalCount": 5, "reservedPoints": 5 }`。以相同的 key 與內容再送一次，會得到相同結果，不會重複發送或扣點。

5. **查詢結果**：`GET /api/v1/batches/{id}` 查看各狀態的數量，`GET /api/v1/messages/{id}` 的 `attempts` 是每次嘗試的紀錄，`GET /api/v1/quota/transactions` 是額度明細，`GET /api/v1/reports/daily` 是每日統計（`from` 與 `to` 填台北時區的日期，例如 `2027-01-01`）

</details>

## 本機啟動

需要 JDK 25、Node.js 24 與執行中的 Docker Desktop。以下為 PowerShell，Bash 請改用 `cp` 與 `./mvnw`。

1. 建立 `.env`，並填入自訂的 `MSSQL_SA_PASSWORD`（規則寫在檔案內）與 `NOTIFYHUB_JWT_SECRET`：

   ```powershell
   Copy-Item .env.example .env
   notepad .env
   ```

   `NOTIFYHUB_JWT_SECRET` 是簽發登入 token 的金鑰，為 Base64 編碼、解碼後至少 32 bytes。缺少或過短時，應用程式無法啟動。產生方式：

   ```powershell
   $b = New-Object byte[] 32
   [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b)
   [Convert]::ToBase64String($b)
   ```

2. 啟動 SQL Server。第一次會下載映像檔，並自動建立 `notifyhub` 資料庫：

   ```powershell
   docker compose up -d
   ```

3. 啟動後端：

   ```powershell
   .\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=dev"
   ```

4. 啟動管理後台。後端保持執行，另外開一個 PowerShell：

   ```powershell
   cd frontend
   npm.cmd ci
   npm.cmd run dev
   ```

   開啟 <http://localhost:5173>，在登入頁按「註冊企業」建立企業與第一位 `ADMIN`，完成後會自動登入。接著可依[操作示範](#操作示範)進行。

repo 沒有預設帳號。註冊密碼至少 12 個字元。其他會員由 `ADMIN` 在「會員管理」新增，各角色的權限見[需求規格](docs/requirements.md#2-角色與權限)。

SQL Server 的密碼只在第一次啟動時設定，之後若要更換，須重建本機資料庫。

### 以 Swagger UI 登入

不使用管理後台時，開啟 <http://localhost:8080/swagger-ui/index.html>：

1. 執行 `POST /api/v1/auth/register` 建立企業；已在管理後台註冊時略過。
2. 執行 `POST /api/v1/auth/login`，複製回應的 `accessToken`。
3. 按右上角的 **Authorize**，貼上 token（不需加 `Bearer`）。之後的請求都會帶上它，2 小時後須重新登入。

### 重建本機資料庫

階段 9 之前建立的本機資料庫必須重建，否則應用程式會在執行 migration 時失敗：舊資料的建立者是已移除的假使用者，沒有對應的會員。

以下指令會**刪除本機資料庫的所有資料**：

```powershell
docker compose down -v
docker compose up -d
```

### 不使用 `dev` profile

`dev` profile 只提供本機資料庫的連線設定並讀取 `.env`。沒有它時，以環境變數指定：

| 環境變數 | 說明 |
|---|---|
| `SPRING_DATASOURCE_URL` | 例如 `jdbc:sqlserver://<主機>:1433;databaseName=notifyhub;encrypt=true` |
| `SPRING_DATASOURCE_USERNAME` | 資料庫帳號 |
| `SPRING_DATASOURCE_PASSWORD` | 資料庫密碼 |
| `NOTIFYHUB_JWT_SECRET` | 簽發 token 的金鑰 |

資料庫須事先建立並開啟 `READ_COMMITTED_SNAPSHOT`，見 `docker/mssql/init.sql`。資料表由應用程式啟動時建立。

## 測試

```powershell
.\mvnw.cmd verify
```

前端的檢查與測試在 `frontend/` 執行，不需要 Docker 或後端：

```powershell
npm.cmd run check
npm.cmd run test:unit -- --run
npm.cmd run build
```

後端測試以 Testcontainers 啟動自己的 SQL Server，不需要 `.env` 或 compose，但 Docker Desktop 必須正在執行。

目前後端共 443 個測試、前端共 515 個。每個 PR 都由 GitHub Actions 執行前後端的檢查。後端測試涵蓋：

- **併發**：多個執行緒同時領取、取消、預扣或註冊，確認每則只處理一次，額度不會變成負數
- **時間**：以可控制的 `Clock` 測試重試、預約與登入鎖定，不用 `sleep` 等待
- **權限**：逐一檢查每個端點在各角色與未登入時的結果；新增端點卻沒有加入清單時，測試會失敗
- **真實資料庫**：鎖定與 SQL 行為都在 SQL Server 上測試，不以 H2 代替

前端測試以真正的路由、登入狀態與 API client 開啟整個應用程式，只替換 `fetch`，涵蓋：

- **結果不明**：送出後沒有收到回應時，不重複發送、加值或新增會員
- **競爭**：連按、較晚回來的舊回應，以及送出途中離開畫面或登出
- **權限**：各角色可進入的畫面，以及操作中被降級或停用

## 範圍與限制

- 沒有串接真實電信商。要串接時，實作 [`SmsProvider`](src/main/java/com/notifyhub/provider/SmsProvider.java) 的 `send` 與 `queryStatus`，並確認對方是否支援以訊息 ID 去重；不支援時，逾時重試可能造成重複簡訊。
- 管理後台只在本機以開發伺服器執行，沒有部署設定、手機版畫面與瀏覽器自動化測試；版面以 1280 像素寬度檢查。
- 沒有線上金流，額度由管理員手動加值。
- 登入沒有 refresh token、email 驗證與 IP 限制，正式對外開放前須補上後兩項。

## 文件

- [需求規格](docs/requirements.md)
- [資料表設計](docs/database.md)
- [API 清單](docs/api.md)
- [前端規格](docs/frontend.md)
- [分段開發計畫](docs/plan.md)
