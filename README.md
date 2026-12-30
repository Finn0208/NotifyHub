# NotifyHub

企業簡訊/通知發送平台：發送模板管理、單筆與批次發送、發送狀態與失敗重試、額度與計費紀錄、發送報表。

簡訊供應商以介面加 mock 實作，不會發送真實簡訊。

目前完成階段 1（專案骨架）、階段 2（模板管理）、階段 3（額度帳戶）、階段 4（單筆發送與 mock 供應商）、階段 5（失敗重試與當機復原）、階段 6（批次與預約發送）與階段 7（送達回報）。

發送時依號碼末四碼模擬供應商的結果，對照表見[開發計畫的階段 4](docs/plan.md#階段-4單筆發送與-mock-供應商)。

## 本機啟動

需要 JDK 25 與執行中的 Docker Desktop。以下為 PowerShell，Bash 請改用 `cp` 與 `./mvnw`。

1. 建立 `.env`，並填入自訂的 `MSSQL_SA_PASSWORD`（規則寫在檔案內）：

   ```powershell
   Copy-Item .env.example .env
   notepad .env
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

`dev` profile 會載入示範企業與固定的假使用者。會員模組完成前，沒有 `dev` 或 `test` profile 時因為缺少目前使用者，應用程式會無法啟動。

SQL Server 的密碼只在第一次啟動時設定。之後若要更換，可用 `docker compose down -v` 刪除本機資料庫後重新啟動。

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
