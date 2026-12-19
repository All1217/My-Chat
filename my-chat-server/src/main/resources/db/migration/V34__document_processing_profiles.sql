-- 文档处理策略：按知识库配置解析/切分/LLM 增强，并记录文档处理快照与结构元数据。

ALTER TABLE knowledge_base
    ADD COLUMN IF NOT EXISTS parse_mode VARCHAR(16) NOT NULL DEFAULT 'structured',
    ADD COLUMN IF NOT EXISTS chunk_strategy VARCHAR(16) NOT NULL DEFAULT 'structure',
    ADD COLUMN IF NOT EXISTS llm_document_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS llm_chunk_mode VARCHAR(24) NOT NULL DEFAULT 'summary',
    ADD COLUMN IF NOT EXISTS llm_prompt TEXT;

ALTER TABLE document_meta
    ADD COLUMN IF NOT EXISTS processor_version VARCHAR(32),
    ADD COLUMN IF NOT EXISTS processing_profile JSONB,
    ADD COLUMN IF NOT EXISTS llm_metadata JSONB,
    ADD COLUMN IF NOT EXISTS processing_warnings JSONB;

ALTER TABLE document_chunk
    ADD COLUMN IF NOT EXISTS section_path TEXT,
    ADD COLUMN IF NOT EXISTS page_start INTEGER,
    ADD COLUMN IF NOT EXISTS page_end INTEGER,
    ADD COLUMN IF NOT EXISTS chunk_type VARCHAR(16);

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'ck_kb_parse_mode' AND conrelid = 'knowledge_base'::regclass) THEN
        ALTER TABLE knowledge_base ADD CONSTRAINT ck_kb_parse_mode
            CHECK (parse_mode IN ('basic', 'structured', 'external'));
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'ck_kb_chunk_strategy' AND conrelid = 'knowledge_base'::regclass) THEN
        ALTER TABLE knowledge_base ADD CONSTRAINT ck_kb_chunk_strategy
            CHECK (chunk_strategy IN ('token', 'structure'));
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'ck_kb_llm_chunk_mode' AND conrelid = 'knowledge_base'::regclass) THEN
        ALTER TABLE knowledge_base ADD CONSTRAINT ck_kb_llm_chunk_mode
            CHECK (llm_chunk_mode IN ('off', 'summary', 'contextual', 'summary_contextual'));
    END IF;
END $$;
