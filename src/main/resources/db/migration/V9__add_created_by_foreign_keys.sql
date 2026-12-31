-- 階段 9 之前的本機資料由假使用者建立，沒有對應的會員，因此這裡會失敗。
-- 請依 README 重建本機資料庫，不可用 WITH NOCHECK 略過既有資料。
ALTER TABLE templates
    ADD CONSTRAINT fk_templates_created_by FOREIGN KEY (created_by) REFERENCES members(id);
ALTER TABLE message_batches
    ADD CONSTRAINT fk_batches_created_by FOREIGN KEY (created_by) REFERENCES members(id);
ALTER TABLE messages
    ADD CONSTRAINT fk_messages_created_by FOREIGN KEY (created_by) REFERENCES members(id);
-- 背景程序寫入的明細仍為 NULL
ALTER TABLE quota_transactions
    ADD CONSTRAINT fk_quota_tx_created_by FOREIGN KEY (created_by) REFERENCES members(id);
