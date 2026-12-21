<template>
  <section class="verdict-bar">
    <div class="verdict-block health" :class="healthTone">
      <div class="block-head">
        <span class="block-label">运行健康</span>
        <el-tag size="small" :type="healthTagType" effect="plain">{{ healthText }}</el-tag>
      </div>
      <div class="block-value">
        {{ metrics.successRate === null ? '—' : formatPct(metrics.successRate) }}
        <span v-if="metrics.successRate === null" class="value-note">样本不足</span>
      </div>
      <div class="block-meta">
        <span>成功率 n={{ rateN }}（终态 {{ terminal }}）</span>
        <span>95% CI {{ formatCi(metrics.successRateCiLow, metrics.successRateCiHigh) }}</span>
      </div>
      <div class="block-meta muted">
        <span>失败 {{ totals.failed ?? 0 }} · 预算耗尽 {{ totals.budgetExhausted ?? 0 }} · 取消 {{ totals.cancelled ?? 0 }}</span>
        <span>暂停 {{ totals.paused ?? 0 }} · 待审批 {{ totals.waitingApproval ?? 0 }}</span>
      </div>
      <div class="block-meta muted">
        <span>守卫暂停 {{ totals.guardPaused ?? 0 }} · 外部暂停 {{ totals.pausedBySignal ?? 0 }} · 未决 {{ totals.unresolved ?? 0 }}</span>
        <span>待审批 {{ totals.pendingApprovals ?? 0 }}</span>
      </div>
    </div>

    <div class="verdict-block quality clickable" :class="qualityTone" title="点击查看场景质量卡" @click="emit('focus', 'quality')">
      <div class="block-head">
        <span class="block-label">质量</span>
        <el-tag v-if="evaluation" size="small" :type="qualityTagType" effect="plain">{{ qualityText }}</el-tag>
        <el-tag v-else size="small" type="info" effect="plain">评估未启用</el-tag>
      </div>
      <template v-if="evaluation">
        <div class="block-value">
          {{ quality.passRate === null ? '样本不足' : formatPct(quality.passRate) }}
          <span class="value-note">n={{ quality.passRateN }}</span>
        </div>
        <div class="block-meta">
          <span>已评 {{ quality.evaluated }} / 应评 {{ quality.eligible }}</span>
          <span>PASS {{ quality.pass }} · WARN {{ quality.warn }} · FAIL {{ quality.fail }}</span>
        </div>
        <div class="block-meta muted">
          <span>未评估 {{ quality.skipped + quality.missing }} · 跳过 {{ quality.skipped }} · 缺评 {{ quality.missing }}</span>
          <span>评估失败 {{ quality.evalFailed }}</span>
        </div>
      </template>
      <template v-else>
        <div class="block-value">—</div>
        <div class="block-meta muted"><span>评估关闭或旧后端未返回概览，仅展示运行口径。</span></div>
      </template>
    </div>

    <div class="verdict-block loop clickable" :class="loopTone" title="点击查看事故台账与复核队列" @click="emit('focus', 'incidents')">
      <div class="block-head">
        <span class="block-label">闭环</span>
        <el-tag v-if="evaluation" size="small" :type="loopTagType" effect="plain">{{ loopText }}</el-tag>
        <el-tag v-else size="small" type="info" effect="plain">评估未启用</el-tag>
      </div>
      <template v-if="evaluation">
        <div class="block-value">
          {{ openIncidents }}
          <span class="value-note">未关事故</span>
        </div>
        <div class="block-meta">
          <span>待复核 {{ review.pending }} · 告警 {{ alerts.length }}</span>
          <span>已复核 {{ review.reviewed }} · 改判率 {{ formatPct(review.overrideRate) }}</span>
        </div>
        <div class="block-meta muted">
          <span>最久待复核 {{ formatHours(review.oldestPendingHours) }}</span>
          <span>窗口内关闭 {{ incidentSummary.closedInWindow }}</span>
        </div>
      </template>
      <template v-else>
        <div class="block-value">—</div>
        <div class="block-meta muted"><span>暂无事故与复核数据。</span></div>
      </template>
    </div>

    <div class="verdict-block cost clickable" :class="costTone" title="点击查看成本卡" @click="emit('focus', 'cost')">
      <div class="block-head">
        <span class="block-label">成本</span>
        <el-tag v-if="evaluation" size="small" :type="cost.exceeded ? 'danger' : 'info'" effect="plain">
          {{ cost.exceeded ? '超周预算' : '预算内' }}
        </el-tag>
        <el-tag v-else size="small" type="info" effect="plain">评估未启用</el-tag>
      </div>
      <template v-if="evaluation">
        <div class="block-value">
          {{ formatPct(costSummary.evalTokenRatio) }}
          <span class="value-note">评估 / 生成 Token</span>
        </div>
        <div class="block-meta">
          <span>生成 {{ formatTokens(costSummary.generationTokens) }}</span>
          <span>评估 {{ formatTokens(costSummary.evalTokens) }}</span>
        </div>
        <div class="budget-line">
          <el-progress
            :percentage="cost.percent"
            :stroke-width="6"
            :show-text="false"
            :status="costSummary.weeklyBudgetExceeded ? 'exception' : undefined"
          />
          <span class="budget-text" :class="{ over: costSummary.weeklyBudgetExceeded }">
            本周评估 {{ formatTokens(costSummary.weeklyEvalTokens) }} / {{ cost.budgetText }}
          </span>
        </div>
      </template>
      <template v-else>
        <div class="block-value">—</div>
        <div class="block-meta muted"><span>评估 Token 与周预算暂不可用。</span></div>
      </template>
    </div>
  </section>

  <div v-if="evaluation && alerts.length" class="verdict-alerts">
    <div
      v-for="alert in alerts"
      :key="alert.code"
      class="alert-row"
      :title="`点击定位：${alertTarget(alert.code) === 'reviews' ? '复核队列' : alertTarget(alert.code) === 'cost' ? '成本卡' : '事故台账'}`"
      @click="emit('focus', alertTarget(alert.code))"
    >
      <el-alert
        :type="alertType(alert.severity)"
        :title="`${alert.label}：${alert.message}`"
        :closable="false"
        show-icon
      />
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import type { AgentMonitorSummary } from '@/types/agentMonitor'
import type { AgentEvalAlert, AgentEvalOverview, AgentEvalQualitySummary } from '@/types/agentEval'
import { formatCi, formatHours, formatPct, formatTokens } from './format'

const props = defineProps<{ summary: AgentMonitorSummary }>()
const emit = defineEmits<{ (e: 'focus', target: string): void }>()

const totals = computed(() => props.summary.totals)
const metrics = computed(() => props.summary.metrics)
const evaluation = computed<AgentEvalOverview | null>(() => props.summary.evaluation)
const quality = computed<AgentEvalQualitySummary>(() => evaluation.value?.quality ?? {
  eligible: 0,
  evaluated: 0,
  skipped: 0,
  missing: 0,
  evalFailed: 0,
  pass: 0,
  warn: 0,
  fail: 0,
  passRate: null,
  passRateN: 0,
  byScenario: [],
  byDefinition: [],
})
const review = computed(() => evaluation.value?.reviews ?? { pending: 0, oldestPendingHours: null, reviewed: 0, overrideRate: 0 })
const incidentSummary = computed(() => evaluation.value?.incidents ?? { open: 0, triaged: 0, reproduced: 0, fixed: 0, verified: 0, closedInWindow: 0, topRootCauses: [] })
const costSummary = computed(() => evaluation.value?.cost ?? {
  generationTokens: 0,
  evalTokens: 0,
  evalTokenRatio: 0,
  weeklyEvalTokens: 0,
  weeklyTokenBudget: 0,
  weeklyBudgetExceeded: false,
  topRuns: [],
})
const alerts = computed<AgentEvalAlert[]>(() => evaluation.value?.alerts ?? [])

/** 终态总数：成功率分母（旧后端缺新计数时兜底 0）。 */
const terminal = computed(
  () =>
    (totals.value.succeeded ?? 0) +
    (totals.value.failed ?? 0) +
    (totals.value.cancelled ?? 0) +
    (totals.value.budgetExhausted ?? 0),
)

/** 成功率分母：优先后端 successRateN，旧后端回退终态数。 */
const rateN = computed(() => metrics.value.successRateN ?? terminal.value)

/** 未关事故数（OPEN/TRIAGED/REPRODUCED/FIXED/VERIFIED）。 */
const openIncidents = computed(() => {
  const inc = incidentSummary.value
  return inc.open + inc.triaged + inc.reproduced + inc.fixed + inc.verified
})

/** 运行健康档位。 */
const healthTone = computed(() => {
  const rate = metrics.value.successRate
  if (rate === null) return 'neutral'
  if (rate >= 0.9) return 'good'
  if (rate >= 0.75) return 'warn'
  return 'bad'
})
const healthText = computed(() => {
  const rate = metrics.value.successRate
  if (rate === null) return '样本不足'
  if (rate >= 0.9) return '健康'
  if (rate >= 0.75) return '关注'
  return '偏低'
})
const healthTagType = computed<'success' | 'warning' | 'danger' | 'info'>(() => {
  if (healthTone.value === 'good') return 'success'
  if (healthTone.value === 'warn') return 'warning'
  if (healthTone.value === 'bad') return 'danger'
  return 'info'
})

/** 质量档位：通过率 null 时只展示计数。 */
const qualityTone = computed(() => {
  const rate = quality.value?.passRate
  if (rate === null || rate === undefined) return 'neutral'
  if (rate >= 0.9) return 'good'
  if (rate >= 0.75) return 'warn'
  return 'bad'
})
const qualityText = computed(() => {
  const rate = quality.value?.passRate
  if (rate === null || rate === undefined) return '样本不足'
  if (rate >= 0.9) return '良好'
  if (rate >= 0.75) return '关注'
  return '偏低'
})
const qualityTagType = computed<'success' | 'warning' | 'danger' | 'info'>(() => {
  if (qualityTone.value === 'good') return 'success'
  if (qualityTone.value === 'warn') return 'warning'
  if (qualityTone.value === 'bad') return 'danger'
  return 'info'
})

/** 闭环档位：有告警或待复核/未关事故多时提示。 */
const loopTone = computed(() => {
  if (!evaluation.value) return 'neutral'
  if (alerts.value.some((item) => item.severity === 'HIGH')) return 'bad'
  if (alerts.value.length > 0 || openIncidents.value > 0 || review.value.pending > 0) return 'warn'
  return 'good'
})
const loopText = computed(() => {
  if (loopTone.value === 'bad') return '需处理'
  if (loopTone.value === 'warn') return '待跟进'
  if (loopTone.value === 'good') return '闭环正常'
  return '—'
})
const loopTagType = computed<'success' | 'warning' | 'danger' | 'info'>(() => {
  if (loopTone.value === 'good') return 'success'
  if (loopTone.value === 'warn') return 'warning'
  if (loopTone.value === 'bad') return 'danger'
  return 'info'
})

/** 成本档位：周预算超限标红。 */
const costTone = computed(() => {
  if (!evaluation.value) return 'neutral'
  return costSummary.value.weeklyBudgetExceeded ? 'bad' : 'neutral'
})

/** 周预算进度。 */
const cost = computed(() => {
  const c = costSummary.value
  const budget = c.weeklyTokenBudget
  const percent = budget > 0 ? Math.min(100, Math.round((c.weeklyEvalTokens / budget) * 100)) : 0
  return {
    exceeded: c.weeklyBudgetExceeded,
    percent,
    budgetText: budget > 0 ? formatTokens(budget) : '未配置预算',
  }
})

/** 告警级别映射。 */
function alertType(severity: string): 'error' | 'warning' | 'info' {
  if (severity === 'HIGH' || severity === 'CRITICAL') return 'error'
  if (severity === 'MEDIUM') return 'warning'
  return 'info'
}

/** 告警点击定位目标。 */
function alertTarget(code: string): string {
  if (code === 'BUDGET_EXCEEDED') return 'cost'
  if (code === 'EVAL_FAILED') return 'reviews'
  return 'incidents'
}
</script>

<style scoped lang="less">
.verdict-bar {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 10px;
  margin-bottom: 10px;
}
.verdict-block {
  min-width: 0;
  background: #fff;
  border: 1px solid #e2e8f0;
  border-left: 3px solid #cbd5e1;
  border-radius: 8px;
  padding: 9px 11px 10px;
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.verdict-block.clickable { cursor: pointer; transition: border-color 0.15s ease, box-shadow 0.15s ease; }
.verdict-block.clickable:hover { border-color: #93c5fd; box-shadow: 0 2px 8px rgba(37, 99, 235, 0.08); }
.verdict-block.health.good { border-left-color: #22c55e; }
.verdict-block.health.warn { border-left-color: #f59e0b; }
.verdict-block.health.bad { border-left-color: #ef4444; }
.verdict-block.quality.good { border-left-color: #22c55e; }
.verdict-block.quality.warn { border-left-color: #f59e0b; }
.verdict-block.quality.bad { border-left-color: #ef4444; }
.verdict-block.loop.good { border-left-color: #22c55e; }
.verdict-block.loop.warn { border-left-color: #f59e0b; }
.verdict-block.loop.bad { border-left-color: #ef4444; }
.verdict-block.cost.bad { border-left-color: #ef4444; }
.block-head { display: flex; align-items: center; justify-content: space-between; gap: 6px; }
.block-label { color: #475569; font-size: 11px; font-weight: 700; letter-spacing: 0.02em; }
.block-value { font-size: 22px; font-weight: 800; color: #0f172a; line-height: 1.2; letter-spacing: -0.4px; display: flex; align-items: baseline; gap: 6px; flex-wrap: wrap; }
.value-note { font-size: 10px; font-weight: 500; color: #94a3b8; letter-spacing: 0; }
.block-meta { display: flex; flex-wrap: wrap; justify-content: space-between; gap: 2px 8px; color: #64748b; font-size: 10px; line-height: 1.5; }
.block-meta.muted { color: #94a3b8; }
.budget-line { margin-top: 2px; display: flex; flex-direction: column; gap: 2px; }
.budget-text { color: #64748b; font-size: 10px; }
.budget-text.over { color: #b91c1c; font-weight: 600; }
.verdict-alerts { display: flex; flex-direction: column; gap: 6px; margin-bottom: 10px; }
.alert-row { cursor: pointer; }
.alert-row :deep(.el-alert) { padding: 5px 10px; }
.alert-row :deep(.el-alert__title) { font-size: 11px; }
@media (max-width: 1200px) {
  .verdict-bar { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
@media (max-width: 720px) {
  .verdict-bar { grid-template-columns: 1fr; }
}
</style>
