-- 角色扮演：目录/整本资料一键生成（工作区导入 + 节点 Checkpoint）。
-- 只新增表，不改 V1–V38；旧创作工作台 R3 表与接口保持不变。

CREATE TABLE IF NOT EXISTS roleplay_workspace_import
(
    id                  VARCHAR(64) NOT NULL PRIMARY KEY,
    status              VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    job_id              VARCHAR(64),
    source_path         TEXT        NOT NULL,
    config_json         JSONB       NOT NULL DEFAULT '{}'::jsonb,
    manifest_json       JSONB,
    progress_json       JSONB,
    result_json         JSONB,
    saved_character_id  VARCHAR(64),
    saved_session_id    VARCHAR(64),
    error_message       TEXT,
    created_at          TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    finished_at         TIMESTAMP,
    updated_at          TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_rp_workspace_import_status
        CHECK (status IN ('PENDING', 'RUNNING', 'SUCCEEDED', 'FAILED')),
    CONSTRAINT ck_rp_workspace_config CHECK (jsonb_typeof(config_json) = 'object')
);
COMMENT ON TABLE roleplay_workspace_import IS '角色扮演：整本/目录一键生成导入任务（工作区扫描、LLM 分层生成、节点结果）';
COMMENT ON COLUMN roleplay_workspace_import.source_path IS '用户选择的服务端本地目录绝对路径（只读）';
COMMENT ON COLUMN roleplay_workspace_import.manifest_json IS 'W1 清单：选中集合/章节/文件/哈希/忽略组/统计（不存原文全文）';
COMMENT ON COLUMN roleplay_workspace_import.progress_json IS '阶段/步骤/章节与块进度/警告/覆盖率';
COMMENT ON COLUMN roleplay_workspace_import.result_json IS '生成草稿：卡/世界书/arcs/initialArc/selfCheck 等';
CREATE INDEX IF NOT EXISTS idx_rp_workspace_import_created
    ON roleplay_workspace_import (created_at DESC);
CREATE INDEX IF NOT EXISTS idx_rp_workspace_import_status
    ON roleplay_workspace_import (status);

CREATE TABLE IF NOT EXISTS roleplay_workspace_node
(
    id             VARCHAR(64)  NOT NULL PRIMARY KEY,
    import_id      VARCHAR(64)  NOT NULL REFERENCES roleplay_workspace_import (id) ON DELETE CASCADE,
    node_key       VARCHAR(160) NOT NULL,
    status         VARCHAR(16)  NOT NULL DEFAULT 'PENDING',
    prompt_version VARCHAR(32),
    input_hash     VARCHAR(64),
    artifact_json  JSONB,
    error_message  TEXT,
    attempts       INTEGER      NOT NULL DEFAULT 0,
    started_at     TIMESTAMP,
    finished_at    TIMESTAMP,
    updated_at     TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_rp_workspace_node_status
        CHECK (status IN ('PENDING', 'RUNNING', 'SUCCEEDED', 'FAILED', 'SKIPPED')),
    CONSTRAINT uq_rp_workspace_node UNIQUE (import_id, node_key)
);
COMMENT ON TABLE roleplay_workspace_node IS '角色扮演：工作区导入节点 Checkpoint/Artifact（Map/Reduce/Review）';
COMMENT ON COLUMN roleplay_workspace_node.node_key IS '节点键：map:{arc}:{chapter}:{chunk} / reduce:card / reduce:lorebook / review';
COMMENT ON COLUMN roleplay_workspace_node.artifact_json IS '节点结构化产物（输入 hash 与 prompt 版本一致时可直接复用）';
CREATE INDEX IF NOT EXISTS idx_rp_workspace_node_import
    ON roleplay_workspace_node (import_id, status);
