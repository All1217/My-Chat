-- 评估运行记录 Query 改写回退与每案实际执行查询，避免把回退运行误当成真实改写效果。

ALTER TABLE rag_eval_case_result
    ADD COLUMN IF NOT EXISTS rewrite_fallback BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE rag_eval_case_result
    ADD COLUMN IF NOT EXISTS effective_queries JSONB NOT NULL DEFAULT '[]'::jsonb;
ALTER TABLE rag_eval_run
    ADD COLUMN IF NOT EXISTS query_fallback_count INTEGER NOT NULL DEFAULT 0;
