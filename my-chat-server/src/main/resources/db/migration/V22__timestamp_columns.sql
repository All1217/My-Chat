-- V20/V21 的 created_at / updated_at 建成了 TIMESTAMPTZ，而实体字段是 LocalDateTime，
-- PostgreSQL 驱动在 SELECT 时无法把 TIMESTAMPTZ 转成 LocalDateTime（写入正常、读取报错）。
-- 统一改为不带时区的 TIMESTAMP，与应用内 LocalDateTime 语义一致。
ALTER TABLE agent_artifact ALTER COLUMN created_at TYPE TIMESTAMP USING created_at AT TIME ZONE 'UTC';
ALTER TABLE user_profile ALTER COLUMN updated_at TYPE TIMESTAMP USING updated_at AT TIME ZONE 'UTC';
ALTER TABLE scenario_state ALTER COLUMN updated_at TYPE TIMESTAMP USING updated_at AT TIME ZONE 'UTC';
ALTER TABLE performance_history ALTER COLUMN created_at TYPE TIMESTAMP USING created_at AT TIME ZONE 'UTC';
