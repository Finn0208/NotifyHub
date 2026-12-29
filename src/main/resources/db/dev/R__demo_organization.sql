-- 只在 dev profile 載入。id 必須與 FixedCurrentUserProvider 的企業 ID 相同。
IF NOT EXISTS (SELECT 1 FROM organizations WHERE id = 1)
BEGIN
    SET IDENTITY_INSERT organizations ON;
    INSERT INTO organizations (id, name) VALUES (1, N'示範企業');
    SET IDENTITY_INSERT organizations OFF;
END
