CREATE TABLE quota_accounts (
    organization_id  bigint PRIMARY KEY REFERENCES organizations(id),
    available        bigint            NOT NULL DEFAULT 0 CHECK (available >= 0),
    reserved         bigint            NOT NULL DEFAULT 0 CHECK (reserved >= 0),
    updated_at       datetimeoffset(6) NOT NULL DEFAULT SYSUTCDATETIME()
);

CREATE TABLE quota_transactions (
    id               bigint IDENTITY PRIMARY KEY,
    organization_id  bigint            NOT NULL REFERENCES organizations(id),
    message_id       bigint,                                      -- 加值時為 NULL；外鍵在建立 messages 後補上
    type             nvarchar(20)      NOT NULL
                     CHECK (type IN ('TOP_UP', 'RESERVE', 'CAPTURE', 'RELEASE')),
    points           bigint            NOT NULL CHECK (points > 0),
    note             nvarchar(200),
    idempotency_key  nvarchar(100) COLLATE Latin1_General_100_BIN2,  -- 只有加值使用
    created_by       bigint,                                         -- 背景程序為 NULL
    created_at       datetimeoffset(6) NOT NULL DEFAULT SYSUTCDATETIME(),
    CHECK ((type = 'TOP_UP' AND message_id IS NULL AND idempotency_key IS NOT NULL)
        OR (type <> 'TOP_UP' AND message_id IS NOT NULL))
);

-- SQL Server 的 UNIQUE 把 NULL 視為相同值，所以用篩選索引
CREATE UNIQUE INDEX uq_quota_tx_idempotency ON quota_transactions (organization_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;
CREATE INDEX idx_quota_tx_org_created ON quota_transactions (organization_id, created_at DESC, id DESC);
CREATE INDEX idx_quota_tx_message ON quota_transactions (message_id);
