-- RAG 精排（Rerank）配置与评估快照/回退记录；仅追加列与约束。

ALTER TABLE knowledge_base
    ADD COLUMN IF NOT EXISTS rerank_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS rerank_candidate_top_k INTEGER NOT NULL DEFAULT 20,
    ADD COLUMN IF NOT EXISTS rerank_score_threshold DOUBLE PRECISION NOT NULL DEFAULT 0;

ALTER TABLE rag_eval_run
    ADD COLUMN IF NOT EXISTS rerank_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS rerank_candidate_top_k INTEGER NOT NULL DEFAULT 20,
    ADD COLUMN IF NOT EXISTS rerank_score_threshold DOUBLE PRECISION NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS rerank_model VARCHAR(64),
    ADD COLUMN IF NOT EXISTS rerank_fallback_count INTEGER NOT NULL DEFAULT 0;

ALTER TABLE rag_eval_case_result
    ADD COLUMN IF NOT EXISTS rerank_fallback BOOLEAN NOT NULL DEFAULT FALSE;

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'ck_kb_rerank_candidate_top_k'
                     AND conrelid = 'knowledge_base'::regclass) THEN
        ALTER TABLE knowledge_base ADD CONSTRAINT ck_kb_rerank_candidate_top_k
            CHECK (rerank_candidate_top_k BETWEEN 1 AND 50);
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'ck_kb_rerank_score_threshold'
                     AND conrelid = 'knowledge_base'::regclass) THEN
        ALTER TABLE knowledge_base ADD CONSTRAINT ck_kb_rerank_score_threshold
            CHECK (rerank_score_threshold BETWEEN 0 AND 1);
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'ck_rag_eval_run_rerank_candidate_top_k'
                     AND conrelid = 'rag_eval_run'::regclass) THEN
        ALTER TABLE rag_eval_run ADD CONSTRAINT ck_rag_eval_run_rerank_candidate_top_k
            CHECK (rerank_candidate_top_k BETWEEN 1 AND 50);
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'ck_rag_eval_run_rerank_score_threshold'
                     AND conrelid = 'rag_eval_run'::regclass) THEN
        ALTER TABLE rag_eval_run ADD CONSTRAINT ck_rag_eval_run_rerank_score_threshold
            CHECK (rerank_score_threshold BETWEEN 0 AND 1);
    END IF;
END $$;
