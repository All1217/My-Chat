-- 角色主动结束对话（自然离场/边界退出）与只读历史锁定。

ALTER TABLE roleplay_session
    ADD COLUMN IF NOT EXISTS ended_by VARCHAR(16);
ALTER TABLE roleplay_session
    ADD COLUMN IF NOT EXISTS end_reason VARCHAR(32);
ALTER TABLE roleplay_session
    ADD COLUMN IF NOT EXISTS end_summary TEXT;

COMMENT ON COLUMN roleplay_session.ended_by IS '结束方：USER=用户手动结束/生成复盘；CHARACTER=角色主动结束；NULL=旧数据/未结束';
COMMENT ON COLUMN roleplay_session.end_reason IS '结束原因：USER_MANUAL / NATURAL_EXIT（自然离场）/ BOUNDARY_EXIT（边界退出）';
COMMENT ON COLUMN roleplay_session.end_summary IS '角色主动结束时给用户看的简短摘要';
