-- 可重複執行。compose 與 Testcontainers 共用，確保開發與測試的資料庫設定相同。
IF DB_ID(N'notifyhub') IS NULL
    CREATE DATABASE notifyhub;
GO
IF EXISTS (SELECT 1 FROM sys.databases WHERE name = N'notifyhub' AND is_read_committed_snapshot_on = 0)
    ALTER DATABASE notifyhub SET READ_COMMITTED_SNAPSHOT ON WITH ROLLBACK IMMEDIATE;
GO
