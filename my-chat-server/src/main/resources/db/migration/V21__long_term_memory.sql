-- 长期记忆三表：用户画像 / 场景状态 / 历史表现。
-- 供 MemoryFacade 的长期层按「用户 + 场景」检索：单用户跨会话复用，支持编辑与遗忘（删除）。
-- 只增不删：新表不动旧表与 Session Memory；user_key 为业务侧稳定标识（不建外键，允许用户先于系统存在）。
-- 注意：V20 已被其它迁移占用，本文件占用 V21。

-- 用户画像：一人一行，按 user_key 唯一。
CREATE TABLE IF NOT EXISTS user_profile
(
    id           VARCHAR(64)  NOT NULL PRIMARY KEY,
    user_key     VARCHAR(128) NOT NULL,
    display_name VARCHAR(128),
    preferences  JSONB,
    notes        TEXT,
    updated_at   TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_user_profile_user_key UNIQUE (user_key)
);

COMMENT ON TABLE user_profile IS
    '长期记忆：用户画像（偏好与备注），每用户一行；MemoryFacade 长期层读取';
COMMENT ON COLUMN user_profile.id IS
    '主键：32 位无连字符 UUID，应用侧生成';
COMMENT ON COLUMN user_profile.user_key IS
    '用户稳定标识（业务用户 ID / principal），全局唯一';
COMMENT ON COLUMN user_profile.display_name IS
    '展示名，可空';
COMMENT ON COLUMN user_profile.preferences IS
    '偏好画像 JSONB（语言 / 语气 / 禁用项等），由调用方写入 JSON 原文';
COMMENT ON COLUMN user_profile.notes IS
    '自由文本备注，可空';
COMMENT ON COLUMN user_profile.updated_at IS
    '最后更新时间（含新建）';

-- 场景状态：一人一场景一行，写入即版本 +1。
CREATE TABLE IF NOT EXISTS scenario_state
(
    id         VARCHAR(64)  NOT NULL PRIMARY KEY,
    user_key   VARCHAR(128) NOT NULL,
    scenario   VARCHAR(64)  NOT NULL,
    state      JSONB,
    version    INTEGER      NOT NULL DEFAULT 1,
    updated_at TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_scenario_state_user_scenario UNIQUE (user_key, scenario)
);

COMMENT ON TABLE scenario_state IS
    '长期记忆：用户在单个场景下的演进状态（人设关系 / 持仓习惯 / 面试能力等），按用户+场景唯一';
COMMENT ON COLUMN scenario_state.id IS
    '主键：32 位无连字符 UUID，应用侧生成';
COMMENT ON COLUMN scenario_state.user_key IS
    '用户稳定标识，与 user_profile.user_key 同口径';
COMMENT ON COLUMN scenario_state.scenario IS
    '场景 ID（如 MAIN_CHAT / PAPER_RESEARCH），与场景目录一致';
COMMENT ON COLUMN scenario_state.state IS
    '场景状态 JSONB，整体覆盖写入，由调用方负责结构';
COMMENT ON COLUMN scenario_state.version IS
    '乐观版本号：新建为 1，之后每写一次 +1，便于调用方判断状态是否变化';
COMMENT ON COLUMN scenario_state.updated_at IS
    '最后更新时间（含新建）';

-- 历史表现：一人一场景多行，只追加。
CREATE TABLE IF NOT EXISTS performance_history
(
    id         VARCHAR(64)   NOT NULL PRIMARY KEY,
    user_key   VARCHAR(128)  NOT NULL,
    scenario   VARCHAR(64)   NOT NULL,
    run_id     VARCHAR(64),
    score      NUMERIC(6, 3),
    metrics    JSONB,
    created_at TIMESTAMPTZ   NOT NULL DEFAULT NOW()
);

COMMENT ON TABLE performance_history IS
    '长期记忆：用户在各场景的历史表现（评分与指标明细），只追加，按时间倒序检索';
COMMENT ON COLUMN performance_history.id IS
    '主键：32 位无连字符 UUID，应用侧生成';
COMMENT ON COLUMN performance_history.user_key IS
    '用户稳定标识，与 user_profile.user_key 同口径';
COMMENT ON COLUMN performance_history.scenario IS
    '场景 ID（如 MAIN_CHAT / PAPER_RESEARCH）';
COMMENT ON COLUMN performance_history.run_id IS
    '关联的 agent_run.id（逻辑引用，可为空，不建外键以允许 Run 清理后保留历史表现）';
COMMENT ON COLUMN performance_history.score IS
    '综合评分，范围 -999.999 ~ 999.999，可空';
COMMENT ON COLUMN performance_history.metrics IS
    '指标明细 JSONB（token / 耗时 / 工具次数等），可空';
COMMENT ON COLUMN performance_history.created_at IS
    '记录时间';

-- user_profile.user_key 已有唯一约束索引、scenario_state (user_key, scenario) 唯一约束的最左前缀可覆盖
-- 「按用户检索」，因此这里只为无唯一约束的 performance_history 补显式索引。
CREATE INDEX IF NOT EXISTS idx_performance_history_user_key
    ON performance_history (user_key);

CREATE INDEX IF NOT EXISTS idx_performance_history_user_scenario_created_at
    ON performance_history (user_key, scenario, created_at DESC);

COMMENT ON INDEX idx_performance_history_user_key IS
    '按用户删除 / 检索历史表现（deleteUser 扫描）';
COMMENT ON INDEX idx_performance_history_user_scenario_created_at IS
    '按用户+场景倒序取最近 N 条表现';
