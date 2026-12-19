-- 角色扮演知识库绑定：角色级 1:N，会话级可覆盖。
-- 只新增表，不改 V1–V34；kb_id 外键随知识库删除级联清理。

CREATE TABLE IF NOT EXISTS roleplay_knowledge_binding
(
    id         VARCHAR(64) NOT NULL PRIMARY KEY,
    owner_type VARCHAR(16) NOT NULL,
    owner_id   VARCHAR(64) NOT NULL,
    kb_id      VARCHAR(64) NOT NULL REFERENCES knowledge_base (id) ON DELETE CASCADE,
    priority   INTEGER     NOT NULL DEFAULT 100,
    enabled    BOOLEAN     NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_rp_kb_owner_type CHECK (owner_type IN ('CHARACTER', 'SESSION')),
    CONSTRAINT ck_rp_kb_priority CHECK (priority BETWEEN 1 AND 999),
    CONSTRAINT uq_rp_kb_binding UNIQUE (owner_type, owner_id, kb_id)
);
COMMENT ON TABLE roleplay_knowledge_binding IS '角色扮演：角色/会话与知识库的绑定，priority 越小越先，会话绑定非空时覆盖角色绑定';
COMMENT ON COLUMN roleplay_knowledge_binding.owner_type IS '归属类型：CHARACTER 角色 / SESSION 会话';
COMMENT ON COLUMN roleplay_knowledge_binding.owner_id IS '归属 ID：character_id 或 roleplay_session.id';
COMMENT ON COLUMN roleplay_knowledge_binding.kb_id IS '知识库 ID（逻辑业务外键，删除知识库级联清理绑定）';
CREATE INDEX IF NOT EXISTS idx_rp_kb_binding_owner
    ON roleplay_knowledge_binding (owner_type, owner_id, priority, id);
