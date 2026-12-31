# 資料表設計

資料庫為 SQL Server 2022，由 Flyway 管理。以下 SQL 是設計基準，實作時依 [plan.md](plan.md) 的階段拆成多個 migration。

```mermaid
erDiagram
    organizations ||--|| quota_accounts : has
    organizations ||--o{ members : employs
    organizations ||--o{ templates : owns
    organizations ||--o{ message_batches : owns
    organizations ||--o{ messages : owns
    organizations ||--o{ quota_transactions : owns
    templates ||--o{ messages : renders
    message_batches |o--o{ messages : groups
    messages ||--o{ message_attempts : has
    messages |o--o{ quota_transactions : causes
```

`members`（`V8`）與所有 `created_by` 的外鍵（`V9`）見[會員](#會員)。

## 結構

```sql
CREATE TABLE organizations (
    id          bigint IDENTITY PRIMARY KEY,
    name        nvarchar(100)     NOT NULL,
    created_at  datetimeoffset(6) NOT NULL DEFAULT SYSUTCDATETIME()
);

CREATE TABLE members (
    id               bigint IDENTITY PRIMARY KEY,
    organization_id  bigint            NOT NULL REFERENCES organizations(id),
    email            nvarchar(254) COLLATE Latin1_General_100_BIN2 NOT NULL,  -- 已去除空白並轉為小寫
    name             nvarchar(100)     NOT NULL,
    password_hash    nvarchar(200)     NOT NULL,            -- 含演算法前綴，例如 {bcrypt}
    role             nvarchar(20)      NOT NULL
                     CHECK (role IN ('ADMIN', 'OPERATOR', 'VIEWER')),
    status           nvarchar(20)      NOT NULL DEFAULT 'ACTIVE'
                     CHECK (status IN ('ACTIVE', 'DISABLED')),
    token_version    int               NOT NULL DEFAULT 0,  -- 加 1 會使先前的 token 全部失效
    failed_login_count  int            NOT NULL DEFAULT 0,  -- 連續密碼錯誤的次數
    locked_until     datetimeoffset(6),                     -- 在此之前不可登入
    created_at       datetimeoffset(6) NOT NULL,            -- 由應用程式的 Clock 寫入，刻意不設預設值
    updated_at       datetimeoffset(6) NOT NULL,
    CONSTRAINT uq_members_email UNIQUE (email)
);

CREATE INDEX idx_members_org ON members (organization_id, id DESC);

CREATE TABLE templates (
    id               bigint IDENTITY PRIMARY KEY,
    organization_id  bigint            NOT NULL REFERENCES organizations(id),
    name             nvarchar(100) COLLATE Japanese_XJIS_140_CI_AS_KS_WS NOT NULL,  -- 能區分表情符號
    content          nvarchar(1000)    NOT NULL,
    status           nvarchar(20)      NOT NULL DEFAULT 'DRAFT'
                     CHECK (status IN ('DRAFT', 'ACTIVE', 'ARCHIVED')),
    version          bigint            NOT NULL DEFAULT 0,  -- 樂觀鎖
    created_by       bigint            NOT NULL,
    created_at       datetimeoffset(6) NOT NULL DEFAULT SYSUTCDATETIME(),
    updated_at       datetimeoffset(6) NOT NULL DEFAULT SYSUTCDATETIME(),
    CONSTRAINT uq_templates_name UNIQUE (organization_id, name)
);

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

CREATE TABLE messages (
    id                     bigint IDENTITY PRIMARY KEY,
    organization_id        bigint            NOT NULL REFERENCES organizations(id),
    template_id            bigint            NOT NULL REFERENCES templates(id),
    batch_id               bigint            REFERENCES message_batches(id),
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
    next_receipt_check_at  datetimeoffset(6),               -- 下次查詢送達結果的時間；SENT 時為 NULL 代表已停止
    sent_at                datetimeoffset(6),
    completed_at           datetimeoffset(6),               -- 送達、未送達、失敗或取消的時間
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

CREATE TABLE quota_accounts (
    organization_id  bigint PRIMARY KEY REFERENCES organizations(id),
    available        bigint            NOT NULL DEFAULT 0 CHECK (available >= 0),
    reserved         bigint            NOT NULL DEFAULT 0 CHECK (reserved >= 0),
    updated_at       datetimeoffset(6) NOT NULL DEFAULT SYSUTCDATETIME()
);

CREATE TABLE quota_transactions (
    id               bigint IDENTITY PRIMARY KEY,
    organization_id  bigint            NOT NULL REFERENCES organizations(id),
    message_id       bigint            REFERENCES messages(id),   -- 加值時為 NULL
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

CREATE UNIQUE INDEX uq_quota_tx_idempotency ON quota_transactions (organization_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;
CREATE INDEX idx_quota_tx_org_created ON quota_transactions (organization_id, created_at DESC, id DESC);
CREATE INDEX idx_quota_tx_message ON quota_transactions (message_id);
```

### SQL Server 注意事項

- 字串一律用 `nvarchar`，並設定 `hibernate.use_nationalized_character_data=true`。JDBC driver 預設以 Unicode 傳送字串參數，欄位若為 `varchar`，隱含轉型可能讓索引失效。
- 時間用 `datetimeoffset(6)`，對應 Java 的 `Instant`，一律寫入 UTC。
- 預設定序通常不分大小寫，所以 `idempotency_key` 指定 `BIN2` 定序。
- 預設的 `SQL_Latin1_General_CP1_CI_AS` 會忽略表情符號，使「活動」與「活動🎉」被視為同名，`keyword=🎉` 也會符合所有模板。因此 `templates.name` 指定 `Japanese_XJIS_140_CI_AS_KS_WS`：名稱雖是日文，但能區分表情符號，且維持不分大小寫；全形與半形、平假名與片假名則視為不同。不要改用 `Latin1_General_100` 系列，它仍會把 ✅ 和 ⭐ 視為相同。
- 查詢篩選索引時，`status` 條件要寫成常值而非參數，否則可能用不到索引。
- 單一 SQL 最多約 2,100 個參數，批次寫入與 `IN` 查詢要分段。
- 多列 `INSERT` 的 `OUTPUT` 不保證順序與輸入相同，必須使用回傳的 ID 與欄位，不可依順序對應。
- 重複鍵值與資料過長的錯誤訊息會帶出欄位值，可能包含完整號碼。因此關閉 Hibernate 的 `org.hibernate.orm.jdbc.error` logger，記錄例外時一律經過 `LogSafeException`。
- 資料庫開啟 `READ_COMMITTED_SNAPSHOT`，減少報表查詢與發送互相等待。

## 發送佇列

用 `messages` 表本身當佇列。建立訊息與預扣額度在同一個交易內完成，不會發生「扣了額度卻沒進佇列」，第一版也少維運一套訊息佇列。代價是吞吐量受限於資料庫，日後可改用訊息佇列。

每次領取分三步，**呼叫供應商時不可持有資料庫交易**：

1. 短交易：領取到期訊息，每批最多 50 則，鎖定 2 分鐘；階段 5 起另為每則新增一筆 `STARTED` 的嘗試紀錄。

   ```sql
   SELECT TOP (:limit) id
   FROM messages WITH (UPDLOCK, READPAST, ROWLOCK, INDEX(idx_messages_due))
   WHERE status IN ('PENDING', 'RETRY_WAIT') AND next_attempt_at <= :now AND attempt_count >= 0
   ORDER BY next_attempt_at, id;

   -- :ids 為上一句選出的訊息；沒有到期的訊息就不執行
   WITH due AS (
       SELECT * FROM messages WITH (FORCESEEK) WHERE id IN (:ids)
   )
   UPDATE due
   SET status = 'PROCESSING', attempt_count = attempt_count + 1,
       claim_token = NEWID(), locked_until = :lockedUntil
   OUTPUT inserted.*;
   ```

   `READPAST` 會跳過其他 worker 已鎖定的資料列，`UPDLOCK` 避免兩個 worker 選到同一列。
   `INDEX` 提示不可省略：少了它，SQL Server 可能掃描整張表再排序，把所有待發訊息都鎖住，其他 worker 就領不到訊息。
   兩句在同一個交易內執行，不可合併成單一 `UPDATE`：SQL Server 有時會在 `TOP` 之前排序或暫存，把所有到期的訊息都鎖住，其他 worker 就領不到。
   `attempt_count >= 0` 看似多餘，但不可刪除：這個欄位不在 `idx_messages_due` 內，會讓查詢連同主鍵列一起鎖定。少了它，取消與領取同時發生時會死結。
   更新時的 `FORCESEEK` 不可省略：資料表小時，SQL Server 可能改為掃描叢集索引，去等待其他交易鎖住的列而造成死結。提示要放在 CTE 內，直接寫在 `UPDATE` 的目標資料表會被 SQL Server 拒絕。
   `:now` 與 `:lockedUntil` 都來自應用程式的 `Clock`；`next_attempt_at`、`locked_until`、`created_at` 與嘗試紀錄的時間也由它寫入，不可混用資料庫時間，否則兩邊時鐘有誤差時會提早或延後領取。`status` 條件維持常值。

2. 交易外：呼叫供應商。單次逾時設 5 秒，並控制每批數量與平行度，使整批能在 2 分鐘內完成。
3. 短交易：以 `id`、`status = 'PROCESSING'` 和 `claim_token` 為條件更新結果，同時更新嘗試紀錄與額度。更新 0 筆代表已被其他程序接手，必須放棄結果，不可動額度。所有流程都依訊息、嘗試紀錄、額度帳戶的順序更新，以相同順序取得鎖。

`locked_until` 過期的訊息由另一個排程回收：把該次嘗試標為 `ABANDONED`，未達 `max_attempts` 則改為 `RETRY_WAIT`，否則改為 `FAILED` 並退還額度，`last_error_code` 都記為 `ABANDONED`。重試時間套用相同的退避間隔。回收以 `id`、`status = 'PROCESSING'`、`claim_token` 和 `locked_until <= :now` 為條件更新並清除 `claim_token`，因此與原本的 worker 同時回寫時只有一方成功；更新 0 筆就不可動嘗試紀錄與額度。階段 4 領取的訊息沒有嘗試紀錄，回收時照常處理，不補造紀錄。

`message_attempts` 以 `(message_id, attempt_no)` 為叢集索引，回寫時直接定位單一資料列，不會因資料表很小而改用掃描，去等待其他訊息的鎖。`error_message` 只存固定說明或例外類別，不存供應商例外的原始訊息，因為其中可能有號碼或內容。

手動重試時設 `max_attempts = attempt_count + 4`、`next_attempt_at` 為目前時間，嘗試編號持續遞增，並清除 `completed_at`、`last_error_code` 等上一輪的結果欄位，舊的失敗原因只保留在嘗試紀錄。以 `status = 'FAILED'` 為條件更新後才預扣額度，額度不足就整個復原。退避間隔依「本輪第幾次」計算：`attempt_count - (max_attempts - 4)`。

### 送達查詢

同樣分三步，呼叫 `queryStatus` 時不持有交易：

1. 短交易：領取 `status = 'SENT'` 且 `next_receipt_check_at <= :now` 的訊息，每批最多 50 則，把 `next_receipt_check_at` 改為 2 分鐘後作為領取期限。鎖定提示與發送佇列相同，索引改為 `idx_messages_receipt`。這裡分成「選出並鎖定」與「依主鍵更新」兩句，不可合併成單一 `UPDATE`：它會修改正在掃描的索引鍵，使 SQL Server 先鎖住所有到期的訊息，其他程序就領不到。依主鍵更新時必須使用 `FORCESEEK`：資料表小時，SQL Server 可能改為掃描叢集索引，去等待其他交易鎖住的列，兩個程序互等就會死結。提示要放在 CTE 內，直接寫在 `UPDATE` 的目標資料表會被 SQL Server 拒絕。程式當機時，期限一到就能再次領取，不需另外回收。
2. 交易外：呼叫供應商，單次逾時 5 秒。
3. 短交易：
   - 有結果：以 `id` 和 `status = 'SENT'` 為條件改為 `DELIVERED` 或 `UNDELIVERED`，寫入 `completed_at` 並清除 `next_receipt_check_at`。更新 0 筆代表已有最終結果，放棄這次的結果。不動額度。
   - 沒有結果或出錯：維持 `SENT`，排定下次查詢時間，滿 24 小時則設為 `NULL`。條件再加上 `next_receipt_check_at` 仍等於領取期限，避免過期的程序覆蓋新的排程。

比對領取期限時必須使用 `OUTPUT` 回傳的值：`Instant` 可到奈秒，存入 `datetimeoffset(6)` 會四捨五入到微秒，直接用 `Clock` 算出的值會比對不到。

查詢間隔見 [requirements.md](requirements.md#33-發送狀態與失敗重試)，由 `sent_at` 推算，不記錄次數。階段 7 之前送出的訊息沒有 `next_receipt_check_at`，由 `V7` 設為 `sent_at`，使其立即到期。部署時須先停止舊版程式，否則它在 `V7` 之後送出的訊息不會被查詢。

### 批次

建立批次在同一個交易內依序寫入批次、訊息、額度帳戶與明細。`IDENTITY` 主鍵使 Hibernate 只能逐筆寫入，因此訊息改用多列 `INSERT`，每段 200 筆。

取消批次先更新 `message_batches.cancelled_at` 以鎖定批次，讓同時取消的請求依序執行，再以單一條件式更新取消 `PENDING` 與 `RETRY_WAIT` 的訊息，只退還 `OUTPUT` 實際回傳的訊息。與背景領取、單則取消同時發生時，每則只有一方成功。更新時以 `INDEX(uq_messages_batch_phone)` 只讀取該批次的訊息，避免掃描整張表去等待其他訊息的鎖。

## 額度

| 類型 | available | reserved | 時機 |
|---|---|---|---|
| `TOP_UP` | +n | | 管理員加值 |
| `RESERVE` | −n | +n | 建立或手動重試 |
| `CAPTURE` | | −n | 供應商接受 |
| `RELEASE` | +n | −n | 失敗或取消 |

預扣用單一條件式更新，避免先查再扣的競爭問題：

```sql
UPDATE quota_accounts
SET available = available - :n, reserved = reserved + :n, updated_at = SYSUTCDATETIME()
WHERE organization_id = :orgId AND available >= :n;
```

更新 0 筆即為額度不足。批次只更新帳戶一次，再為每則訊息各寫一筆明細。明細以 JDBC batch 送出單列 `INSERT`，每段 200 筆，不可改成多列 `VALUES`：SQL Server 檢查 `message_id` 外鍵時可能改為掃描整張 `messages`，等待其他交易鎖定的訊息，而那些交易正在等同一個額度帳戶，造成死結。

帳戶在第一次加值時建立。加值會先鎖定帳戶（`UPDLOCK, HOLDLOCK`）再檢查 `idempotency_key`，因此同一企業的加值依序執行，同時重送也只入帳一次。

`quota_transactions` 在階段 3 建立，當時還沒有 `messages`，所以 `message_id` 的外鍵由階段 4 的 migration 補上。同理，`messages.batch_id` 的外鍵由階段 6 補上。

恆等式（可作為測試）：

- `available = ΣTOP_UP − ΣRESERVE + ΣRELEASE`
- `reserved = ΣRESERVE − ΣCAPTURE − ΣRELEASE`

## 會員

規則見 [requirements.md](requirements.md#36-會員與登入)。

- 密碼雜湊很慢，要在開啟交易之前計算，避免占用資料庫連線。
- 註冊在同一個交易內依序寫入 `organizations` 與 `members`。同時以相同 email 註冊時，由 `uq_members_email` 擋下後到的請求並轉成 `DUPLICATE_EMAIL`，不留下沒有會員的企業。
- `token_version` 以 `token_version = token_version + 1` 更新，不可先讀再寫。
- 登入失敗以單一條件式更新累計次數，不可先讀再寫，否則同時嘗試多個密碼時會少算。鎖定期滿後從 1 重新計算；更新 0 筆代表已鎖定：

   ```sql
   UPDATE members
   SET failed_login_count = CASE WHEN locked_until IS NULL THEN failed_login_count + 1 ELSE 1 END,
       locked_until = CASE WHEN locked_until IS NULL AND failed_login_count + 1 >= 5
                           THEN :lockUntil END
   WHERE id = :id AND (locked_until IS NULL OR locked_until <= :now);
   ```

- 密碼正確時，以 `status = 'ACTIVE'`、`token_version` 等於先前讀到的值、且不在鎖定期間為條件，把次數歸零並清除 `locked_until`。更新 0 筆就視為登入失敗，不簽發 token。
- 登入流程不可包在同一個交易內：失敗次數必須先提交，才能拋出 `INVALID_CREDENTIALS`，否則會隨例外復原。
- 修改自己的密碼時，以 `status = 'ACTIVE'` 與比對時讀到的 `token_version` 為條件更新，避免覆蓋 `ADMIN` 同時進行的重設密碼或停用。
- 修改會員的交易只更新 `members`，不可同時更新訊息或額度：寫入訊息與明細時會檢查 `created_by` 外鍵，可能等待被鎖定的會員，混在同一個交易就可能死結。

`ADMIN` 修改、停用、啟用會員或重設密碼時，要防止兩位 `ADMIN` 同時停用或降級對方，使企業沒有 `ADMIN`：

1. 鎖定企業，讓同一企業的會員管理依序執行。`UPDLOCK` 不會擋住其他交易檢查企業的外鍵。

   ```sql
   SELECT id FROM organizations WITH (UPDLOCK, ROWLOCK) WHERE id = :orgId;
   ```

2. 取得鎖之後，重新讀取操作者。若已不是 `ACTIVE` 的 `ADMIN`，回 `FORBIDDEN`。不可使用取得鎖之前讀到的資料。
3. 更新目標會員。目標不可是操作者自己（姓名除外），所以操作者一定仍是 `ADMIN`，不必另外計算人數。

### 補上 `created_by` 外鍵

`templates`、`message_batches`、`messages`、`quota_transactions` 的 `created_by` 都參照 `members(id)`；`quota_transactions` 由背景程序寫入時仍為 `NULL`。

階段 9 之前的本機資料是由假使用者（ID 為 1）建立，沒有對應的會員，加上外鍵時會失敗。這些只是示範資料，因此不寫轉換程式，而是以 `docker compose down -v` 刪除本機資料庫後重建。不可用 `WITH NOCHECK` 略過既有資料。

新的外鍵會讓寫入時多檢查一次 `members`。訊息的多列 `INSERT` 要保留 `OPTION (LOOP JOIN)`，額度明細維持單列 `INSERT` 的 JDBC batch（見[額度](#額度)），避免改成掃描整張表。

## 其他決定

- **批次狀態不存欄位**，由訊息狀態統計得出，避免大量訊息同時更新同一列。
- **報表直接查 `messages`**，並 JOIN `templates` 取得名稱，變慢後再考慮每日彙總表。這是「跨功能只呼叫 Service」的唯一例外，只限 `report` 套件的查詢，不可寫入其他功能的資料表。
  - 由資料庫 `GROUP BY` 彙總，日期為 `CAST(SWITCHOFFSET(created_at, '+08:00') AS date)`。篩選則用換算成 UTC 的半開區間直接比較 `created_at`，才能使用 `idx_messages_org_created`。
  - `segments` 是 `int`，加總前先轉成 `bigint`；數量用 `COUNT_BIG`。
  - JOIN `templates` 時也要比對 `organization_id`。
