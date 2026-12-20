# 模拟炒股 P1b-2 Implementation Plan

**Goal:** 一轮完成确定性规则回放沙箱、参数对照和 FIFO 回合统计，并支持生产上线实测。

**Spec:** `docs/superpowers/specs/2026-12-20-paper-trade-p1b2-design.md`

## Tasks

1. **FIFO 回合统计**：`PaperRoundTripCalculator`；`PaperStageService` 有成交时用回合计口径，无成交回退旧逻辑；单测与阶段测试。
2. **V52 数据模型**：回放 run/variant/snapshot/fill 四表；实体、Mapper、DTO/VO；`replay-enabled` 配置。
3. **回放引擎**：均线交叉、次日开盘、先卖后买、T+1、冷却、最长持有、止盈止损、成交/费用/缩量复用；合成行情单测。
4. **回放服务**：提交校验/活动任务互斥/异步 Job/事务落库/查询/删除；注销训练清回放；服务测试。
5. **前端**：策略回放页、类型/API、路由/菜单、阶段历史列口径；前端构建。
6. **文档与验收**：README、展望文档清理、上线验证清单、全量后端测试、独立审查修复。

## Constraints

- 在 `test` 分支实现，不合并 `main`；不升级依赖、不改密钥；UTF-8；中文注释。
- 迁移从 V52 开始；回放不写实时账本；关闭开关即可停止新回放。
- 生产部署与实测由用户执行；提供备份、验证、回滚清单。
