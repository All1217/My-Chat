-- 评估定义（口径/版本）与失败事故台账；为 agent_run 补 elapsed_ms / attempt_no。
-- 只加不改：不修改既有列与既有迁移。

CREATE TABLE IF NOT EXISTS agent_eval_definition (
    id              VARCHAR(96) PRIMARY KEY,
    family          VARCHAR(24) NOT NULL,
    definition_key  VARCHAR(64) NOT NULL,
    version         VARCHAR(24) NOT NULL,
    scenario_scope  JSONB NOT NULL DEFAULT '[]'::jsonb,
    metric_schema   JSONB NOT NULL DEFAULT '[]'::jsonb,
    rubric          JSONB NOT NULL DEFAULT '{}'::jsonb,
    status          VARCHAR(16) NOT NULL DEFAULT 'DRAFT',
    activated_at    TIMESTAMP,
    created_at      TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_agent_eval_definition UNIQUE (definition_key, version)
);

COMMENT ON TABLE agent_eval_definition IS 'Agent 评估口径定义：评估族/对象范围/指标刻度/阈值/rubric 版本';
COMMENT ON COLUMN agent_eval_definition.status IS 'DRAFT | ACTIVE | RETIRED';
COMMENT ON COLUMN agent_eval_definition.activated_at IS '口径激活时间；覆盖率分母起点';

CREATE TABLE IF NOT EXISTS agent_eval_incident (
    id                  VARCHAR(64) PRIMARY KEY,
    run_id              VARCHAR(64) NOT NULL,
    last_run_id         VARCHAR(64) NOT NULL,
    scenario            VARCHAR(64) NOT NULL,
    failure_code        VARCHAR(48),
    root_cause_code     VARCHAR(48) NOT NULL,
    root_cause_detail   VARCHAR(512),
    fingerprint         VARCHAR(160) NOT NULL,
    parent_incident_id  VARCHAR(64),
    occurrence_count    INT NOT NULL DEFAULT 1,
    evidence_step_id    VARCHAR(96),
    severity            VARCHAR(16) NOT NULL DEFAULT 'MEDIUM',
    status              VARCHAR(16) NOT NULL DEFAULT 'OPEN',
    case_ref            VARCHAR(255),
    fix_note            TEXT,
    verified_by         VARCHAR(64),
    verified_at         TIMESTAMP,
    first_seen_at       TIMESTAMP NOT NULL,
    last_seen_at        TIMESTAMP NOT NULL,
    closed_at           TIMESTAMP,
    created_at          TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_agent_eval_incident_open
    ON agent_eval_incident (fingerprint)
    WHERE status IN ('OPEN', 'TRIAGED', 'REPRODUCED', 'FIXED');
CREATE INDEX IF NOT EXISTS idx_agent_eval_incident_status
    ON agent_eval_incident (status, last_seen_at DESC);
CREATE INDEX IF NOT EXISTS idx_agent_eval_incident_run
    ON agent_eval_incident (run_id);

COMMENT ON TABLE agent_eval_incident IS '失败事故台账：同指纹合并、状态机跟踪、可转回归用例';
COMMENT ON COLUMN agent_eval_incident.status IS 'OPEN | TRIAGED | REPRODUCED | FIXED | VERIFIED | CLOSED | WONTFIX';

ALTER TABLE agent_run ADD COLUMN IF NOT EXISTS elapsed_ms BIGINT;
ALTER TABLE agent_run ADD COLUMN IF NOT EXISTS attempt_no SMALLINT NOT NULL DEFAULT 1;
