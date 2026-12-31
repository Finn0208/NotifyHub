# 分段開發計畫

每個階段對應一個 GitHub Issue、一個分支與一個 PR。前一階段測試通過並合併後，再開始下一階段。

會員模組排在最後，先用 `CurrentUserProvider` 隔開，業務功能不必等它。額度比發送更早做，因為建立訊息時就要在同一個交易內預扣。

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
| 9 | 會員、權限、JWT | 1–8（需為所有端點補上權限） |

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

規格見 [requirements.md](requirements.md#36-會員與登入)、[database.md](database.md#會員)、[api.md](api.md#會員階段-9)。這三份是目標，沿用的程式碼要調整到符合它們。

**沿用既有程式碼**：會員、權限、JWT 可移植 Finn 先前自己寫的程式碼。移植前以 git 紀錄（`git log --follow`、`git blame`）逐檔確認作者；混有其他人修改的檔案不移植，改為重寫。

建議依以下順序實作，每一步測試通過就 commit：

移植時一律改用注入的 `Clock` 與 `Instant`，並以條件式更新取代先讀再寫。

1. **資料表與帳號**：`members`、註冊、密碼雜湊。
2. **登入與 JWT**：
   - 登入失敗次數與暫時鎖定，見 [database.md](database.md#會員)。
   - 使用 `spring-boot-starter-security-oauth2-resource-server`，以 `NimbusJwtEncoder`、`NimbusJwtDecoder` 簽發與驗證（HS256），不自行解析 JWT。移植的程式碼若使用其他 JWT 套件，改用這組。
   - 金鑰由環境變數 `NOTIFYHUB_JWT_SECRET` 提供，為 Base64 編碼、解碼後至少 32 bytes。在 `application.properties` 寫成 `notifyhub.jwt.secret=${NOTIFYHUB_JWT_SECRET:}`，才能同時讀到 `.env`；`.env.example` 只放空值與產生方式。測試執行時隨機產生。
   - 簽發時間與有效期限檢查都使用注入的 `Clock`（`JwtTimestampValidator#setClock`）。預設允許 60 秒時鐘誤差。
   - 簽章驗證後，由 `Converter<Jwt, AbstractAuthenticationToken>` 讀取會員，檢查狀態與 token 版本，不符時丟出 `InvalidBearerTokenException`。
3. **取代固定使用者**：`CurrentUserProvider` 改由登入資訊取得，刪除 `FixedCurrentUserProvider`、`db/dev` 的示範企業與相關設定。示範資料改由註冊建立，repo 不放預設帳號與密碼。
4. **角色檢查**：集中寫在 `SecurityFilterChain`，不分散到各 Controller。由上而下比對，第一個符合的規則生效：

   | 路徑 | 允許 |
   |---|---|
   | `ERROR` dispatch | 所有人，否則錯誤會被蓋成 401 |
   | `POST /auth/register`、`POST /auth/login`、Swagger UI、`/v3/api-docs/**` | 所有人 |
   | `/me/**`（含 `/me`） | 已登入 |
   | `/members/**`（含 `/members`）、`POST /quota/top-ups` | `ADMIN` |
   | `GET /api/v1/**`、`POST /templates/{id}/preview` | 已登入 |
   | 其他 `/api/v1/**` | `ADMIN`、`OPERATOR` |
   | 其餘路徑 | 拒絕 |

   除了 Swagger 相關路徑，表中省略 `/api/v1` 前綴。
5. **會員管理**：`/members` 與 `/me/password`。
6. **`created_by` 外鍵**：用另一個 migration 補上。既有測試直接寫入的會員 ID 7 並不存在，改為先由 `MessagingFixture` 建立會員。
7. **文件**：README 補上金鑰設定、重建本機資料庫、註冊與在 Swagger UI 使用 token 的步驟，並恢復 `SPRING_DATASOURCE_*` 說明（沒有 `dev` profile 時，如何以環境變數指定資料庫）。

**容易出錯的地方**

- 認證與授權失敗發生在 Controller 之前，不會經過 `GlobalExceptionHandler`。要自訂 `AuthenticationEntryPoint` 與 `AccessDeniedHandler` 回傳相同的錯誤格式，並同時設定在 `oauth2ResourceServer` 與 `exceptionHandling`。
- 若改用 `@PreAuthorize`，`AccessDeniedException` 會被 `GlobalExceptionHandler` 的 `Exception` 處理攔下而變成 500，必須另外處理。
- 只用 `Authorization` header 而不用 cookie，因此停用 CSRF 與 session（`STATELESS`）。
- `BCryptPasswordEncoder` 遇到超過 72 bytes 的新密碼會丟出例外，要先驗證並回 400。使用 `PasswordEncoderFactories.createDelegatingPasswordEncoder()`，日後才能更換演算法。
- `record` 的 `toString()` 會印出所有欄位，含密碼或 token 的請求與回應不可寫入日誌。
- 加入 Spring Security 後，既有 API 測試會全部變成 401。只測業務規則的測試以 `@WithMockUser` 指定角色，並保留對 `CurrentUserProvider` 的模擬；權限測試則必須註冊、登入並使用真的 token。

**完成條件**

- 每個端點都有權限測試，涵蓋各角色允許與拒絕的情況，以及未登入回 401。新增端點卻沒有加入測試清單時，測試會失敗。
- 跨企業存取回 404。
- 過期、簽章錯誤、會員已停用、修改密碼前簽發的 token 都回 401；降級後的下一個請求就套用新角色。
- 兩位 `ADMIN` 同時停用對方，只有一方成功。同時以相同 email 註冊，只建立一個企業。
- 同時送出 5 次錯誤密碼後帳號被鎖定，此時正確密碼也無法登入；15 分鐘後可以登入。以可控制的 `Clock` 測試，不用 `sleep`。
- JWT 金鑰只來自環境變數，缺少或過短時無法啟動。沒有 `dev` profile 也能啟動，且任何 profile 都沒有假使用者。
- 日誌測試確認沒有密碼、token 與 email。
