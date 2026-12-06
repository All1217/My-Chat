<template>
  <div class="monitor">
    <div class="page-head">
      <div>
        <h1>运行监测</h1>
        <p>只读 · 最近 {{ days }} 天 · 交易轮次与 Agent 输出</p>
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
      <el-select v-model="outcomeFilter" clearable placeholder="全部结果" size="small" style="width: 150px">
        <el-option label="NO_CANDIDATE" value="NO_CANDIDATE" />
        <el-option label="UNKNOWN" value="UNKNOWN" />
      </el-select>
      <el-select v-model="failureFilter" clearable placeholder="全部失败类" size="small" style="width: 150px">
        <el-option v-for="item in failureOptions" :key="item" :label="item" :value="item" />
      </el-select>
      <el-select v-model="contractFilter" clearable placeholder="全部契约" size="small" style="width: 140px">
        <el-option label="PASSED" value="PASSED" />
        <el-option label="VIOLATED" value="VIOLATED" />
        <el-option label="未知" value="UNKNOWN" />
      </el-select>
      <span class="hint">旧数据缺失字段按“未知/样本不足”展示</span>
    </div>

    <el-alert v-if="error" type="error" :title="error" :closable="false" class="alert" />
    <div v-else-if="loading && !summary" v-loading="true" class="loading-box" />

    <template v-else-if="summary">
      <div class="kpis">
        <MonitorKpiCard label="总轮次 / 成功率" :value="`${summary.totals.runs} / ${formatPct(summary.rates.success)}`" :sub="`${summary.totals.succeeded} 成功 · ${summary.totals.failed} 失败`" />
        <MonitorKpiCard label="空轮率" :value="formatPct(summary.rates.idle)" tone="good" :sub="`${summary.totals.idle} NO_CANDIDATE / ${knownOutcome} 已知结果`" />
        <MonitorKpiCard label="重试率" :value="formatPct(summary.rates.retry)" :sub="summary.rates.retry === null ? '旧轮次无 aiAttempts' : `${summary.totals.retried} 次重试`" />
        <MonitorKpiCard label="契约通过率" :value="formatPct(summary.rates.contractPass)" :sub="summary.rates.contractPass === null ? `样本不足（${summary.totals.contractUnknown} 未知）` : `${summary.totals.contractPassed} / ${summary.totals.contractPassed + summary.totals.contractViolated}`" />
        <MonitorKpiCard label="失败轮次" :value="summary.totals.failed" tone="bad" :sub="`旧失败 ${summary.totals.runs - summary.totals.terminal} 类未知`" />
        <MonitorKpiCard label="平均耗时 / Token" :value="formatDuration(avgDuration)" :sub="`决策 ${summary.totals.decisions} · 订单 ${summary.totals.orders}`" />
      </div>

      <div class="grid">
        <section class="panel">
          <header><h3>每日交易轮趋势</h3><span>成功 / 空轮 / 失败 + 重试</span></header>
          <MonitorTrendChart
            :points="summary.trend"
            :series="[
              { key: 'succeeded', label: '成功', color: '#4ade80' },
              { key: 'idle', label: '空轮', color: '#fbbf24' },
              { key: 'failed', label: '失败', color: '#f87171' },
            ]"
            retry-key="retried"
            retry-label="重试"
          />
        </section>
        <section class="panel">
          <header><h3>失败类型 Top</h3><span>旧数据归未分类</span></header>
          <div v-if="!summary.failures.length" class="empty">暂无失败</div>
          <div v-else class="failure-list">
            <div v-for="item in summary.failures" :key="item.failureClass" class="failure-row">
              <span class="failure-name">{{ item.failureClass }}</span>
              <span class="failure-track"><i :style="{ width: `${failureWidth(item.count)}%` }" /></span>
              <span class="failure-count">{{ item.count }}</span>
            </div>
          </div>
          <header class="sub-head"><h3>决策来源</h3><span>窗口内决策</span></header>
          <div class="source-list">
            <span v-for="item in summary.decisionSources" :key="item.source" class="source-pill">
              {{ sourceLabel(item.source) }} {{ item.count }}
            </span>
            <span v-if="!summary.decisionSources.length" class="muted">暂无决策</span>
          </div>
        </section>
      </div>

      <section class="panel table-panel">
        <header><h3>轮次明细</h3><span>显示 {{ filteredRuns.length }} / {{ runs.length }} 条 · 旧数据字段未知</span></header>
        <div class="table-wrap">
          <table>
            <thead><tr><th>时间</th><th>结果</th><th>尝试</th><th>契约</th><th>决策/订单</th><th>耗时</th><th>失败类</th><th>错误</th><th /></tr></thead>
            <tbody>
              <tr v-for="run in filteredRuns" :key="run.id" @click="openRun(run)">
                <td>{{ formatTime(run.createdAt) }}</td>
                <td>
                  <el-tag size="small" :type="run.status === 'SUCCEEDED' ? 'success' : 'danger'">{{ run.status }}</el-tag>
                  <el-tag size="small" type="info" class="outcome-tag">{{ run.roundOutcome || 'UNKNOWN' }}</el-tag>
                </td>
                <td>{{ run.aiAttempts ?? '—' }}</td>
                <td><el-tag size="small" :type="contractType(run.contract)">{{ run.contract || '—' }}</el-tag></td>
                <td>{{ run.decisionCount }} / {{ run.orderCount }}</td>
                <td>{{ formatDuration(run.durationMs) }}</td>
                <td>{{ run.failureClass || (run.status === 'FAILED' ? '未分类' : '—') }}</td>
                <td class="error-cell">{{ run.errorMessage || (run.roundOutcome === 'NO_CANDIDATE' ? '空轮短路' : '—') }}</td>
                <td><el-button link type="primary" size="small" @click.stop="openRun(run)">详情</el-button></td>
              </tr>
              <tr v-if="!filteredRuns.length">
                <td colspan="9" class="empty-cell">近 {{ days }} 天暂无符合条件的交易轮</td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>
    </template>

    <el-drawer v-model="drawerOpen" title="详情 · 交易轮次" size="760px" destroy-on-close append-to-body>
      <div v-loading="detailLoading" class="drawer-body">
        <el-alert v-if="detailError" type="error" :title="detailError" :closable="false" />
        <template v-else-if="detail">
          <div class="summary-grid">
            <div class="summary-item"><span>状态</span><b>{{ detail.run.status }}</b></div>
            <div class="summary-item"><span>结果</span><b>{{ detail.run.roundOutcome || 'UNKNOWN' }}</b></div>
            <div class="summary-item"><span>耗时</span><b>{{ formatDuration(detail.run.durationMs) }}</b></div>
            <div class="summary-item"><span>决策 / 订单</span><b>{{ detail.run.decisionCount }} / {{ detail.run.orderCount }}</b></div>
          </div>
          <div class="kv"><span>runId</span><code>{{ detail.run.id }}</code></div>
          <div class="kv"><span>尝试次数</span><span>{{ detail.run.aiAttempts ?? '—（旧数据）' }}</span></div>
          <div class="kv"><span>契约结论</span><span>{{ detail.run.contract || '—（无 Agent Step / 旧数据）' }}</span></div>
          <div class="kv"><span>Token</span><span>{{ formatTokens(detail.run.totalTokens) }}</span></div>
          <div class="kv"><span>Agent Run</span><code>{{ detail.run.agentRunId || '—' }}</code></div>
          <div class="kv"><span>失败类</span><span>{{ detail.run.failureClass || (detail.run.status === 'FAILED' ? '未分类' : '—') }}</span></div>

          <h3 class="section-title">domainSteps</h3>
          <div v-if="!detail.domainSteps.length" class="empty">无 domainSteps</div>
          <div v-else class="timeline">
            <div v-for="(step, index) in detail.domainSteps" :key="index" class="timeline-item" :class="{ failed: step.status === 'FAILED' }">
              <div class="timeline-title"><b>{{ step.step }}</b><el-tag size="small" :type="step.status === 'SUCCEEDED' ? 'success' : 'info'">{{ step.status || '—' }}</el-tag></div>
              <div v-if="step.summary" class="timeline-summary">{{ step.summary }}</div>
              <div v-if="step.error" class="timeline-summary error-text">{{ step.error }}</div>
            </div>
          </div>

          <h3 class="section-title">决策明细</h3>
          <div v-if="!detail.decisions.length" class="empty">本轮 decisions=[]，没有 AI 决策，也没有下单</div>
          <div v-else class="table-wrap decision-table">
            <table>
              <thead><tr><th>动作</th><th>代码</th><th>数量</th><th>状态</th><th>来源</th><th>理由</th></tr></thead>
              <tbody>
                <tr v-for="item in detail.decisions" :key="item.id">
                  <td>{{ item.action }}</td><td>{{ item.symbol || '—' }}</td><td>{{ item.qty ?? '—' }}</td>
                  <td>{{ item.execStatus }}</td><td>{{ sourceLabel(item.source) }}</td><td class="rationale">{{ item.rationale || '—' }}</td>
                </tr>
              </tbody>
            </table>
          </div>
          <div v-if="detail.run.emptyWithCandidates" class="notice">有候选但未产生决策，已记录 emptyWithCandidates；未判失败。</div>
          <div class="drawer-links">
            <el-button link type="primary" @click="goHistory">在历史记录中查看</el-button>
            <el-button link type="primary" @click="goWorkflow">在可视化工作流查看</el-button>
          </div>
        </template>
      </div>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { paperTradeApi } from '@/apps/paper-trade/api'
import type { PaperMonitorDetail, PaperMonitorRun, PaperMonitorSummary } from '@/apps/paper-trade/types'
import MonitorKpiCard from '@/components/agent-monitor/MonitorKpiCard.vue'
import MonitorTrendChart from '@/components/agent-monitor/MonitorTrendChart.vue'
import { formatDuration, formatPct, formatTime, formatTokens } from '@/components/agent-monitor/format'

const router = useRouter()
const days = ref(7)
const summary = ref<PaperMonitorSummary | null>(null)
const runs = ref<PaperMonitorRun[]>([])
const loading = ref(false)
const error = ref('')
const outcomeFilter = ref('')
const failureFilter = ref('')
const contractFilter = ref('')
const drawerOpen = ref(false)
const detail = ref<PaperMonitorDetail | null>(null)
const detailLoading = ref(false)
const detailError = ref('')
let requestSeq = 0

/** 已知 outcome 轮次数，仅用于副标题说明。 */
const knownOutcome = computed(() => runs.value.filter((run) => !!run.roundOutcome).length)

/** 失败类筛选项。 */
const failureOptions = computed(() => [...new Set(runs.value
  .map((run) => run.failureClass || (run.status === 'FAILED' ? '未分类' : ''))
  .filter(Boolean))])

/** 客户端筛选。 */
const filteredRuns = computed(() => runs.value.filter((run) => {
  if (outcomeFilter.value) {
    const value = run.roundOutcome || 'UNKNOWN'
    if (value !== outcomeFilter.value) return false
  }
  if (failureFilter.value) {
    const value = run.failureClass || (run.status === 'FAILED' ? '未分类' : '')
    if (value !== failureFilter.value) return false
  }
  if (contractFilter.value) {
    const value = run.contract || 'UNKNOWN'
    if (value !== contractFilter.value) return false
  }
  return true
}))

/** 平均耗时。 */
const avgDuration = computed(() => {
  const values = runs.value.map((run) => run.durationMs).filter((value): value is number => typeof value === 'number')
  if (!values.length) return null
  return values.reduce((sum, value) => sum + value, 0) / values.length
})

/** 失败条宽度。 */
function failureWidth(count: number) {
  const max = Math.max(1, ...(summary.value?.failures ?? []).map((item) => item.count))
  return Math.max(6, Math.round((count / max) * 100))
}

/** 契约标签类型。 */
function contractType(value?: string | null): 'success' | 'danger' | 'info' {
  if (value === 'PASSED') return 'success'
  if (value === 'VIOLATED') return 'danger'
  return 'info'
}

/** 来源显示。 */
function sourceLabel(source?: string | null) {
  if (!source) return '未知'
  if (source === 'AI') return 'AI'
  if (source === 'EXIT_SCAN') return 'EXIT_SCAN'
  if (source === 'LEGACY') return 'LEGACY'
  return source
}

/** 读取汇总与明细。 */
async function load() {
  const seq = ++requestSeq
  loading.value = true
  error.value = ''
  try {
    const [nextSummary, nextRuns] = await Promise.all([
      paperTradeApi.monitorSummary(days.value),
      paperTradeApi.monitorRuns(days.value),
    ])
    if (seq !== requestSeq) return
    summary.value = nextSummary
    runs.value = nextRuns
  } catch (e) {
    if (seq !== requestSeq) return
    error.value = e instanceof Error ? e.message : '交易轮监测加载失败'
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

/** 打开详情。 */
async function openRun(run: PaperMonitorRun) {
  drawerOpen.value = true
  detailLoading.value = true
  detailError.value = ''
  detail.value = null
  try {
    detail.value = await paperTradeApi.monitorRunDetail(run.id)
  } catch (e) {
    detailError.value = e instanceof Error ? e.message : '交易轮详情加载失败'
  } finally {
    detailLoading.value = false
  }
}

/** 跳到历史记录。 */
function goHistory() {
  drawerOpen.value = false
  router.push({ name: 'app-paper-trade-history' })
}

/** 跳到可视化工作流。 */
function goWorkflow() {
  drawerOpen.value = false
  router.push({ name: 'app-paper-trade-workflow' })
}

watch(days, load)
onMounted(load)
</script>

<style scoped lang="less">
.monitor { height: 100%; overflow: auto; padding: 12px 16px 20px; background: linear-gradient(160deg, #f0fdf4 0%, #f8fafc 42%, #fff 100%); }
.page-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 16px; margin-bottom: 12px; }
.page-head h1 { margin: 0; font-size: 22px; color: #166534; }
.page-head p { margin: 3px 0 0; color: #64748b; font-size: 12px; }
.actions { display: flex; align-items: center; gap: 8px; }
.seg { display: inline-flex; border: 1px solid #e2e8f0; border-radius: 6px; overflow: hidden; }
.seg button { border: 0; border-right: 1px solid #e2e8f0; background: #fff; padding: 5px 10px; font: 12px inherit; cursor: pointer; }
.seg button:last-child { border-right: 0; }
.seg button.on { background: #dcfce7; color: #15803d; font-weight: 600; }
.filters { display: flex; align-items: center; gap: 8px; margin-bottom: 12px; }
.hint { margin-left: auto; color: #94a3b8; font-size: 11px; }
.alert { margin-bottom: 12px; }
.loading-box { min-height: 260px; }
.kpis { display: grid; grid-template-columns: repeat(6, minmax(0, 1fr)); gap: 10px; margin-bottom: 12px; }
.grid { display: grid; grid-template-columns: 1.55fr 1fr; gap: 12px; margin-bottom: 12px; }
.panel { background: #fff; border: 1px solid #e2e8f0; border-radius: 8px; overflow: hidden; }
.panel > header { display: flex; justify-content: space-between; align-items: center; padding: 10px 12px; border-bottom: 1px solid #f1f5f9; }
.panel h3 { margin: 0; font-size: 13px; }
.panel header span { color: #94a3b8; font-size: 10px; }
.failure-list { padding: 10px 12px 12px; }
.failure-row { display: flex; align-items: center; gap: 8px; margin-bottom: 8px; font-size: 11px; }
.failure-name { flex: 0 0 106px; color: #475569; }
.failure-track { flex: 1; height: 5px; background: #f1f5f9; border-radius: 3px; overflow: hidden; }
.failure-track i { display: block; height: 100%; background: #f87171; border-radius: 3px; }
.failure-count { width: 22px; text-align: right; color: #94a3b8; }
.sub-head { margin-top: 4px; }
.source-list { display: flex; flex-wrap: wrap; gap: 6px; padding: 10px 12px 14px; }
.source-pill { border: 1px solid #e2e8f0; color: #475569; border-radius: 999px; padding: 2px 8px; font-size: 10px; background: #fff; }
.muted { color: #94a3b8; font-size: 11px; }
.table-panel { margin-top: 2px; }
.table-wrap { overflow: auto; }
table { width: 100%; border-collapse: collapse; font-size: 11px; min-width: 820px; }
th { text-align: left; background: #f8fafc; padding: 7px 9px; color: #64748b; font-weight: 600; border-bottom: 1px solid #e2e8f0; white-space: nowrap; }
td { padding: 7px 9px; border-bottom: 1px solid #f1f5f9; color: #334155; white-space: nowrap; }
tbody tr { cursor: pointer; }
tbody tr:hover td { background: #f8fbff; }
.outcome-tag { margin-left: 4px; }
.error-cell { max-width: 280px; overflow: hidden; text-overflow: ellipsis; color: #b91c1c; }
.empty { padding: 14px 12px; color: #94a3b8; font-size: 12px; }
.empty-cell { text-align: center; color: #94a3b8; padding: 26px; }
.drawer-body { min-height: 200px; }
.summary-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 8px; margin-bottom: 12px; }
.summary-item { border: 1px solid #e2e8f0; border-radius: 7px; padding: 8px 9px; display: flex; flex-direction: column; gap: 3px; }
.summary-item span { color: #64748b; font-size: 10px; }
.summary-item b { font-size: 12px; }
.kv { display: flex; justify-content: space-between; gap: 16px; padding: 6px 0; border-bottom: 1px dashed #eef2f6; font-size: 12px; }
.kv span:first-child { color: #64748b; flex: 0 0 88px; }
.kv code { background: #f6f8fa; padding: 1px 5px; border-radius: 4px; font-size: 11px; overflow-wrap: anywhere; }
.section-title { margin: 18px 0 8px; font-size: 13px; }
.timeline { border-left: 2px solid #e2e8f0; margin-left: 5px; padding-left: 12px; }
.timeline-item { position: relative; padding: 0 0 11px; }
.timeline-item::before { content: ''; position: absolute; left: -17px; top: 4px; width: 7px; height: 7px; border-radius: 50%; background: #22c55e; }
.timeline-item.failed::before { background: #ef4444; }
.timeline-title { display: flex; align-items: center; gap: 6px; font-size: 12px; }
.timeline-summary { color: #64748b; font-size: 11px; margin-top: 3px; }
.error-text { color: #b91c1c; }
.decision-table { margin-top: 2px; }
.rationale { max-width: 220px; overflow: hidden; text-overflow: ellipsis; }
.notice { margin-top: 10px; padding: 8px 10px; background: #fffbeb; color: #92400e; border-radius: 6px; font-size: 11px; }
.drawer-links { margin-top: 16px; display: flex; gap: 8px; }
@media (max-width: 1100px) {
  .kpis { grid-template-columns: repeat(3, minmax(0, 1fr)); }
  .grid { grid-template-columns: 1fr; }
}
</style>
