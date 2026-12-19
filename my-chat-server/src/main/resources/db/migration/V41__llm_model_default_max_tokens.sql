-- 将仍在使用旧默认 8192 输出上限的默认模型调到 16384，避免长输出/结构化任务被截断。
-- 仅更新默认模型行；用户可在设置页继续调整。

UPDATE llm_model
SET max_tokens = 16384,
    updated_at = CURRENT_TIMESTAMP
WHERE is_default = TRUE
  AND max_tokens IS NOT NULL
  AND max_tokens < 16384;
