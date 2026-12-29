CREATE TABLE templates (
    id               bigint IDENTITY PRIMARY KEY,
    organization_id  bigint            NOT NULL REFERENCES organizations(id),
    -- 預設定序會忽略表情符號，使「活動」與「活動🎉」被視為同名。此定序雖以日文命名，
    -- 但能區分表情符號且不分大小寫；Latin1_General_100 系列仍會把 ✅ 和 ⭐ 視為相同。
    name             nvarchar(100) COLLATE Japanese_XJIS_140_CI_AS_KS_WS NOT NULL,
    content          nvarchar(1000)    NOT NULL,
    status           nvarchar(20)      NOT NULL DEFAULT 'DRAFT'
                     CHECK (status IN ('DRAFT', 'ACTIVE', 'ARCHIVED')),
    version          bigint            NOT NULL DEFAULT 0,  -- 樂觀鎖
    created_by       bigint            NOT NULL,
    created_at       datetimeoffset(6) NOT NULL DEFAULT SYSUTCDATETIME(),
    updated_at       datetimeoffset(6) NOT NULL DEFAULT SYSUTCDATETIME(),
    CONSTRAINT uq_templates_name UNIQUE (organization_id, name)
);
