CREATE TABLE message_batches (
    id               bigint IDENTITY PRIMARY KEY,
    organization_id  bigint            NOT NULL REFERENCES organizations(id),
    template_id      bigint            NOT NULL REFERENCES templates(id),
    name             nvarchar(100)     NOT NULL,
    total_count      int               NOT NULL CHECK (total_count BETWEEN 1 AND 1000),
    scheduled_at     datetimeoffset(6),
    cancelled_at     datetimeoffset(6),                     -- 第一次取消的時間
    idempotency_key  nvarchar(100) COLLATE Latin1_General_100_BIN2 NOT NULL,
    request_hash     nvarchar(64)      NOT NULL,            -- 請求內容的 SHA-256
    created_by       bigint            NOT NULL,
    created_at       datetimeoffset(6) NOT NULL,            -- 由應用程式的 Clock 寫入，刻意不設預設值
    CONSTRAINT uq_batches_idempotency UNIQUE (organization_id, idempotency_key)
);

CREATE INDEX idx_batches_org_created ON message_batches (organization_id, created_at DESC, id DESC);

ALTER TABLE messages
    ADD CONSTRAINT fk_messages_batch FOREIGN KEY (batch_id) REFERENCES message_batches(id);
