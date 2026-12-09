-- Agent Run 运行工作记忆：目标/事实/假设/废弃/产物；完整正文仍在 agent_run_step。
CREATE TABLE IF NOT EXISTS agent_run_memory (
    id             VARCHAR(64) PRIMARY KEY,
    run_id         VARCHAR(64) NOT NULL REFERENCES agent_run(id) ON DELETE CASCADE,
    kind           VARCHAR(24) NOT NULL,
    mem_key        VARCHAR(200) NOT NULL,
    step_index     INTEGER NOT NULL,
    status         VARCHAR(24) NOT NULL,
    text           TEXT NOT NULL,
    detail         JSONB NOT NULL DEFAULT '{}'::jsonb,
    original_chars INTEGER NOT NULL DEFAULT 0,
    created_at     TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at     TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_agent_run_memory_key UNIQUE (run_id, kind, mem_key),
    CONSTRAINT ck_agent_run_memory_kind CHECK (kind IN
        ('GOAL', 'FACT', 'HYPOTHESIS', 'DISCARDED', 'ARTIFACT')),
    CONSTRAINT ck_agent_run_memory_status CHECK (status IN
        ('ACTIVE', 'SUPERSEDED', 'REFUTED', 'DUPLICATE')),
    CONSTRAINT ck_agent_run_memory_text CHECK (length(text) <= 2048)
);

CREATE INDEX IF NOT EXISTS idx_agent_run_memory_run_step
    ON agent_run_memory (run_id, step_index);
CREATE INDEX IF NOT EXISTS idx_agent_run_memory_kind
    ON agent_run_memory (run_id, kind, status);

COMMENT ON TABLE agent_run_memory IS
    'Agent Run 运行工作记忆；text 是给 Planner 的短文本，完整正文仍在 agent_run_step.output_summary';
COMMENT ON COLUMN agent_run_memory.mem_key IS
    '稳定身份键：冲突即覆盖，实现幂等重放';
