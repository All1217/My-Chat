-- RAG Query 侧优化：知识库默认查询模式 + 评估运行查询模式快照。
-- 仅追加列与约束，不修改 V1–V28 已发布迁移。

ALTER TABLE knowledge_base
    ADD COLUMN IF NOT EXISTS query_mode VARCHAR(16) NOT NULL DEFAULT 'rewrite';
ALTER TABLE knowledge_base
    ADD COLUMN IF NOT EXISTS multi_query_count INTEGER NOT NULL DEFAULT 3;

ALTER TABLE rag_eval_run
    ADD COLUMN IF NOT EXISTS query_mode VARCHAR(16) NOT NULL DEFAULT 'off';
ALTER TABLE rag_eval_run
    ADD COLUMN IF NOT EXISTS multi_query_count INTEGER NOT NULL DEFAULT 3;

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ck_kb_query_mode') THEN
        ALTER TABLE knowledge_base
            ADD CONSTRAINT ck_kb_query_mode CHECK (query_mode IN ('off', 'rewrite', 'multi_query'));
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ck_kb_multi_query_count') THEN
        ALTER TABLE knowledge_base
            ADD CONSTRAINT ck_kb_multi_query_count CHECK (multi_query_count BETWEEN 1 AND 5);
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ck_rag_eval_run_query_mode') THEN
        ALTER TABLE rag_eval_run
            ADD CONSTRAINT ck_rag_eval_run_query_mode CHECK (query_mode IN ('off', 'rewrite', 'multi_query'));
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ck_rag_eval_run_multi_query_count') THEN
        ALTER TABLE rag_eval_run
            ADD CONSTRAINT ck_rag_eval_run_multi_query_count CHECK (multi_query_count BETWEEN 1 AND 5);
    END IF;
END $$;
