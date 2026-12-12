-- 主聊天输入框上方上下文用量 + 手动压缩快照。
ALTER TABLE chat_sessions
    ADD COLUMN IF NOT EXISTS context_usage TEXT;

COMMENT ON COLUMN chat_sessions.context_usage IS '最近一轮上下文用量快照 JSON（总量/窗口/四类拆分/压缩状态）';

-- 压缩快照：记录被压缩边界与摘要事件 id，供撤销时删除 synthetic 事件恢复原视图。
CREATE TABLE IF NOT EXISTS chat_compaction_snapshot
(
    id                VARCHAR(64)  NOT NULL PRIMARY KEY,
    conversation_id   VARCHAR(255) NOT NULL,
    compaction_id     VARCHAR(255) NOT NULL,
    covered_event_ids TEXT         NOT NULL,
    summary_event_ids TEXT         NOT NULL,
    tokens_saved      INT          NOT NULL DEFAULT 0,
    created_at        TIMESTAMP    NOT NULL DEFAULT NOW(),
    undone            BOOLEAN      NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_chat_compaction_snapshot_conversation
    ON chat_compaction_snapshot (conversation_id, created_at DESC);

COMMENT ON TABLE chat_compaction_snapshot IS '手动压缩快照：撤销时按事件 id 删除压缩边界/摘要事件';
