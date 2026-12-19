-- 角色目录自动知识库改为「一本书一个 KB」：文档带 arc 元数据，绑定标记按篇章过滤。

ALTER TABLE document_meta
    ADD COLUMN IF NOT EXISTS arc VARCHAR(32);

COMMENT ON COLUMN document_meta.arc IS '可选篇章标识（角色目录自动知识库按 arc 入库）；NULL=通用/非角色资料';
CREATE INDEX IF NOT EXISTS idx_document_meta_kb_arc ON document_meta (kb_id, arc);

ALTER TABLE roleplay_knowledge_binding
    ADD COLUMN IF NOT EXISTS arc_scoped BOOLEAN NOT NULL DEFAULT FALSE;

COMMENT ON COLUMN roleplay_knowledge_binding.arc_scoped IS 'TRUE=该 KB 内文档按 arc 元数据按会话当前篇章过滤；FALSE=整库生效（旧按篇章分库兼容）';
