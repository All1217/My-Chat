-- 角色扮演会话级双模式：剧情演绎（STORY，需用户身份+开场白）与自由陪伴（COMPANION，无开场白/无身份）。

ALTER TABLE roleplay_session
    ADD COLUMN IF NOT EXISTS conversation_mode VARCHAR(16) NOT NULL DEFAULT 'STORY';
ALTER TABLE roleplay_session
    ADD COLUMN IF NOT EXISTS user_persona JSONB;

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'ck_rp_session_mode'
                     AND conrelid = 'roleplay_session'::regclass) THEN
        ALTER TABLE roleplay_session ADD CONSTRAINT ck_rp_session_mode
            CHECK (conversation_mode IN ('STORY', 'COMPANION'));
    END IF;
END $$;

COMMENT ON COLUMN roleplay_session.conversation_mode IS '会话模式：STORY=剧情演绎（场景+开场白+用户身份）；COMPANION=自由陪伴（无开场白/无身份）';
COMMENT ON COLUMN roleplay_session.user_persona IS '剧情模式用户身份快照 JSONB：name/identity/relationship/background/appearance；自由陪伴为空';
