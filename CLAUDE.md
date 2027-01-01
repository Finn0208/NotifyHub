# NotifyHub

企業簡訊/通知發送平台。簡訊供應商只有 mock 實作，不可串接真實電信商。

請用繁體中文回覆與撰寫文件；程式碼識別名稱用英文。

## 先讀文件

- 功能、狀態流程與計費規則：`docs/requirements.md`
- 資料表、領取佇列與額度更新方式：`docs/database.md`
- 端點與錯誤代碼：`docs/api.md`
- 前端畫面、技術與呼叫 API 的規則：`docs/frontend.md`
- 階段、依賴與完成條件：`docs/plan.md`

一次只做一個階段，不提前實作後面的功能。實作與文件不一致時，先問 Finn，再於同一個 PR 更新文件。

## 技術

Java 25、Spring Boot 4.2、Maven、SQL Server 2022、Flyway、Spring Data JPA、springdoc-openapi 3.x、JUnit 5、Testcontainers。

- 套件版本交給 Spring Boot 管理，只有它沒管理的才自行指定。
- 許多網路範例仍是 Spring Boot 3，starter 名稱與 Jackson 套件可能不同，請以 4.2 官方文件為準。
- 前端（`frontend/`，階段 10 起）：Vue 3、JavaScript、PrimeVue。PrimeVue 固定第 4 版，不可升級到第 5 版，原因與安裝指令見 `docs/frontend.md`。
- SQL Server 的型別、索引與鎖定寫法見 `docs/database.md`，不要套用 PostgreSQL 或 MySQL 語法。

## 指令

第一次使用前，先依 `README.md` 建立 `.env`（資料庫密碼與 JWT 金鑰）。Finn 使用 Windows，以下為 PowerShell：

```powershell
docker compose up -d                                              # 啟動 SQL Server
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=dev"       # 啟動應用程式
.\mvnw.cmd test "-Dtest=ClassName"                                # 執行單一測試
.\mvnw.cmd verify                                                 # 提交前執行全部檢查
```

Testcontainers 也需要 Docker Desktop 正在執行。

前端指令在 `frontend/` 執行，需要 Node.js 24：

```powershell
npm.cmd ci                                # 依 package-lock.json 安裝
npm.cmd run dev                           # 啟動開發伺服器，/api 轉送到 localhost:8080
npm.cmd run test:unit -- --run            # 執行測試一次；最後加上檔名可只執行單一檔案
npm.cmd run lint                          # 檢查並自動修正
npm.cmd run format                        # 以 Prettier 排版
npm.cmd run check                         # 提交前：oxlint、ESLint 與排版，只檢查不修改
npm.cmd run build                         # 提交前：建置
```

## 日誌

SLF4J 與 Spring Boot 預設的 Logback，全部設定在 `application.properties`，沒有 `logback-spring.xml`。輸出到主控台與 `logs/notifyhub.log`（相對於工作目錄，測試也寫入同一個檔案）。`com.notifyhub` 為 DEBUG，其餘為 INFO。

## 結構

依功能分套件，根套件為 `com.notifyhub`：

```
common/     錯誤處理、Clock、CurrentUserProvider
template/   模板、渲染、則數計算
quota/      額度帳戶與明細
message/    單筆、批次、狀態轉換
dispatch/   背景領取、重試、回收、送達查詢
provider/   SmsProvider 與 mock
report/     報表
member/     會員、登入、JWT 與權限
```

每個功能內分為 `Controller` → `Service` → `Repository`。Controller 只處理 HTTP，不回傳 Entity；跨功能只呼叫對方的 Service。唯一例外是 `report/`：它的查詢可以直接讀取其他功能的資料表，但不可寫入。

## 必守規則

1. 企業 ID 只能來自 `CurrentUserProvider`，查詢業務資料一律帶 `organization_id`。背景程序則使用訊息本身的企業 ID。
2. 呼叫供應商時不可持有資料庫交易。
3. 狀態與額度在同一個交易內更新，並以條件式更新防止競爭；更新 0 筆就不可繼續動額度。
4. `quota_transactions` 只新增，不修改也不刪除。
5. 時間一律注入 `Clock`，不直接呼叫 `Instant.now()`；時間欄位用 `Instant`。
6. 已合併的 Flyway migration 不可修改，只能新增。
7. 併發與 SQL 行為用 Testcontainers 的 SQL Server 測試，不用 H2。
8. 日誌不可出現完整號碼、簡訊內容、密碼、token 或 email。
9. repo 是公開的，不可提交金鑰、真實號碼或他人的私有程式碼。

## 會員模組

- 其他功能只依賴 `CurrentUserProvider`，不直接接觸會員資料表、JWT 或 Spring Security。
- 權限集中在 `member/SecurityConfig`，由上而下比對。新增端點時，也要加入 `EndpointPermissionTests` 的清單，否則測試會失敗。
- 沒有假使用者與預設帳號。只測業務規則的測試使用 `@WithMockUser` 並模擬 `CurrentUserProvider`；`created_by` 必須是存在的會員，由 `MessagingFixture` 建立。
- 沿用他處的程式碼前，先以 git 紀錄確認作者，不可移植其他人寫的程式碼。

## Git

- 分支：`feature/<階段>-<簡短名稱>`，例如 `feature/2-templates`。不直接推送到 `main`。
- commit 訊息用繁體中文，說明做了什麼與原因。
- PR 描述寫上 `Closes #<issue 編號>`。
