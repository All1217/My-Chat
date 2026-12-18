-- 同一知识库同时只允许存在一个 PENDING/RUNNING 的 RAG 评估运行。
CREATE UNIQUE INDEX IF NOT EXISTS uq_rag_eval_run_active_kb
    ON rag_eval_run (kb_id)
    WHERE status IN ('PENDING', 'RUNNING');
