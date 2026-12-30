CREATE TABLE messages (
    id                     bigint IDENTITY PRIMARY KEY,
    organization_id        bigint            NOT NULL REFERENCES organizations(id),
    template_id            bigint            NOT NULL REFERENCES templates(id),
    batch_id               bigint,                          -- 外鍵在建立 message_batches 後補上
    phone                  nvarchar(20)      NOT NULL,
    content                nvarchar(1000)    NOT NULL,      -- 渲染後的內容
    encoding               nvarchar(10)      NOT NULL CHECK (encoding IN ('GSM7', 'UCS2')),
    segments               int               NOT NULL CHECK (segments BETWEEN 1 AND 5),
    status                 nvarchar(20)      NOT NULL DEFAULT 'PENDING'
                           CHECK (status IN ('PENDING', 'PROCESSING', 'RETRY_WAIT', 'SENT',
                                             'DELIVERED', 'UNDELIVERED', 'FAILED', 'CANCELLED')),
    scheduled_at           datetimeoffset(6),
    next_attempt_at        datetimeoffset(6),               -- 可領取的時間
    attempt_count          int               NOT NULL DEFAULT 0,
    max_attempts           int               NOT NULL DEFAULT 4,
    claim_token            uniqueidentifier,                -- 每次領取產生新值
    locked_until           datetimeoffset(6),
    provider               nvarchar(30),
    provider_message_id    nvarchar(100),
    last_error_code        nvarchar(50),
    next_receipt_check_at  datetimeoffset(6),
    sent_at                datetimeoffset(6),
    completed_at           datetimeoffset(6),
    idempotency_key        nvarchar(100) COLLATE Latin1_General_100_BIN2,  -- 批次中的訊息為 NULL
    request_hash           nvarchar(64),
    created_by             bigint            NOT NULL,
    created_at             datetimeoffset(6) NOT NULL,      -- 由應用程式的 Clock 寫入，刻意不設預設值
    CHECK (batch_id IS NOT NULL OR (idempotency_key IS NOT NULL AND request_hash IS NOT NULL))
);

-- SQL Server 的 UNIQUE 把 NULL 視為相同值，可為 NULL 的欄位要用篩選索引
CREATE UNIQUE INDEX uq_messages_idempotency ON messages (organization_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;
CREATE UNIQUE INDEX uq_messages_batch_phone ON messages (batch_id, phone)
    WHERE batch_id IS NOT NULL;
CREATE INDEX idx_messages_due ON messages (next_attempt_at, id)
    INCLUDE (status) WHERE status IN ('PENDING', 'RETRY_WAIT');
CREATE INDEX idx_messages_expired_lock ON messages (locked_until)
    INCLUDE (status) WHERE status = 'PROCESSING';
CREATE INDEX idx_messages_receipt ON messages (next_receipt_check_at)
    INCLUDE (status) WHERE status = 'SENT' AND next_receipt_check_at IS NOT NULL;
CREATE INDEX idx_messages_org_created ON messages (organization_id, created_at DESC, id DESC);

ALTER TABLE quota_transactions
    ADD CONSTRAINT fk_quota_tx_message FOREIGN KEY (message_id) REFERENCES messages(id);
