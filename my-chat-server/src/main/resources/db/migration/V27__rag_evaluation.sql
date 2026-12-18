-- RAG 检索评估：评估用例 / 评估运行 / 单题结果。
-- 只新增表，不改 V1–V26；时间列按 V22 口径使用 TIMESTAMP。
-- 生成侧指标字段仅预留，本期不计算。

CREATE TABLE IF NOT EXISTS rag_eval_case
(
    id                  VARCHAR(64) PRIMARY KEY,
    kb_id               VARCHAR(64) NOT NULL REFERENCES knowledge_base (id) ON DELETE CASCADE,
    query               TEXT        NOT NULL,
    ground_truth_answer TEXT,
    expected_chunks     JSONB       NOT NULL DEFAULT '[]'::jsonb,
    created_at          TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_rag_eval_case_query CHECK (char_length(btrim(query)) > 0)
);
COMMENT ON TABLE rag_eval_case IS 'RAG 评估：Golden Set 用例（问题/标准答案/期望命中 chunk 快照）';
COMMENT ON COLUMN rag_eval_case.expected_chunks IS '期望命中的 chunk 列表 JSONB：[{chunkId,documentId,filename,position}]';
CREATE INDEX IF NOT EXISTS idx_rag_eval_case_kb ON rag_eval_case (kb_id, created_at);

CREATE TABLE IF NOT EXISTS rag_eval_run
(
    id                   VARCHAR(64) PRIMARY KEY,
    kb_id                VARCHAR(64) NOT NULL REFERENCES knowledge_base (id) ON DELETE CASCADE,
    job_id               VARCHAR(64),
    status               VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    strategy_id          VARCHAR(32) NOT NULL DEFAULT 'vector',
    top_k                INTEGER     NOT NULL,
    similarity_threshold DOUBLE PRECISION NOT NULL,
    metric_version       VARCHAR(32) NOT NULL DEFAULT 'rag-eval-v1',
    config_snapshot      JSONB       NOT NULL DEFAULT '{}'::jsonb,
    case_count           INTEGER     NOT NULL DEFAULT 0,
    recall_at_k          DOUBLE PRECISION,
    precision_at_k       DOUBLE PRECISION,
    mrr                  DOUBLE PRECISION,
    ndcg_at_k            DOUBLE PRECISION,
    faithfulness         DOUBLE PRECISION,
    answer_relevancy     DOUBLE PRECISION,
    context_relevancy    DOUBLE PRECISION,
    context_recall       DOUBLE PRECISION,
    error_message        TEXT,
    created_at           TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    started_at           TIMESTAMP,
    finished_at          TIMESTAMP,
    updated_at           TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_rag_eval_run_status CHECK (status IN ('PENDING', 'RUNNING', 'SUCCEEDED', 'FAILED')),
    CONSTRAINT ck_rag_eval_run_top_k CHECK (top_k BETWEEN 1 AND 20),
    CONSTRAINT ck_rag_eval_run_threshold CHECK (similarity_threshold >= 0 AND similarity_threshold <= 1)
);
COMMENT ON TABLE rag_eval_run IS 'RAG 评估：离线检索评估运行（配置快照/汇总指标；生成侧字段仅预留）';
COMMENT ON COLUMN rag_eval_run.config_snapshot IS '运行参数快照：kbId/kbName/topK/similarityThreshold/strategyId/scope/metricVersion/caseCount';
CREATE INDEX IF NOT EXISTS idx_rag_eval_run_kb ON rag_eval_run (kb_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_rag_eval_run_job ON rag_eval_run (job_id);

CREATE TABLE IF NOT EXISTS rag_eval_case_result
(
    id                VARCHAR(64) PRIMARY KEY,
    run_id            VARCHAR(64) NOT NULL REFERENCES rag_eval_run (id) ON DELETE CASCADE,
    case_id           VARCHAR(64),
    sequence_no       INTEGER     NOT NULL DEFAULT 0,
    query             TEXT        NOT NULL,
    ground_truth_answer TEXT,
    expected_chunks   JSONB       NOT NULL DEFAULT '[]'::jsonb,
    hits              JSONB       NOT NULL DEFAULT '[]'::jsonb,
    hit_count         INTEGER     NOT NULL DEFAULT 0,
    matched_chunk_ids JSONB       NOT NULL DEFAULT '[]'::jsonb,
    missed_chunk_ids  JSONB       NOT NULL DEFAULT '[]'::jsonb,
    recall_at_k       DOUBLE PRECISION NOT NULL DEFAULT 0,
    precision_at_k    DOUBLE PRECISION NOT NULL DEFAULT 0,
    reciprocal_rank   DOUBLE PRECISION NOT NULL DEFAULT 0,
    ndcg_at_k         DOUBLE PRECISION NOT NULL DEFAULT 0,
    generation_scores JSONB       NOT NULL DEFAULT '{}'::jsonb,
    error_message     TEXT,
    created_at        TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP
);
COMMENT ON TABLE rag_eval_case_result IS 'RAG 评估：单题结果快照（题目/期望 chunk/hits/指标）';
COMMENT ON COLUMN rag_eval_case_result.hits IS '检索命中快照 JSONB（按 rank 顺序）';
COMMENT ON COLUMN rag_eval_case_result.generation_scores IS '生成侧评估预留 JSONB，本期为空对象';
CREATE INDEX IF NOT EXISTS idx_rag_eval_result_run ON rag_eval_case_result (run_id, sequence_no);
