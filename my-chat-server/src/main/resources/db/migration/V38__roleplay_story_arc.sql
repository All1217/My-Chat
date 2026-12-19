-- 角色扮演篇章化知识边界：角色当前篇章、会话篇章、KB 绑定/世界书条目篇章。
-- 旧数据全部默认 ALL（通用），保持原行为；只新增 V38，不改 V1–V37。
-- arc 约定：'ALL' 表示通用；其余为 1–32 位字母/数字/下划线/连字符的自由短标识（Re0 用 chapter010 / chapter020）。

ALTER TABLE roleplay_character
    ADD COLUMN IF NOT EXISTS current_arc VARCHAR(32) NOT NULL DEFAULT 'ALL';
ALTER TABLE roleplay_session
    ADD COLUMN IF NOT EXISTS story_arc VARCHAR(32) NOT NULL DEFAULT 'ALL';
ALTER TABLE roleplay_knowledge_binding
    ADD COLUMN IF NOT EXISTS arc VARCHAR(32) NOT NULL DEFAULT 'ALL';
ALTER TABLE roleplay_lorebook_entry
    ADD COLUMN IF NOT EXISTS arc VARCHAR(32) NOT NULL DEFAULT 'ALL';

ALTER TABLE roleplay_character
    ADD CONSTRAINT ck_rp_character_current_arc
        CHECK (current_arc = 'ALL' OR current_arc ~ '^[A-Za-z0-9_-]{1,32}$');
ALTER TABLE roleplay_session
    ADD CONSTRAINT ck_rp_session_story_arc
        CHECK (story_arc = 'ALL' OR story_arc ~ '^[A-Za-z0-9_-]{1,32}$');
ALTER TABLE roleplay_knowledge_binding
    ADD CONSTRAINT ck_rp_kb_arc
        CHECK (arc = 'ALL' OR arc ~ '^[A-Za-z0-9_-]{1,32}$');
ALTER TABLE roleplay_lorebook_entry
    ADD CONSTRAINT ck_rp_lore_arc
        CHECK (arc = 'ALL' OR arc ~ '^[A-Za-z0-9_-]{1,32}$');

-- 同一角色/会话、同一知识库可在不同篇章各绑定一次；同篇章仍唯一
ALTER TABLE roleplay_knowledge_binding DROP CONSTRAINT IF EXISTS uq_rp_kb_binding;
ALTER TABLE roleplay_knowledge_binding
    ADD CONSTRAINT uq_rp_kb_binding UNIQUE (owner_type, owner_id, kb_id, arc);

CREATE INDEX IF NOT EXISTS idx_rp_kb_binding_owner_arc
    ON roleplay_knowledge_binding (owner_type, owner_id, arc, priority, id);
CREATE INDEX IF NOT EXISTS idx_rp_lorebook_character_arc
    ON roleplay_lorebook_entry (character_id, enabled, arc, priority DESC, id);

COMMENT ON COLUMN roleplay_character.current_arc IS '角色当前篇章；新会话创建时冻结为 session.story_arc；ALL=通用';
COMMENT ON COLUMN roleplay_session.story_arc IS '会话篇章；创建时取角色 current_arc，可在会话内覆盖；ALL=通用';
COMMENT ON COLUMN roleplay_knowledge_binding.arc IS '绑定生效篇章；ALL=所有篇章生效；其余仅匹配对应篇章';
COMMENT ON COLUMN roleplay_lorebook_entry.arc IS '条目生效篇章；ALL=所有篇章触发生效；其余仅匹配对应篇章';
