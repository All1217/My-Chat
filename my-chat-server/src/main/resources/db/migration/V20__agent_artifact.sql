-- Agent 证据全文库：保存每个动作步骤的完整观察，供 read_artifact / search_evidence 检索，
-- 取代「按字符 offset 手工翻页的 recall」这条路。
CREATE TABLE IF NOT EXISTS agent_artifact (
    id         VARCHAR(64) PRIMARY KEY,
    run_id     VARCHAR(64) NOT NULL,
    step_index INTEGER,
    kind       VARCHAR(32),
    content    TEXT        NOT NULL,
    tokens     INTEGER,
    metadata   JSONB,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_agent_artifact_run_step
    ON agent_artifact (run_id, step_index);
CREATE INDEX IF NOT EXISTS idx_agent_artifact_run_created
    ON agent_artifact (run_id, created_at);

COMMENT ON TABLE agent_artifact IS 'Agent 证据库：动作步骤观察的全文，支持按 id 分页读取与按 Run 关键词检索';
COMMENT ON COLUMN agent_artifact.id IS '证据 id：32 位无横线 UUID，read_artifact 的入参';
COMMENT ON COLUMN agent_artifact.run_id IS '所属 Agent Run id，检索时按 Run 隔离';
COMMENT ON COLUMN agent_artifact.step_index IS '产生该证据的动作步骤序号';
COMMENT ON COLUMN agent_artifact.kind IS '产生该证据的动作 id（如 search/retrieve_kb/general）';
COMMENT ON COLUMN agent_artifact.content IS '证据全文；TEXT 不截断，读取时按字符 offset/limit 分页';
COMMENT ON COLUMN agent_artifact.tokens IS '按 content.length()/3 估算的 token 数，仅用于检索结果排序提示';
COMMENT ON COLUMN agent_artifact.metadata IS '动作元数据（actionId/status 等），JSONB';
COMMENT ON COLUMN agent_artifact.created_at IS '写入时间';
