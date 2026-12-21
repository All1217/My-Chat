<template>
  <section class="cost-panel">
    <header>
      <div class="panel-head">
        <h3>成本（生成 vs 评估）</h3>
        <span class="panel-sub">生成 Token 与评估 Token 分开计量 · 周评估预算</span>
      </div>
      <el-tag
        v-if="evaluation"
        size="small"
        :type="cost.weeklyBudgetExceeded ? 'danger' : 'success'"
        effect="plain"
      >{{ cost.weeklyBudgetExceeded ? '周预算已超限' : '周预算内' }}</el-tag>
      <el-tag v-else size="small" type="info" effect="plain">评估未启用</el-tag>
    </header>

    <div v-if="!evaluation" class="empty">评估未启用：暂无评估 Token 与周预算数据。</div>
    <div v-else class="cost-body">
      <div class="cost-left">
        <div class="stat-grid">
          <div class="stat">
            <span class="stat-label">生成 Token</span>
            <b class="stat-value">{{ formatTokens(cost.generationTokens) }}</b>
            <span class="stat-sub">窗口内 Run 总 Token</span>
          </div>
          <div class="stat">
            <span class="stat-label">评估 Token</span>
            <b class="stat-value">{{ formatTokens(cost.evalTokens) }}</b>
            <span class="stat-sub">LLM judge 评估消耗</span>
          </div>
          <div class="stat">
            <span class="stat-label">评估 / 生成</span>
            <b class="stat-value">{{ formatPct(cost.evalTokenRatio) }}</b>
            <span class="stat-sub">评估成本占比</span>
          </div>
        </div>

        <div class="budget">
          <div class="budget-head">
            <span class="budget-label">本周评估 Token</span>
            <span class="budget-value" :class="{ over: cost.weeklyBudgetExceeded }">
              {{ formatTokens(cost.weeklyEvalTokens) }} / {{ cost.budgetText }}
              <template v-if="cost.budget > 0">（{{ cost.percent }}%）</template>
            </span>
          </div>
          <el-progress
            v-if="cost.budget > 0"
            :percentage="cost.percent"
            :stroke-width="8"
            :status="cost.weeklyBudgetExceeded ? 'exception' : undefined"
          />
          <div v-if="cost.weeklyBudgetExceeded" class="budget-warn">
            已超周预算：LLM 评估已暂停，新评估将记为 SKIPPED（SKIPPED_BUDGET）；请等待下周或调整预算。
          </div>
          <div v-else-if="cost.budget <= 0" class="budget-note">未配置周预算（weeklyTokenBudget=0），不限制 LLM 评估。</div>
          <div v-else class="budget-note">剩余 {{ formatTokens(Math.max(0, cost.budget - cost.weeklyEvalTokens)) }} token；超限后 LLM 评估自动暂停。</div>
        </div>
      </div>

      <div class="cost-right">
        <div class="top-head">
          <span>高 Token Run Top 5</span>
          <span class="top-hint">点击打开诊断抽屉</span>
        </div>
        <div v-if="!topRuns.length" class="empty small">暂无运行 Token 数据。</div>
        <div v-else class="top-list">
          <button
            v-for="(item, index) in topRuns"
            :key="item.runId"
            type="button"
            class="top-row"
            :title="`打开 Run 诊断：${item.runId}`"
            @click="emit('open-run', item.runId)"
          >
            <span class="top-rank" :class="`rank-${index + 1}`">{{ index + 1 }}</span>
            <span class="top-scenario" :title="scenarioWithCode(item.scenario)">{{ scenarioLabel(item.scenario) }}</span>
            <code class="top-run">{{ item.runId }}</code>
            <span class="top-tokens">{{ formatTokens(item.tokens) }}</span>
          </button>
        </div>
      </div>
    </div>
  </section>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import type { AgentEvalOverview } from '@/types/agentEval'
import { formatPct, formatTokens } from './format'
import { scenarioLabel, scenarioWithCode } from './labels'

const props = defineProps<{
  evaluation: AgentEvalOverview | null
}>()
const emit = defineEmits<{ (e: 'open-run', runId: string): void }>()

const evaluation = computed(() => props.evaluation)
const cost = computed(() => {
  const c = props.evaluation?.cost
  const raw = c ?? {
    generationTokens: 0,
    evalTokens: 0,
    evalTokenRatio: 0,
    weeklyEvalTokens: 0,
    weeklyTokenBudget: 0,
    weeklyBudgetExceeded: false,
    topRuns: [],
  }
  const budget = raw.weeklyTokenBudget
  return {
    ...raw,
    budget,
    budgetText: budget > 0 ? formatTokens(budget) : '未配置预算',
    percent: budget > 0 ? Math.min(100, Math.round((raw.weeklyEvalTokens / budget) * 100)) : 0,
  }
})
const topRuns = computed(() => props.evaluation?.cost.topRuns ?? [])
</script>

<style scoped lang="less">
.cost-panel {
  background: #fff;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  overflow: hidden;
}
.cost-panel > header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 8px 12px;
  border-bottom: 1px solid #f1f5f9;
}
.panel-head { display: flex; align-items: baseline; gap: 8px; min-width: 0; flex-wrap: wrap; }
.panel-head h3 { margin: 0; font-size: 13px; color: #0f172a; }
.panel-sub { color: #94a3b8; font-size: 10px; }
.cost-body { display: grid; grid-template-columns: 1.4fr 1fr; gap: 12px; padding: 10px 12px 12px; }
.cost-left { min-width: 0; display: flex; flex-direction: column; gap: 10px; }
.stat-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 8px; }
.stat {
  border: 1px solid #e2e8f0;
  border-radius: 7px;
  padding: 7px 9px;
  background: #fcfdff;
  display: flex;
  flex-direction: column;
  gap: 1px;
  min-width: 0;
}
.stat-label { color: #64748b; font-size: 10px; }
.stat-value { font-size: 18px; font-weight: 800; color: #0f172a; letter-spacing: -0.3px; line-height: 1.3; }
.stat-sub { color: #94a3b8; font-size: 9px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.budget { border: 1px solid #e2e8f0; border-radius: 7px; padding: 8px 9px; display: flex; flex-direction: column; gap: 5px; }
.budget-head { display: flex; align-items: baseline; justify-content: space-between; gap: 8px; flex-wrap: wrap; }
.budget-label { color: #475569; font-size: 11px; font-weight: 600; }
.budget-value { color: #334155; font-size: 11px; font-variant-numeric: tabular-nums; }
.budget-value.over { color: #b91c1c; font-weight: 700; }
.budget-warn { color: #b91c1c; background: #fef2f2; border: 1px solid #fecaca; border-radius: 5px; padding: 4px 7px; font-size: 10px; line-height: 1.5; }
.budget-note { color: #94a3b8; font-size: 10px; line-height: 1.5; }
.cost-right { min-width: 0; display: flex; flex-direction: column; gap: 5px; }
.top-head { display: flex; align-items: baseline; justify-content: space-between; gap: 8px; }
.top-head > span:first-child { color: #475569; font-size: 11px; font-weight: 600; }
.top-hint { color: #94a3b8; font-size: 10px; }
.top-list { display: flex; flex-direction: column; gap: 4px; }
.top-row {
  display: flex;
  align-items: center;
  gap: 6px;
  border: 1px solid #eef2f6;
  border-radius: 6px;
  background: #fff;
  padding: 4px 7px;
  font: 11px inherit;
  cursor: pointer;
  text-align: left;
  min-width: 0;
  transition: background 0.15s ease, border-color 0.15s ease;
}
.top-row:hover { background: #f8fbff; border-color: #bfdbfe; }
.top-rank {
  flex: 0 0 15px;
  height: 15px;
  line-height: 15px;
  text-align: center;
  border-radius: 4px;
  background: #f1f5f9;
  color: #64748b;
  font-size: 9px;
  font-weight: 700;
}
.top-rank.rank-1 { background: #fee2e2; color: #b91c1c; }
.top-rank.rank-2 { background: #ffedd5; color: #c2410c; }
.top-rank.rank-3 { background: #fef3c7; color: #b45309; }
.top-scenario { flex: 0 0 auto; color: #475569; font-size: 10px; max-width: 84px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.top-run { flex: 1; min-width: 0; font-size: 10px; color: #64748b; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.top-tokens { flex: 0 0 auto; font-weight: 700; color: #0f172a; font-size: 11px; font-variant-numeric: tabular-nums; }
.empty { padding: 16px 12px; color: #94a3b8; font-size: 11px; }
.empty.small { padding: 8px 0; }
@media (max-width: 1200px) {
  .cost-body { grid-template-columns: 1fr; }
}
@media (max-width: 640px) {
  .stat-grid { grid-template-columns: 1fr; }
}
</style>
