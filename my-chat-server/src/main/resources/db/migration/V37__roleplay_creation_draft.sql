-- 角色扮演创作工作台草稿：上传资料 → 异步抽取角色卡 + 世界书条目 → 人工编辑后保存为角色。
-- 只新增表，不改 V1–V36。

CREATE TABLE IF NOT EXISTS roleplay_creation_draft
(
    id            VARCHAR(64) NOT NULL PRIMARY KEY,
    status        VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    job_id        VARCHAR(64),
    source_files  JSONB       NOT NULL DEFAULT '[]'::jsonb,
    draft_json    JSONB,
    error_message TEXT,
    created_at    TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    finished_at   TIMESTAMP,
    updated_at    TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_rp_creation_status CHECK (status IN ('PENDING', 'RUNNING', 'SUCCEEDED', 'FAILED')),
    CONSTRAINT ck_rp_creation_source_files CHECK (jsonb_typeof(source_files) = 'array')
);
COMMENT ON TABLE roleplay_creation_draft IS '角色扮演：创作工作台草稿（异步抽取角色卡/世界书）';
COMMENT ON COLUMN roleplay_creation_draft.source_files IS '上传资料文件名数组（临时文件在抽取结束后清理）';
COMMENT ON COLUMN roleplay_creation_draft.draft_json IS '抽取出的 RoleplayCreationPayload JSON';
CREATE INDEX IF NOT EXISTS idx_rp_creation_created
    ON roleplay_creation_draft (created_at DESC);
