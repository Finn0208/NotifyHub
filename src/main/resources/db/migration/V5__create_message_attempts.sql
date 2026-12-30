-- 以 (message_id, attempt_no) 為叢集索引：回寫時直接定位單一資料列，
-- 不會因資料表很小而改用掃描，去等待其他訊息的鎖而造成死結。
CREATE TABLE message_attempts (
    id             bigint IDENTITY   NOT NULL PRIMARY KEY NONCLUSTERED,
    message_id     bigint            NOT NULL REFERENCES messages(id),
    attempt_no     int               NOT NULL,
    result         nvarchar(20)      NOT NULL DEFAULT 'STARTED'
                   CHECK (result IN ('STARTED', 'ACCEPTED', 'RETRYABLE_ERROR',
                                     'PERMANENT_ERROR', 'ABANDONED')),
    error_code     nvarchar(50),
    error_message  nvarchar(500),                           -- 不可含有完整號碼或簡訊內容
    started_at     datetimeoffset(6) NOT NULL,              -- 由應用程式的 Clock 寫入，刻意不設預設值
    finished_at    datetimeoffset(6),
    CONSTRAINT uq_attempts_no UNIQUE CLUSTERED (message_id, attempt_no)
);
