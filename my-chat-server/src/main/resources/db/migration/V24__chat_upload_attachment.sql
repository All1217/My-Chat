-- 主聊天上传附件正文存档：供后续追问继续引用，避免第二轮就“找不到文章”。
CREATE TABLE IF NOT EXISTS chat_upload_attachment
(
    id              VARCHAR(64)  NOT NULL PRIMARY KEY,
    conversation_id VARCHAR(255) NOT NULL,
    filename        VARCHAR(512),
    content         TEXT         NOT NULL,
    created_at      TIMESTAMP    NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_chat_upload_attachment_conversation
    ON chat_upload_attachment (conversation_id, created_at DESC);

COMMENT ON TABLE chat_upload_attachment IS '主聊天上传附件抽取后的正文，后续轮次按会话补充进上下文';
