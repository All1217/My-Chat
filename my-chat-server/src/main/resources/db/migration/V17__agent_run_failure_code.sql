-- 失败契约：把 AgentLoop 已算出的终止原因跨持久化边界保存下来。
-- 只加可空列 + 一个部分索引；不改旧列、不做回填，旧代码不读这两列即为无影响。
ALTER TABLE agent_run ADD COLUMN failure_code VARCHAR(48);
ALTER TABLE agent_run ADD COLUMN degraded BOOLEAN NOT NULL DEFAULT FALSE;

COMMENT ON COLUMN agent_run.failure_code IS
    'AgentFailureCode.name()；与 Run 结果 metrics.terminationReason 同源；SUCCEEDED 时为空';
COMMENT ON COLUMN agent_run.degraded IS
    '是否以「正确失败」的降级答复交付给用户；仅 MAIN_CHAT 回合可能为 true';

CREATE INDEX idx_agent_run_failure_code
    ON agent_run (failure_code, created_at DESC)
    WHERE failure_code IS NOT NULL;
