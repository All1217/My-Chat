-- 统一评估台账（追加式）：运行质量/确定性/业务/RAG/离线评估结论。
-- 业务表仍是 fact source，本表由 recorder / projector 幂等写入；人工复核只写 human_* 列，不覆盖机评字段。

CREATE TABLE IF NOT EXISTS agent_eval_assessment (
    id                       VARCHAR(64) PRIMARY KEY,
    definition_id            VARCHAR(96) NOT NULL REFERENCES agent_eval_definition(id),
    family                   VARCHAR(24) NOT NULL,
    scenario                 VARCHAR(64),
    subject_type             VARCHAR(24) NOT NULL,
    subject_id               VARCHAR(128) NOT NULL,
    run_id                   VARCHAR(64),
    business_ref             VARCHAR(128),
    eval_kind                VARCHAR(24) NOT NULL,
    trigger_type             VARCHAR(24) NOT NULL,
    evaluator_type           VARCHAR(16) NOT NULL,
    evaluator_model          VARCHAR(128),
    rubric_version           VARCHAR(48),
    prompt_hash              VARCHAR(64),
    temperature              NUMERIC(4, 2),
    verdict                  VARCHAR(16) NOT NULL,
    score                    NUMERIC(10, 4),
    normalized_score         NUMERIC(6, 2),
    dimensions               JSONB NOT NULL DEFAULT '[]'::jsonb,
    evidence                 JSONB NOT NULL DEFAULT '[]'::jsonb,
    flags                    JSONB NOT NULL DEFAULT '[]'::jsonb,
    attributes               JSONB NOT NULL DEFAULT '{}'::jsonb,
    confidence               NUMERIC(4, 3),
    manual_review_required   BOOLEAN NOT NULL DEFAULT FALSE,
    review_status            VARCHAR(16) NOT NULL DEFAULT 'NONE',
    human_verdict            VARCHAR(16),
    human_score              NUMERIC(10, 4),
    human_note               TEXT,
    reviewed_by              VARCHAR(64),
    reviewed_at              TIMESTAMP,
    sample_reason            VARCHAR(64),
    skip_reason              VARCHAR(255),
    incident_id              VARCHAR(64),
    tokens                   INT NOT NULL DEFAULT 0,
    elapsed_ms               BIGINT NOT NULL DEFAULT 0,
    error_message            VARCHAR(1000),
    source_type              VARCHAR(32) NOT NULL,
    source_id                VARCHAR(128) NOT NULL,
    occurred_at              TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_at               TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    finished_at              TIMESTAMP,
    CONSTRAINT uq_agent_eval_assessment_source
        UNIQUE (definition_id, subject_type, subject_id, source_type, source_id)
);

CREATE INDEX IF NOT EXISTS idx_agent_eval_assessment_scenario
    ON agent_eval_assessment (scenario, occurred_at DESC);
CREATE INDEX IF NOT EXISTS idx_agent_eval_assessment_run
    ON agent_eval_assessment (run_id);
CREATE INDEX IF NOT EXISTS idx_agent_eval_assessment_subject
    ON agent_eval_assessment (subject_type, subject_id, occurred_at DESC);
CREATE INDEX IF NOT EXISTS idx_agent_eval_assessment_review
    ON agent_eval_assessment (review_status, occurred_at);

COMMENT ON TABLE agent_eval_assessment IS '统一评估结论台账：自动/确定性/业务/RAG/离线 + 人工复核列';
COMMENT ON COLUMN agent_eval_assessment.verdict IS 'PASS | WARN | FAIL | INFO | SKIPPED | UNKNOWN';
COMMENT ON COLUMN agent_eval_assessment.review_status IS 'NONE | PENDING | DONE';
COMMENT ON COLUMN agent_eval_assessment.source_type IS 'RUN | ROLEPLAY_EVALUATION | PAPER_STAGE | PAPER_REPLAY_VARIANT | PAPER_EVALUATOR_RUN | RAG_EVAL_RUN | OFFLINE_REPORT | ANCHOR_BATCH';
