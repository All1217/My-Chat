<template>
  <div class="agent-monitor">
    <div class="page-head">
      <div>
        <h1>Agent 运行</h1>
        <p>通用基础设施 · 只读 · {{ days }} 天 · 全场景</p>
      </div>
      <div class="actions">
        <div class="seg">
          <button :class="{ on: days === 7 }" @click="days = 7">7 天</button>
          <button :class="{ on: days === 30 }" @click="days = 30">30 天</button>
        </div>
        <el-button size="small" :loading="loading" @click="load">刷新</el-button>
      </div>
    </div>

    <div class="filters">
      <el-select v-model="scenario" clearable placeholder="全部场景" size="small" style="width: 190px" @change="load">
        <el-option v-for="item in scenarioOptions" :key="item" :label="item" :value="item" />
      </el-select>
      <el-select v-model="status" clearable placeholder="全部状态" size="small" style="width: 150px" @change="load">
        <el-option v-for="item in statusOptions" :key="item" :label="item" :value="item" />
      </el-select>
      <span class="hint">{{ summary ? `数据刷新于 ${summary.generatedAt}` : '加载中…' }}</span>
    </div>

    <el-alert v-if="error" type="error" :title="error" :closable="false" class="alert" />
    <div v-else-if="loading && !summary" class="loading-box" v-loading="true" />

    <template v-else-if="summary">
      <div class="kpis">
        <MonitorKpiCard label="总运行" :value="summary.totals.runs" :sub="`${days} 天 · ${summary.scenarios.length} 个场景`" />
        <MonitorKpiCard label="成功率" :value="formatPct(summary.metrics.successRate)" tone="good" :sub="`${summary.totals.succeeded} / ${summary.totals.succeeded + summary.totals.failed} 已结束`" />
        <MonitorKpiCard label="失败" :value="summary.totals.failed" tone="bad" :sub="failureSub" />
        <MonitorKpiCard label="平均耗时" :value="formatDuration(summary.metrics.avgDurationMs)" :sub="`Token 平均 ${formatTokens(summary.metrics.avgTokens)}`" />
        <MonitorKpiCard label="总 Token" :value="formatTokens(summary.metrics.totalTokens)" :sub="`${summary.metrics.steps} 步 · ${summary.metrics.tools} 次工具`" />
        <MonitorKpiCard label="待审批" :value="summary.totals.pendingApprovals" tone="warn" :sub="`${summary.totals.paused + summary.totals.waitingApproval} 个 Run 暂停/等待`" />
      </div>

      <div class="grid">
        <section class="panel">
          <header><h3>每日运行趋势</h3><span>成功 / 失败 / 暂停</span></header>
          <MonitorTrendChart
            :points="summary.trend"
            :series="[
              { key: 'succeeded', label: '成功', color: '#4ade80' },
              { key: 'failed', label: '失败', color: '#f87171' },
              { key: 'paused', label: '暂停/待审批', color: '#fbbf24' },
            ]"
          />
        </section>
        <section class="panel">
          <header><h3>场景对比</h3><span>运行数 / 成功率</span></header>
          <div v-if="!summary.scenarios.length" class="empty">暂无运行</div>
          <div v-else class="scenario-list">
            <div v-for="item in summary.scenarios" :key="item.scenario" class="scenario-row">
              <div class="scenario-meta">
                <b>{{ item.scenario }}</b>
                <span>{{ item.runs }} · {{ formatPct(item.successRate) }}</span>
              </div>
              <div class="track">
                <i :style="{ width: `${scenarioWidth(item.runs)}%`, background: scenarioColor(item.successRate) }" />
              </div>
              <div class="scenario-sub">{{ formatDuration(item.avgDurationMs) }} · {{ formatTokens(item.tokens) }} token</div>
            </div>
          </div>
        </section>
      </div>

      <div class="grid lower">
        <section class="panel">
          <header><h3>失败原因 Top</h3><span>按 Run 数量</span></header>
          <div v-if="!summary.failures.length" class="empty">暂无失败</div>
          <div v-else class="failure-list">
            <div v-for="item in summary.failures" :key="item.reason" class="failure-row">
              <span class="failure-name">{{ item.reason }}</span>
              <span class="failure-track"><i :style="{ width: `${failureWidth(item.count)}%` }" /></span>
              <span class="failure-count">{{ item.count }}</span>
            </div>
          </div>
        </section>
        <section class="panel">
          <header><h3>审批与状态</h3><span>只读</span></header>
          <div class="kv"><span>PENDING 审批</span><b>{{ summary.totals.pendingApprovals }}</b></div>
          <div class="kv"><span>PAUSED</span><b>{{ summary.totals.paused }}</b></div>
          <div class="kv"><span>WAITING_APPROVAL</span><b>{{ summary.totals.waitingApproval }}</b></div>
          <div class="kv"><span>失败轮次</span><b>{{ summary.totals.failed }}</b></div>
          <p class="panel-note">审批只查看状态、请求摘要与时间；不提供通过/拒绝、取消/恢复操作。</p>
        </section>
      </div>

      <section class="panel table-panel">
        <header>
          <h3>运行明细</h3>
          <span>显示 {{ runs.length }} / {{ summary.totals.runs }} 条</span>
        </header>
        <div class="table-wrap">
          <table>
            <thead><tr><th>时间</th><th>场景</th><th>状态</th><th>耗时</th><th>Token</th><th>步骤</th><th>审批</th><th>错误</th><th /></tr></thead>
            <tbody>
              <tr v-for="run in runs" :key="run.id" @click="openRun(run)">
                <td>{{ formatTime(run.createdAt) }}</td>
                <td><span class="scenario-tag">{{ run.scenario }}</span></td>
                <td><el-tag size="small" :type="statusType(run.status)">{{ run.status }}</el-tag></td>
                <td>{{ formatDuration(run.durationMs) }}</td>
                <td>{{ formatTokens(run.totalTokens) }}</td>
                <td>{{ run.stepCount }} / {{ run.toolCount }} 工具</td>
                <td>{{ run.pendingApprovals || '—' }}</td>
                <td class="error-cell">{{ run.errorMessage || '—' }}</td>
                <td><el-button link type="primary" size="small" @click.stop="openRun(run)">详情</el-button></td>
              </tr>
              <tr v-if="!runs.length">
                <td colspan="9" class="empty-cell">近 {{ days }} 天暂无运行数据</td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>
    </template>

    <AgentRunDrawer v-model="drawerOpen" :run-id="selectedRunId" />
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { agentMonitorApi } from '@/api/agentMonitor'
import type { AgentMonitorRun, AgentMonitorSummary } from '@/types/agentMonitor'
import MonitorKpiCard from '@/components/agent-monitor/MonitorKpiCard.vue'
import MonitorTrendChart from '@/components/agent-monitor/MonitorTrendChart.vue'
import AgentRunDrawer from '@/components/agent-monitor/AgentRunDrawer.vue'
import { formatDuration, formatPct, formatTime, formatTokens } from '@/components/agent-monitor/format'

const fallbackScenarioOptions = [
  'PAPER_TRADER',
  'PAPER_RESEARCH',
  'PAPER_WAREHOUSE_ANALYST',
  'PAPER_TRADE_EVALUATOR',
  'MARKET_ANALYSIS',
  'ROLEPLAY',
  'INTERVIEWER',
  'MAIN_CHAT',
  'WORKSPACE_AUDIT',
  'CONTRACT_REVIEW',
]
const scenarioOptions = ref<string[]>([...fallbackScenarioOptions])
const statusOptions = ['SUCCEEDED', 'FAILED', 'PAUSED', 'WAITING_APPROVAL', 'CANCELLED', 'BUDGET_EXHAUSTED']

const days = ref(7)
const scenario = ref('')
const status = ref('')
const summary = ref<AgentMonitorSummary | null>(null)
const runs = ref<AgentMonitorRun[]>([])
const loading = ref(false)
const error = ref('')
const drawerOpen = ref(false)
const selectedRunId = ref('')
let requestSeq = 0

/** 当前失败原因摘要。 */
const failureSub = computed(() => {
  const first = summary.value?.failures?.[0]
  return first ? `${first.reason} · ${first.count}` : '暂无失败'
})

/** 场景条宽度。 */
function scenarioWidth(count: number) {
  const max = Math.max(1, ...(summary.value?.scenarios ?? []).map((item) => item.runs))
  return Math.max(6, Math.round((count / max) * 100))
}

/** 场景成功率颜色。 */
function scenarioColor(rate: number | null) {
  if (rate === null) return '#cbd5e1'
  if (rate >= 0.95) return '#4ade80'
  if (rate >= 0.85) return '#60a5fa'
  return '#fbbf24'
}

/** 失败条宽度。 */
function failureWidth(count: number) {
  const max = Math.max(1, ...(summary.value?.failures ?? []).map((item) => item.count))
  return Math.max(6, Math.round((count / max) * 100))
}

/** 状态标签类型。 */
function statusType(value: string): 'success' | 'warning' | 'danger' | 'info' {
  if (value === 'SUCCEEDED') return 'success'
  if (value === 'FAILED' || value === 'CANCELLED') return 'danger'
  if (value === 'PAUSED' || value === 'WAITING_APPROVAL') return 'warning'
  return 'info'
}

/** 打开 Run 详情。 */
function openRun(run: AgentMonitorRun) {
  selectedRunId.value = run.id
  drawerOpen.value = true
}

/** 读取汇总与明细。 */
async function load() {
  const seq = ++requestSeq
  loading.value = true
  error.value = ''
  try {
    const [nextSummary, nextRuns] = await Promise.all([
      agentMonitorApi.summary(days.value, scenario.value || undefined),
      agentMonitorApi.runs(days.value, scenario.value || undefined, status.value || undefined),
    ])
    if (seq !== requestSeq) return
    summary.value = nextSummary
    runs.value = nextRuns
  } catch (e) {
    if (seq !== requestSeq) return
    error.value = e instanceof Error ? e.message : 'Agent 运行监测加载失败'
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

/** 用后端场景目录刷新筛选器；失败保留静态回落列表。 */
async function loadScenarioOptions() {
  try {
    const options = await agentMonitorApi.scenarios()
    if (options.length) {
      scenarioOptions.value = options.map((item) => item.id)
    }
  } catch {
    // 目录接口不可用时沿用 fallbackScenarioOptions
  }
}

watch([days, scenario, status], load)
onMounted(() => {
  void loadScenarioOptions()
  void load()
})
</script>

<style scoped lang="less">
.agent-monitor { height: 100%; overflow: auto; padding: 18px 22px 24px; background: #f8fafc; }
.page-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 16px; margin-bottom: 12px; }
.page-head h1 { margin: 0; font-size: 22px; color: #1e3a8a; }
.page-head p { margin: 3px 0 0; color: #64748b; font-size: 12px; }
.actions { display: flex; align-items: center; gap: 8px; }
.seg { display: inline-flex; border: 1px solid #e2e8f0; border-radius: 6px; overflow: hidden; }
.seg button { border: 0; border-right: 1px solid #e2e8f0; background: #fff; padding: 5px 10px; font: 12px inherit; cursor: pointer; }
.seg button:last-child { border-right: 0; }
.seg button.on { background: #eff6ff; color: #2563eb; font-weight: 600; }
.filters { display: flex; align-items: center; gap: 8px; margin-bottom: 12px; }
.hint { margin-left: auto; color: #94a3b8; font-size: 11px; }
.alert { margin-bottom: 12px; }
.loading-box { min-height: 260px; }
.kpis { display: grid; grid-template-columns: repeat(6, minmax(0, 1fr)); gap: 10px; margin-bottom: 12px; }
.grid { display: grid; grid-template-columns: 1.55fr 1fr; gap: 12px; margin-bottom: 12px; }
.grid.lower { grid-template-columns: 1.55fr 1fr; }
.panel { background: #fff; border: 1px solid #e2e8f0; border-radius: 8px; overflow: hidden; }
.panel > header { display: flex; justify-content: space-between; align-items: center; padding: 10px 12px; border-bottom: 1px solid #f1f5f9; }
.panel h3 { margin: 0; font-size: 13px; }
.panel header span { color: #94a3b8; font-size: 10px; }
.scenario-list { padding: 10px 12px 12px; }
.scenario-row { margin-bottom: 10px; }
.scenario-row:last-child { margin-bottom: 0; }
.scenario-meta { display: flex; justify-content: space-between; gap: 8px; font-size: 11px; margin-bottom: 3px; }
.scenario-meta b { font-weight: 600; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.scenario-meta span { color: #64748b; white-space: nowrap; }
.track { height: 7px; background: #f1f5f9; border-radius: 4px; overflow: hidden; }
.track i { display: block; height: 100%; border-radius: 4px; }
.scenario-sub { margin-top: 2px; color: #94a3b8; font-size: 10px; }
.failure-list { padding: 10px 12px 12px; }
.failure-row { display: flex; align-items: center; gap: 8px; margin-bottom: 8px; font-size: 11px; }
.failure-row:last-child { margin-bottom: 0; }
.failure-name { flex: 0 0 116px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.failure-track { flex: 1; height: 5px; background: #f1f5f9; border-radius: 3px; overflow: hidden; }
.failure-track i { display: block; height: 100%; background: #f87171; border-radius: 3px; }
.failure-count { width: 24px; text-align: right; color: #94a3b8; }
.kv { display: flex; justify-content: space-between; padding: 6px 12px; border-bottom: 1px dashed #f1f5f9; font-size: 12px; }
.kv span { color: #64748b; }
.panel-note { margin: 8px 12px 12px; color: #94a3b8; font-size: 10px; line-height: 1.6; }
.table-panel { margin-top: 2px; }
.table-wrap { overflow: auto; }
table { width: 100%; border-collapse: collapse; font-size: 11px; min-width: 860px; }
th { text-align: left; background: #f8fafc; padding: 7px 9px; color: #64748b; font-weight: 600; border-bottom: 1px solid #e2e8f0; white-space: nowrap; }
td { padding: 7px 9px; border-bottom: 1px solid #f1f5f9; color: #334155; white-space: nowrap; }
tbody tr { cursor: pointer; }
tbody tr:hover td { background: #f8fbff; }
.scenario-tag { color: #475569; font-size: 10px; }
.error-cell { max-width: 260px; overflow: hidden; text-overflow: ellipsis; color: #b91c1c; }
.empty { padding: 16px 12px; color: #94a3b8; font-size: 12px; }
.empty-cell { text-align: center; color: #94a3b8; padding: 26px; }
@media (max-width: 1100px) {
  .kpis { grid-template-columns: repeat(3, minmax(0, 1fr)); }
  .grid, .grid.lower { grid-template-columns: 1fr; }
}
</style>
