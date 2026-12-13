-- 元认知自治（方案 C v2）：运行期自评、待办账本、交付前反思、版本化权重。
-- 只新增表，不改任何既有表；时间列统一用 TIMESTAMP（见 V22：实体是 LocalDateTime）。

-- 1) 元认知主账：与 agent_run 一对一，记录停的结论、预算伸缩与降级。
CREATE TABLE IF NOT EXISTS agent_meta_run (
    id                     VARCHAR(64) PRIMARY KEY REFERENCES agent_run(id) ON DELETE CASCADE,
    scenario               VARCHAR(64) NOT NULL,
    profile_version        VARCHAR(64) NOT NULL,
    meta_mode              VARCHAR(16) NOT NULL,
    policy_id              VARCHAR(64),
    envelope_floor         INTEGER NOT NULL,
    envelope_ceiling       INTEGER NOT NULL,
    envelope_used          INTEGER NOT NULL DEFAULT 0,
    budget_extensions      INTEGER NOT NULL DEFAULT 0,
    meta_calls             INTEGER NOT NULL DEFAULT 0,
    reflection_rounds      INTEGER NOT NULL DEFAULT 0,
    reflection_vetoes      INTEGER NOT NULL DEFAULT 0,
    plan_version           INTEGER NOT NULL DEFAULT 0,
    stop_reason            VARCHAR(32),
    stop_score             NUMERIC(4,3),
    confidence_raw         NUMERIC(4,3),
    confidence_calibrated  NUMERIC(4,3),
    calibration_bucket     SMALLINT,
    meta_degraded          BOOLEAN NOT NULL DEFAULT FALSE,
    manual_review_required BOOLEAN NOT NULL DEFAULT FALSE,
    delivered              BOOLEAN NOT NULL DEFAULT FALSE,
    created_at             TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at             TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_agent_meta_run_mode CHECK (meta_mode IN ('OFF', 'SHADOW', 'ACTIVE')),
    CONSTRAINT ck_agent_meta_run_stop CHECK (stop_reason IS NULL OR stop_reason IN
        ('MODEL_FINISH', 'MODEL_CUT', 'EVAL_VETO_EXHAUSTED', 'BUDGET_FORCED',
         'CODE_HARD_STOP', 'META_DEGRADED', 'EVIDENCE_REJECTED')),
    CONSTRAINT ck_agent_meta_run_scores CHECK (
        (stop_score IS NULL OR stop_score BETWEEN 0 AND 1)
        AND (confidence_raw IS NULL OR confidence_raw BETWEEN 0 AND 1)
        AND (confidence_calibrated IS NULL OR confidence_calibrated BETWEEN 0 AND 1)
        AND envelope_ceiling >= envelope_floor
        AND envelope_used >= 0)
);

COMMENT ON TABLE agent_meta_run IS '元认知主账：停的结论、预算伸缩、降级与人工复核标记';

-- 2) 每次评分快照：features 是可复核事实，blocking_gaps 是模型给出的结构化缺口。
CREATE TABLE IF NOT EXISTS agent_meta_assessment (
    id                VARCHAR(64) PRIMARY KEY,
    run_id            VARCHAR(64) NOT NULL REFERENCES agent_run(id) ON DELETE CASCADE,
    step_index        INTEGER NOT NULL,
    source            VARCHAR(16) NOT NULL,
    mode              VARCHAR(16),
    stop_score        NUMERIC(4,3),
    confidence        NUMERIC(4,3),
    evidence_coverage NUMERIC(4,3),
    plan_completion   NUMERIC(4,3),
    features          JSONB NOT NULL DEFAULT '{}'::jsonb,
    blocking_gaps     JSONB NOT NULL DEFAULT '[]'::jsonb,
    model_name        VARCHAR(128),
    prompt_tokens     INTEGER NOT NULL DEFAULT 0,
    completion_tokens INTEGER NOT NULL DEFAULT 0,
    elapsed_ms        BIGINT NOT NULL DEFAULT 0,
    created_at        TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_agent_meta_assessment_source CHECK (source IN ('DETERMINISTIC', 'MODEL', 'FUSED')),
    CONSTRAINT ck_agent_meta_assessment_metrics CHECK (
        step_index >= 1 AND elapsed_ms >= 0
        AND prompt_tokens >= 0 AND completion_tokens >= 0)
);

COMMENT ON TABLE agent_meta_assessment IS '元认知评分快照：确定性特征 + 模型离散自评的融合结果';
CREATE INDEX IF NOT EXISTS idx_agent_meta_assessment_run_step
    ON agent_meta_assessment (run_id, step_index);

-- 3) 待办账本：带验收标准、可版本化对照；SELF_CHECK 项由代码追加。
CREATE TABLE IF NOT EXISTS agent_plan_item (
    id            VARCHAR(64) PRIMARY KEY,
    run_id        VARCHAR(64) NOT NULL REFERENCES agent_run(id) ON DELETE CASCADE,
    plan_version  INTEGER NOT NULL DEFAULT 1,
    item_no       INTEGER NOT NULL,
    title         VARCHAR(300) NOT NULL,
    acceptance    TEXT NOT NULL DEFAULT '',
    action_id     VARCHAR(128),
    no_tool       BOOLEAN NOT NULL DEFAULT FALSE,
    status        VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    verdict       VARCHAR(16),
    verdict_by    VARCHAR(16),
    evidence_ids  JSONB NOT NULL DEFAULT '[]'::jsonb,
    superseded_by INTEGER,
    updated_step  INTEGER NOT NULL DEFAULT 0,
    created_at    TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_agent_plan_item UNIQUE (run_id, plan_version, item_no),
    CONSTRAINT ck_agent_plan_item_status CHECK (status IN ('PENDING', 'RUNNING', 'DONE', 'DROPPED')),
    CONSTRAINT ck_agent_plan_item_verdict CHECK (verdict IS NULL OR verdict IN ('PASS', 'FAIL', 'UNKNOWN')),
    CONSTRAINT ck_agent_plan_item_verdict_by CHECK (verdict_by IS NULL OR verdict_by IN ('RULE', 'MODEL')),
    CONSTRAINT ck_agent_plan_item_no_tool CHECK (no_tool OR action_id IS NOT NULL)
);

COMMENT ON TABLE agent_plan_item IS '可更新待办账本：plan_version 支持重规划后新旧版本对照';
CREATE INDEX IF NOT EXISTS idx_agent_plan_item_run_version
    ON agent_plan_item (run_id, plan_version, item_no);

-- 4) 交付前反思：每轮一行，谁否的可归因（RULE / MODEL / HUMAN）。
CREATE TABLE IF NOT EXISTS agent_reflection (
    id           VARCHAR(64) PRIMARY KEY,
    run_id       VARCHAR(64) NOT NULL REFERENCES agent_run(id) ON DELETE CASCADE,
    plan_version INTEGER NOT NULL DEFAULT 1,
    round        INTEGER NOT NULL,
    trigger      VARCHAR(32) NOT NULL,
    subject_kind VARCHAR(24) NOT NULL,
    verdict      VARCHAR(16) NOT NULL,
    decided_by   VARCHAR(16) NOT NULL,
    findings     JSONB NOT NULL DEFAULT '[]'::jsonb,
    veto_used    BOOLEAN NOT NULL DEFAULT FALSE,
    elapsed_ms   BIGINT NOT NULL DEFAULT 0,
    created_at   TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_agent_reflection UNIQUE (run_id, round),
    CONSTRAINT ck_agent_reflection_verdict CHECK (verdict IN ('PASS', 'REVISE', 'BLOCK')),
    CONSTRAINT ck_agent_reflection_by CHECK (decided_by IN ('RULE', 'MODEL', 'HUMAN')),
    CONSTRAINT ck_agent_reflection_subject CHECK
        (subject_kind IN ('TEXT_ANSWER', 'BATCH_ARTIFACT', 'WRITE_RECEIPT')),
    CONSTRAINT ck_agent_reflection_round CHECK (round >= 1)
);

COMMENT ON TABLE agent_reflection IS '交付前反思结论：verdict 与 decided_by 支持按轮归因';

-- 5) 版本化权重配置：只有 ACTIVE 生效，改成 REVOKED 即热回退。
CREATE TABLE IF NOT EXISTS agent_meta_policy (
    id          VARCHAR(64) PRIMARY KEY,
    scenario    VARCHAR(64) NOT NULL,
    version     INTEGER NOT NULL,
    status      VARCHAR(16) NOT NULL DEFAULT 'DRAFT',
    weights     JSONB NOT NULL DEFAULT '{}'::jsonb,
    thresholds  JSONB NOT NULL DEFAULT '{}'::jsonb,
    calibration JSONB NOT NULL DEFAULT '{}'::jsonb,
    promoted_by VARCHAR(64),
    promoted_at TIMESTAMP,
    created_at  TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_agent_meta_policy_version UNIQUE (scenario, version),
    CONSTRAINT ck_agent_meta_policy_status CHECK (status IN ('DRAFT', 'SHADOW', 'ACTIVE', 'REVOKED'))
);

COMMENT ON TABLE agent_meta_policy IS '版本化停止评分权重与阈值；ACTIVE 由人工或 SeedRunner 写入';
CREATE UNIQUE INDEX IF NOT EXISTS uq_agent_meta_policy_active
    ON agent_meta_policy (scenario) WHERE status = 'ACTIVE';
