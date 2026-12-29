CREATE TABLE templates (
    id               bigint IDENTITY PRIMARY KEY,
    organization_id  bigint            NOT NULL REFERENCES organizations(id),
    name             nvarchar(100)     NOT NULL,
    content          nvarchar(1000)    NOT NULL,
    status           nvarchar(20)      NOT NULL DEFAULT 'DRAFT'
                     CHECK (status IN ('DRAFT', 'ACTIVE', 'ARCHIVED')),
    version          bigint            NOT NULL DEFAULT 0,  -- 樂觀鎖
    created_by       bigint            NOT NULL,
    created_at       datetimeoffset(6) NOT NULL DEFAULT SYSUTCDATETIME(),
    updated_at       datetimeoffset(6) NOT NULL DEFAULT SYSUTCDATETIME(),
    CONSTRAINT uq_templates_name UNIQUE (organization_id, name)
);
