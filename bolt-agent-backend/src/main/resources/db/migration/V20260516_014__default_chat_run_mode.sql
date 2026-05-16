-- ChatRun mode 保持 NOT NULL，数据库默认值只作为应用层归一化之后的最后保险。
ALTER TABLE agent_chat_run
    ALTER COLUMN mode SET DEFAULT 'build';

UPDATE agent_chat_run
SET mode = 'build'
WHERE mode IS NULL;
