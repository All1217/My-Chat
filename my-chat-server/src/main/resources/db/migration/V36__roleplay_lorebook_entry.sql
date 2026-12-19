-- 角色扮演世界书条目：独立于知识库资料，关键词触发、按优先级/位置注入。
-- 只新增表，不改 V1–V35。

CREATE TABLE IF NOT EXISTS roleplay_lorebook_entry
(
    id           VARCHAR(64) NOT NULL PRIMARY KEY,
    character_id VARCHAR(64) NOT NULL REFERENCES roleplay_character (id) ON DELETE CASCADE,
    keys         JSONB       NOT NULL DEFAULT '[]'::jsonb,
    content      TEXT        NOT NULL,
    priority     INTEGER     NOT NULL DEFAULT 100,
    position     VARCHAR(16) NOT NULL DEFAULT 'AFTER_ROLE',
    enabled      BOOLEAN     NOT NULL DEFAULT TRUE,
    created_at   TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at   TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_rp_lore_position CHECK (position IN ('BEFORE_ROLE', 'AFTER_ROLE')),
    CONSTRAINT ck_rp_lore_priority CHECK (priority BETWEEN 0 AND 1000),
    CONSTRAINT ck_rp_lore_keys CHECK (jsonb_typeof(keys) = 'array' AND jsonb_array_length(keys) > 0)
);
COMMENT ON TABLE roleplay_lorebook_entry IS '角色扮演：世界书条目（关键词触发，独立于知识库长文档）';
COMMENT ON COLUMN roleplay_lorebook_entry.keys IS '触发关键词数组，任一命中即触发';
COMMENT ON COLUMN roleplay_lorebook_entry.priority IS '优先级，越大越先；最多注入 4 条/3000 字';
COMMENT ON COLUMN roleplay_lorebook_entry.position IS '注入位置：BEFORE_ROLE 角色前 / AFTER_ROLE 角色后';
CREATE INDEX IF NOT EXISTS idx_rp_lorebook_character
    ON roleplay_lorebook_entry (character_id, enabled, priority DESC, id);
