# NotifyHub

企業簡訊/通知發送平台：發送模板管理、單筆與批次發送、發送狀態與失敗重試、額度與計費紀錄、發送報表。

簡訊供應商以介面加 mock 實作，不會發送真實簡訊。

[開發計畫](docs/plan.md)的階段 1 至 9 都已完成。

發送時依號碼末四碼模擬供應商的結果，對照表見[開發計畫的階段 4](docs/plan.md#階段-4單筆發送與-mock-供應商)。

## 本機啟動

需要 JDK 25 與執行中的 Docker Desktop。以下為 PowerShell，Bash 請改用 `cp` 與 `./mvnw`。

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

3. 啟動應用程式：

   ```powershell
   .\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=dev"
   ```

4. 開啟 Swagger UI：<http://localhost:8080/swagger-ui/index.html>

SQL Server 的密碼只在第一次啟動時設定，之後若要更換，須重建本機資料庫。

### 註冊與登入

repo 沒有預設帳號，請在 Swagger UI 自行建立：

1. 執行 `POST /api/v1/auth/register`，建立企業與第一位 `ADMIN`。密碼至少 12 個字元。
2. 執行 `POST /api/v1/auth/login`，複製回應的 `accessToken`。
3. 按右上角的 **Authorize**，貼上 token（不需加 `Bearer`）。之後的請求都會帶上它，2 小時後須重新登入。
4. 執行 `POST /api/v1/quota/top-ups` 加值，再建立並啟用模板，就可以發送。

其他會員由 `ADMIN` 以 `POST /api/v1/members` 建立，各角色的權限見[需求規格](docs/requirements.md#2-角色與權限)。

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

測試以 Testcontainers 啟動自己的 SQL Server，不需要 `.env` 或 compose。

## 文件

- [需求規格](docs/requirements.md)
- [資料表設計](docs/database.md)
- [API 清單](docs/api.md)
- [分段開發計畫](docs/plan.md)
