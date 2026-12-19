-- 混合检索评审修正：默认权重调整为 0.5/0.5（让关键词独有命中可进入 topK），
-- 并补记评估运行的 keyword 回退（与改写回退区分）。

ALTER TABLE knowledge_base ALTER COLUMN hybrid_vector_weight SET DEFAULT 0.5;
ALTER TABLE knowledge_base ALTER COLUMN hybrid_keyword_weight SET DEFAULT 0.5;
ALTER TABLE rag_eval_run ALTER COLUMN hybrid_vector_weight SET DEFAULT 0.5;
ALTER TABLE rag_eval_run ALTER COLUMN hybrid_keyword_weight SET DEFAULT 0.5;

UPDATE knowledge_base
SET hybrid_vector_weight = 0.5, hybrid_keyword_weight = 0.5
WHERE hybrid_vector_weight = 0.6 AND hybrid_keyword_weight = 0.4;

ALTER TABLE rag_eval_case_result
    ADD COLUMN IF NOT EXISTS keyword_fallback BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE rag_eval_run
    ADD COLUMN IF NOT EXISTS keyword_fallback_count INTEGER NOT NULL DEFAULT 0;
