-- 复盘成长档案：每个会话保留最新一次成功评估的改进建议，按角色+模式注入后续会话。

CREATE TABLE IF NOT EXISTS roleplay_growth_archive (
    id VARCHAR(32) PRIMARY KEY,
    character_id VARCHAR(32) NOT NULL,
    session_id VARCHAR(32) NOT NULL,
    evaluation_id VARCHAR(32) NOT NULL,
    conversation_mode VARCHAR(16) NOT NULL DEFAULT 'STORY',
    overall_comment TEXT,
    improvements JSONB NOT NULL DEFAULT '[]'::jsonb,
    flags JSONB NOT NULL DEFAULT '[]'::jsonb,
    cleared BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE UNIQUE INDEX IF NOT EXISTS uk_rp_growth_session
    ON roleplay_growth_archive (session_id);
CREATE INDEX IF NOT EXISTS idx_rp_growth_character_mode
    ON roleplay_growth_archive (character_id, conversation_mode, cleared, created_at DESC);

COMMENT ON TABLE roleplay_growth_archive IS '角色复盘成长档案：每会话最新成功评估的改进建议，供下次同角色同模式会话内部提示';
COMMENT ON COLUMN roleplay_growth_archive.cleared IS 'true=用户已手动清除，不再注入/展示；新复盘成功会重新激活该会话档案';
