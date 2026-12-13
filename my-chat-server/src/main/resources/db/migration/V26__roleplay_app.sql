-- 角色扮演功能包：角色卡 / 会话 / 事件账本 / 会话评估 / 评估维度。
-- 只新增表，不改 V1–V25 已发布脚本；时间列口径按 V22（TIMESTAMP）。
-- 会话 id 即 conversationId，消息正文仍写 Session Memory / chat_assistant_turns。

CREATE TABLE IF NOT EXISTS roleplay_character
(
    id             VARCHAR(64)  NOT NULL PRIMARY KEY,
    name           VARCHAR(100) NOT NULL,
    summary        VARCHAR(300) NOT NULL DEFAULT '',
    card_json      JSONB        NOT NULL,
    schema_version VARCHAR(16)  NOT NULL DEFAULT 'rp-card-v1',
    tags           JSONB        NOT NULL DEFAULT '[]'::jsonb,
    avatar_url     VARCHAR(500),
    source         VARCHAR(16)  NOT NULL DEFAULT 'USER',
    builtin_key    VARCHAR(64),
    status         VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE',
    card_version   INTEGER      NOT NULL DEFAULT 1,
    created_at     TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at     TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_rp_char_status CHECK (status IN ('ACTIVE', 'ARCHIVED')),
    CONSTRAINT ck_rp_char_source CHECK (source IN ('USER', 'TEMPLATE', 'IMPORT')),
    CONSTRAINT ck_rp_char_version CHECK (card_version >= 1)
);
COMMENT ON TABLE roleplay_character IS '角色扮演：角色卡主表，card_json 为 V2 兼容形完整卡';
COMMENT ON COLUMN roleplay_character.card_json IS '角色卡 JSON（自研 schema，data 字段对齐 Character Card V2 子集）';
CREATE INDEX IF NOT EXISTS idx_rp_character_status ON roleplay_character (status, updated_at DESC);
CREATE UNIQUE INDEX IF NOT EXISTS uq_rp_character_builtin_key
    ON roleplay_character (builtin_key) WHERE builtin_key IS NOT NULL;

CREATE TABLE IF NOT EXISTS roleplay_session
(
    id              VARCHAR(64)  NOT NULL PRIMARY KEY,
    character_id    VARCHAR(64)  NOT NULL REFERENCES roleplay_character (id),
    conversation_id VARCHAR(255) NOT NULL UNIQUE,
    user_key        VARCHAR(128) NOT NULL DEFAULT 'default',
    title           VARCHAR(200) NOT NULL DEFAULT '',
    status          VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE',
    turn_count      INTEGER      NOT NULL DEFAULT 0,
    card_snapshot   JSONB        NOT NULL,
    schema_version  VARCHAR(16)  NOT NULL,
    opening_message TEXT         NOT NULL DEFAULT '',
    evaluation_id   VARCHAR(64),
    started_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    ended_at        TIMESTAMP,
    updated_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_rp_session_status CHECK (status IN ('ACTIVE', 'ENDED')),
    CONSTRAINT ck_rp_session_turns CHECK (turn_count >= 0)
);
COMMENT ON TABLE roleplay_session IS '角色扮演：角色 1:N 会话；id 与 conversationId 一致';
CREATE INDEX IF NOT EXISTS idx_rp_session_character ON roleplay_session (character_id, started_at DESC);
CREATE INDEX IF NOT EXISTS idx_rp_session_user ON roleplay_session (user_key, status);

CREATE TABLE IF NOT EXISTS roleplay_event
(
    id         VARCHAR(64) PRIMARY KEY,
    session_id VARCHAR(64) NOT NULL REFERENCES roleplay_session (id) ON DELETE CASCADE,
    event_type VARCHAR(32) NOT NULL,
    turn_no    INTEGER,
    payload    JSONB       NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP
);
COMMENT ON TABLE roleplay_event IS '角色扮演：只追加事件账本；guardrail / 会话生命周期 / 评估完成';
CREATE INDEX IF NOT EXISTS idx_rp_event_session ON roleplay_event (session_id, created_at);
CREATE INDEX IF NOT EXISTS idx_rp_event_type ON roleplay_event (session_id, event_type);

CREATE TABLE IF NOT EXISTS roleplay_evaluation
(
    id                VARCHAR(64) PRIMARY KEY,
    session_id        VARCHAR(64) NOT NULL REFERENCES roleplay_session (id) ON DELETE CASCADE,
    job_id            VARCHAR(64),
    status            VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    rubric_version    VARCHAR(32) NOT NULL,
    rubric_snapshot   JSONB       NOT NULL,
    overall_score     NUMERIC(4, 2),
    overall_comment   TEXT,
    improvements      JSONB       NOT NULL DEFAULT '[]'::jsonb,
    flags             JSONB       NOT NULL DEFAULT '[]'::jsonb,
    transcript_digest VARCHAR(64),
    model_name        VARCHAR(128),
    prompt_tokens     INTEGER     NOT NULL DEFAULT 0,
    completion_tokens INTEGER     NOT NULL DEFAULT 0,
    error_message     TEXT,
    created_at        TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    finished_at       TIMESTAMP,
    CONSTRAINT ck_rp_eval_status CHECK (status IN ('PENDING', 'RUNNING', 'SUCCEEDED', 'FAILED'))
);
COMMENT ON TABLE roleplay_evaluation IS '角色扮演：会话级 LLM 评估（可重跑，按时间取最新）';
CREATE INDEX IF NOT EXISTS idx_rp_eval_session ON roleplay_evaluation (session_id, created_at DESC);

CREATE TABLE IF NOT EXISTS roleplay_evaluation_dimension
(
    id            VARCHAR(64) PRIMARY KEY,
    evaluation_id VARCHAR(64) NOT NULL REFERENCES roleplay_evaluation (id) ON DELETE CASCADE,
    dimension_key VARCHAR(64) NOT NULL,
    score         SMALLINT    NOT NULL,
    comment       TEXT        NOT NULL DEFAULT '',
    evidence      JSONB       NOT NULL DEFAULT '[]'::jsonb,
    verified      BOOLEAN     NOT NULL DEFAULT FALSE,
    CONSTRAINT uq_rp_eval_dim UNIQUE (evaluation_id, dimension_key),
    CONSTRAINT ck_rp_eval_score CHECK (score BETWEEN 1 AND 5)
);
COMMENT ON TABLE roleplay_evaluation_dimension IS '角色扮演：评估维度行（1–5 分 + 原句证据 + 引文校验标记）';
