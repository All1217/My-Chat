-- 通用异步任务进度：供全局任务面板展示多任务进度；旧任务为空时前端按状态展示。
-- 只新增可空字段，不改旧状态机/PENDING→RUNNING→SUCCEEDED/FAILED。

ALTER TABLE async_job
    ADD COLUMN IF NOT EXISTS progress INTEGER;
ALTER TABLE async_job
    ADD COLUMN IF NOT EXISTS current_step VARCHAR(200);
ALTER TABLE async_job
    ADD COLUMN IF NOT EXISTS progress_text VARCHAR(500);

COMMENT ON COLUMN async_job.progress IS '任务进度 0–100（可空；旧任务/未接入任务为空）';
COMMENT ON COLUMN async_job.current_step IS '当前步骤/阶段（如：章节局部理解 12/20 块）';
COMMENT ON COLUMN async_job.progress_text IS '进度详情/警告摘要（≤500 字）';
