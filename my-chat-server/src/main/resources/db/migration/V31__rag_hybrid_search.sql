-- RAG 混合检索：知识库默认混合配置、评估运行混合配置快照与关键词检索索引。
-- 仅追加列/约束/索引，不修改 V1–V30 已发布迁移。

ALTER TABLE knowledge_base
    ADD COLUMN IF NOT EXISTS hybrid_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN IF NOT EXISTS hybrid_fusion VARCHAR(16) NOT NULL DEFAULT 'weighted_rrf',
    ADD COLUMN IF NOT EXISTS hybrid_vector_weight DOUBLE PRECISION NOT NULL DEFAULT 0.6,
    ADD COLUMN IF NOT EXISTS hybrid_keyword_weight DOUBLE PRECISION NOT NULL DEFAULT 0.4,
    ADD COLUMN IF NOT EXISTS hybrid_rrf_k INTEGER NOT NULL DEFAULT 60,
    ADD COLUMN IF NOT EXISTS hybrid_vector_top_k INTEGER NOT NULL DEFAULT 10,
    ADD COLUMN IF NOT EXISTS hybrid_keyword_top_k INTEGER NOT NULL DEFAULT 10,
    ADD COLUMN IF NOT EXISTS hybrid_keyword_min_match DOUBLE PRECISION NOT NULL DEFAULT 0.2;

ALTER TABLE rag_eval_run
    ADD COLUMN IF NOT EXISTS hybrid_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS hybrid_fusion VARCHAR(16) NOT NULL DEFAULT 'weighted_rrf',
    ADD COLUMN IF NOT EXISTS hybrid_vector_weight DOUBLE PRECISION NOT NULL DEFAULT 0.6,
    ADD COLUMN IF NOT EXISTS hybrid_keyword_weight DOUBLE PRECISION NOT NULL DEFAULT 0.4,
    ADD COLUMN IF NOT EXISTS hybrid_rrf_k INTEGER NOT NULL DEFAULT 60,
    ADD COLUMN IF NOT EXISTS hybrid_vector_top_k INTEGER NOT NULL DEFAULT 10,
    ADD COLUMN IF NOT EXISTS hybrid_keyword_top_k INTEGER NOT NULL DEFAULT 10,
    ADD COLUMN IF NOT EXISTS hybrid_keyword_min_match DOUBLE PRECISION NOT NULL DEFAULT 0.2;

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'ck_kb_hybrid_fusion'
                     AND conrelid = 'knowledge_base'::regclass) THEN
        ALTER TABLE knowledge_base ADD CONSTRAINT ck_kb_hybrid_fusion
            CHECK (hybrid_fusion IN ('weighted_rrf', 'rrf'));
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'ck_kb_hybrid_weights'
                     AND conrelid = 'knowledge_base'::regclass) THEN
        ALTER TABLE knowledge_base ADD CONSTRAINT ck_kb_hybrid_weights
            CHECK (hybrid_vector_weight BETWEEN 0 AND 1
                AND hybrid_keyword_weight BETWEEN 0 AND 1
                AND hybrid_vector_weight + hybrid_keyword_weight > 0);
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'ck_kb_hybrid_rrf_k'
                     AND conrelid = 'knowledge_base'::regclass) THEN
        ALTER TABLE knowledge_base ADD CONSTRAINT ck_kb_hybrid_rrf_k
            CHECK (hybrid_rrf_k BETWEEN 1 AND 100);
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'ck_kb_hybrid_candidate_top_k'
                     AND conrelid = 'knowledge_base'::regclass) THEN
        ALTER TABLE knowledge_base ADD CONSTRAINT ck_kb_hybrid_candidate_top_k
            CHECK (hybrid_vector_top_k BETWEEN 1 AND 50
                AND hybrid_keyword_top_k BETWEEN 1 AND 50);
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'ck_kb_hybrid_keyword_min_match'
                     AND conrelid = 'knowledge_base'::regclass) THEN
        ALTER TABLE knowledge_base ADD CONSTRAINT ck_kb_hybrid_keyword_min_match
            CHECK (hybrid_keyword_min_match BETWEEN 0 AND 1);
    END IF;

    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'ck_rag_eval_run_hybrid_fusion'
                     AND conrelid = 'rag_eval_run'::regclass) THEN
        ALTER TABLE rag_eval_run ADD CONSTRAINT ck_rag_eval_run_hybrid_fusion
            CHECK (hybrid_fusion IN ('weighted_rrf', 'rrf'));
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'ck_rag_eval_run_hybrid_weights'
                     AND conrelid = 'rag_eval_run'::regclass) THEN
        ALTER TABLE rag_eval_run ADD CONSTRAINT ck_rag_eval_run_hybrid_weights
            CHECK (hybrid_vector_weight BETWEEN 0 AND 1
                AND hybrid_keyword_weight BETWEEN 0 AND 1
                AND hybrid_vector_weight + hybrid_keyword_weight > 0);
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'ck_rag_eval_run_hybrid_rrf_k'
                     AND conrelid = 'rag_eval_run'::regclass) THEN
        ALTER TABLE rag_eval_run ADD CONSTRAINT ck_rag_eval_run_hybrid_rrf_k
            CHECK (hybrid_rrf_k BETWEEN 1 AND 100);
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'ck_rag_eval_run_hybrid_candidate_top_k'
                     AND conrelid = 'rag_eval_run'::regclass) THEN
        ALTER TABLE rag_eval_run ADD CONSTRAINT ck_rag_eval_run_hybrid_candidate_top_k
            CHECK (hybrid_vector_top_k BETWEEN 1 AND 50
                AND hybrid_keyword_top_k BETWEEN 1 AND 50);
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'ck_rag_eval_run_hybrid_keyword_min_match'
                     AND conrelid = 'rag_eval_run'::regclass) THEN
        ALTER TABLE rag_eval_run ADD CONSTRAINT ck_rag_eval_run_hybrid_keyword_min_match
            CHECK (hybrid_keyword_min_match BETWEEN 0 AND 1);
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS idx_document_chunk_kb_id ON document_chunk (kb_id);

-- pg_trgm 为可选的性能增强：缺失或无权限时只记录 notice，不阻塞迁移；关键词路仍可用 ILIKE 查询。
DO $$
BEGIN
    BEGIN
        CREATE EXTENSION IF NOT EXISTS pg_trgm;
    EXCEPTION WHEN OTHERS THEN
        RAISE NOTICE 'pg_trgm unavailable, keyword trigram index skipped: %', SQLERRM;
    END;
    IF EXISTS (SELECT 1 FROM pg_extension WHERE extname = 'pg_trgm') THEN
        EXECUTE 'CREATE INDEX IF NOT EXISTS idx_document_chunk_content_trgm '
                || 'ON document_chunk USING GIN (content gin_trgm_ops)';
    END IF;
END $$;
