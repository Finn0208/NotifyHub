-- 階段 7 之前送出的訊息沒有排定送達查詢。設為送出時間使其立即到期：
-- 未滿 24 小時的接續一般排程，已滿的只查詢一次就停止。
-- 之後 SENT 且為 NULL 代表已停止查詢，因此只在這裡補一次，不在領取時處理 NULL。
UPDATE messages
SET next_receipt_check_at = sent_at
WHERE status = 'SENT' AND next_receipt_check_at IS NULL AND sent_at IS NOT NULL;
