CREATE TABLE members (
    id                  bigint IDENTITY PRIMARY KEY,
    organization_id     bigint            NOT NULL REFERENCES organizations(id),
    email               nvarchar(254) COLLATE Latin1_General_100_BIN2 NOT NULL,  -- 已去除空白並轉為小寫
    name                nvarchar(100)     NOT NULL,
    password_hash       nvarchar(200)     NOT NULL,            -- 含演算法前綴，例如 {bcrypt}
    role                nvarchar(20)      NOT NULL
                        CHECK (role IN ('ADMIN', 'OPERATOR', 'VIEWER')),
    status              nvarchar(20)      NOT NULL DEFAULT 'ACTIVE'
                        CHECK (status IN ('ACTIVE', 'DISABLED')),
    token_version       int               NOT NULL DEFAULT 0,  -- 加 1 會使先前的 token 全部失效
    failed_login_count  int               NOT NULL DEFAULT 0,  -- 連續密碼錯誤的次數
    locked_until        datetimeoffset(6),                     -- 在此之前不可登入
    created_at          datetimeoffset(6) NOT NULL,            -- 由應用程式的 Clock 寫入，刻意不設預設值
    updated_at          datetimeoffset(6) NOT NULL,
    CONSTRAINT uq_members_email UNIQUE (email)
);

CREATE INDEX idx_members_org ON members (organization_id, id DESC);
