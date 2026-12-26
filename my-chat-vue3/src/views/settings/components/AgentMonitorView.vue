<template>
  <div class="agent-monitor">
    <div class="page-head">
      <div>
        <h1>Agent 运行与评估</h1>
        <p>
          通用基础设施 · 运行健康 / 质量 / 闭环 / 成本 · 只读 · {{ days }} 天 ·
          {{ scenario ? scenarioWithCode(scenario) : '全场景' }}
        </p>
      </div>
      <div class="actions">
        <div class="seg">
          <button type="button" :class="{ on: days === 7 }" @click="days = 7">7 天</button>
          <button type="button" :class="{ on: days === 30 }" @click="days = 30">30 天</button>
        </div>
        <el-dropdown trigger="click" :disabled="exporting" @command="onExport">
          <el-button size="small" :loading="exporting">导出</el-button>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item command="html">HTML 看板（.html）</el-dropdown-item>
              <el-dropdown-item command="json">结构化数据包（.json）</el-dropdown-item>
              <el-dropdown-item command="csv">运行明细（.csv）</el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
        <el-button size="small" :loading="refreshing" @click="refresh">刷新</el-button>
      </div>
    </div>

    <div class="filters">
      <el-select
        v-model="scenario"
        clearable
        filterable
        placeholder="全部场景"
        size="small"
        style="width: 220px"
      >
        <el-option v-for="item in scenarioOptions" :key="item" :label="scenarioWithCode(item)" :value="item" />
      </el-select>
      <span v-if="windowInfo" class="window-info">{{ windowInfo }}</span>
      <span class="hint">{{ summary ? `最后生成 ${summary.generatedAt}` : loadingSummary ? '加载中…' : '暂无数据' }}</span>
    </div>

    <el-alert v-if="summaryError" type="error" :title="summaryError" :closable="false" class="alert" />

    <div class="readonly-strip">
      <b>只读边界</b>：审批通过/拒绝、Run 取消/恢复不在本页操作；人工复核、事故状态流转与转回归用例均需二次确认，写入前会弹出确认框。
    </div>

    <el-tabs v-model="activeTab" class="page-tabs">
      <!-- 页签 1：运行与评估 -->
      <el-tab-pane label="运行与评估" name="overview">
        <div class="tab-body">
          <div v-if="loadingSummary && !summary" class="loading-box" v-loading="true" />
          <template v-else-if="summary">
            <MonitorVerdictBar :summary="summary" @focus="focusTarget" />

            <div class="kpis">
              <MonitorKpiCard
                label="运行数"
                :value="summary.totals.runs"
                :sub="`${summary.windowDays} 天 · ${summary.scenarios.length} 个场景 · 终态 ${terminalCount}`"
              />
              <MonitorKpiCard
                label="成功率（终态口径）"
                :value="successKpiValue"
                :tone="successKpiTone"
                :sub="`n=${successRateN} · 95% CI ${formatCi(summary.metrics.successRateCiLow, summary.metrics.successRateCiHigh)}`"
              />
              <MonitorKpiCard
                label="动作步 · 工具"
                :value="actionKpiValue"
                :sub="actionKpiSub"
              />
              <MonitorKpiCard
                label="平均耗时"
                :value="formatDuration(summary.metrics.avgDurationMs)"
                :sub="`P50 ${formatDuration(summary.metrics.p50DurationMs)} · MAX ${formatDuration(summary.metrics.maxDurationMs)} · ${durationBasisText}`"
              />
              <MonitorKpiCard
                label="Token（生成 / 评估）"
                :value="tokenKpiValue"
                :sub="`总 ${formatTokens(summary.metrics.totalTokens)} · 平均 ${formatTokens(summary.metrics.avgTokens)}`"
              />
              <MonitorKpiCard
                label="失败 · 待处理"
                :value="summary.totals.failed"
                :tone="summary.totals.failed > 0 ? 'bad' : 'default'"
                :sub="failedKpiSub"
              />
            </div>

            <MonitorTodoQueue :todos="summary.evaluation?.todo ?? []" @select="handleTodoSelect" />

            <div class="grid two">
              <div ref="qualitySectionRef" class="grid-item">
                <MonitorScenarioQualityCard :evaluation="summary.evaluation" />
              </div>
              <div class="grid-item">
                <MonitorFailureRootCard :failures="summary.failures" @select="handleFailureSelect" />
              </div>
            </div>

            <div ref="costSectionRef" class="section-gap">
              <MonitorCostCard :evaluation="summary.evaluation" @open-run="openRun" />
            </div>

            <div class="grid two section-gap">
              <section class="panel">
                <header>
                  <div class="panel-head">
                    <h3>每日运行趋势</h3>
                    <span>成功 / 失败（含预算耗尽）/ 暂停 / 其他</span>
                  </div>
                </header>
                <MonitorTrendChart
                  :points="summary.trend"
                  :series="[
                    { key: 'succeeded', label: '成功', color: '#4ade80' },
                    { key: 'failed', label: '失败', color: '#f87171' },
                    { key: 'paused', label: '暂停/待审批', color: '#fbbf24' },
                    { key: 'other', label: '其他（取消等）', color: '#cbd5e1' },
                  ]"
                />
              </section>
              <section class="panel">
                <header>
                  <div class="panel-head">
                    <h3>场景运行对比</h3>
                    <span>运行数 / 成功率 / 耗时 / Token</span>
                  </div>
                </header>
                <div v-if="!summary.scenarios.length" class="empty">暂无运行</div>
                <div v-else class="scenario-list">
                  <div v-for="item in summary.scenarios" :key="item.scenario" class="scenario-row">
                    <div class="scenario-meta">
                      <b :title="scenarioWithCode(item.scenario)">{{ scenarioLabel(item.scenario) }} <code>{{ item.scenario }}</code></b>
                      <span>{{ item.runs }} 次 · {{ formatPct(item.successRate) }}{{ scenarioRateN(item) }}</span>
                    </div>
                    <div class="track">
                      <i :style="{ width: `${scenarioWidth(item.runs)}%`, background: scenarioColor(item.successRate) }" />
                    </div>
                    <div class="scenario-sub">{{ formatDuration(item.avgDurationMs) }} · {{ formatTokens(item.tokens) }} token</div>
                  </div>
                </div>
              </section>
            </div>

            <section class="panel table-panel section-gap">
              <header>
                <div class="panel-head">
                  <h3>运行明细</h3>
                  <span>显示 {{ runs.length }} / {{ summary.totals.runs }} 条（服务端按筛选返回，最多 200 条）</span>
                </div>
                <span v-if="runFilterActive" class="filter-badge">
                  已筛选{{ rootCauseFilter ? ` · 根因 ${rootCauseLabel}` : '' }}
                </span>
              </header>
              <div class="run-filters">
                <el-select v-model="status" clearable placeholder="全部状态" size="small" style="width: 150px">
                  <el-option v-for="item in runStatusOptions" :key="item.value" :label="item.label" :value="item.value" />
                </el-select>
                <el-select v-model="rootCauseFilter" clearable filterable placeholder="全部根因" size="small" style="width: 220px">
                  <el-option v-for="item in rootCauseOptions" :key="item.value" :label="item.label" :value="item.value">
                    <span>{{ item.label }}</span>
                    <span class="option-code">{{ item.value }}</span>
                  </el-option>
                </el-select>
                <el-select v-model="qualityFilter" clearable placeholder="全部质量" size="small" style="width: 180px">
                  <el-option v-for="item in qualityOptions" :key="item.value" :label="item.label" :value="item.value" />
                </el-select>
                <el-select v-model="reviewFilter" clearable placeholder="全部复核" size="small" style="width: 130px">
                  <el-option v-for="item in reviewOptions" :key="item.value" :label="item.label" :value="item.value" />
                </el-select>
                <el-button v-if="runFilterActive" size="small" text @click="resetRunFilters">重置筛选</el-button>
                <span class="hint">筛选变化只刷新明细；结论条始终来自同一窗口 + 场景的汇总</span>
              </div>
              <el-alert v-if="runsError" type="error" :title="runsError" :closable="false" class="table-alert" />
              <div class="table-wrap">
                <table class="runs-table">
                  <thead>
                    <tr>
                      <th>时间</th>
                      <th>场景</th>
                      <th>业务对象</th>
                      <th>状态</th>
                      <th>质量</th>
                      <th>根因</th>
                      <th>耗时</th>
                      <th>Token</th>
                      <th>动作步 · 工具</th>
                      <th>审批</th>
                      <th class="actions-col">操作</th>
                    </tr>
                  </thead>
                  <tbody>
                    <tr v-for="run in pagedRuns" :key="run.id" @click="openRun(run.id, run.attemptNo)">
                      <td>{{ formatTime(run.createdAt) }}</td>
                      <td>
                        <span class="scenario-tag" :title="scenarioWithCode(run.scenario)">{{ scenarioLabel(run.scenario) }}</span>
                        <div class="cell-sub">{{ run.scenario }}</div>
                      </td>
                      <td class="biz-cell">
                        <span class="biz-label" :title="run.businessLabel || run.businessRef || '—'">
                          {{ run.businessLabel || run.businessRef || '—' }}
                        </span>
                        <el-tag v-if="run.attemptNo && run.attemptNo > 1" size="small" type="warning" effect="plain">
                          #尝试 {{ run.attemptNo }}
                        </el-tag>
                      </td>
                      <td>
                        <el-tag size="small" :type="runStatusTagType(run.status)" :title="run.errorMessage || run.status">
                          {{ run.status }}
                        </el-tag>
                        <div v-if="run.degraded" class="cell-sub warn-text">降级</div>
                      </td>
                      <td class="quality-cell">
                        <template v-if="run.qualityVerdict">
                          <el-tooltip :content="qualityTip(run)" placement="top" :disabled="!qualityTip(run)">
                            <el-tag size="small" :type="verdictTagType(run.qualityVerdict)" effect="plain">
                              {{ run.qualityVerdict }}
                            </el-tag>
                          </el-tooltip>
                          <span v-if="run.qualityScore !== null && run.qualityScore !== undefined" class="q-score">
                            {{ formatScore(run.qualityScore) }}
                          </span>
                          <div v-if="run.qualityVerdict === 'SKIPPED' && run.qualitySkipReason" class="cell-sub" :title="run.qualitySkipReason">
                            跳过：{{ run.qualitySkipReason }}
                          </div>
                        </template>
                        <span v-else class="muted">未评估</span>
                        <el-tag
                          v-if="run.reviewStatus === 'PENDING'"
                          size="small"
                          type="warning"
                          effect="dark"
                          class="pending-tag"
                          title="待人工复核"
                        >待复核</el-tag>
                        <div
                          v-if="run.qualityDefinitionId && run.qualityVerdict !== 'SKIPPED'"
                          class="cell-sub"
                          :title="run.qualityDefinitionId"
                        >{{ run.qualityDefinitionId }}</div>
                      </td>
                      <td class="root-cell">
                        <template v-if="isControlRun(run)">
                          <span class="muted" title="控制类或等待审批，不计入失败与事故">控制类 / 等待审批</span>
                        </template>
                        <template v-else-if="run.rootCauseTitle || run.rootCauseCode">
                          <span class="root-title" :title="run.rootCauseTitle || run.rootCauseCode">
                            {{ run.rootCauseTitle || run.rootCauseCode }}
                          </span>
                          <div class="cell-sub"><code>{{ run.rootCauseCode }}</code></div>
                        </template>
                        <template v-else-if="run.failureCode">
                          <code class="failure-code">{{ run.failureCode }}</code>
                        </template>
                        <template v-else>
                          <span class="muted">—</span>
                        </template>
                        <div v-if="run.errorMessage" class="cell-sub error-text" :title="run.errorMessage">
                          {{ run.errorMessage }}
                        </div>
                      </td>
                      <td>{{ formatDuration(run.durationMs) }}</td>
                      <td>{{ formatTokens(run.totalTokens) }}</td>
                      <td>
                        <el-tooltip :content="runActionTip(run)" placement="top">
                          <span>{{ runActionText(run) }}</span>
                        </el-tooltip>
                      </td>
                      <td>{{ run.pendingApprovals || '—' }}</td>
                      <td class="actions-cell">
                        <el-button link type="primary" size="small" @click.stop="openRun(run.id, run.attemptNo)">
                          查看 / 诊断
                        </el-button>
                      </td>
                    </tr>
                    <tr v-if="!pagedRuns.length">
                      <td colspan="11" class="empty-cell">
                        <template v-if="loadingRuns">加载中…</template>
                        <template v-else-if="runsError">明细加载失败，请点击右上角刷新重试</template>
                        <template v-else-if="runFilterActive">
                          当前筛选条件下无运行记录（近 {{ days }} 天）。
                          <el-button link type="primary" size="small" @click="resetRunFilters">重置筛选</el-button>
                        </template>
                        <template v-else>近 {{ days }} 天暂无运行数据</template>
                      </td>
                    </tr>
                  </tbody>
                </table>
              </div>
              <div v-if="runs.length" class="pager">
                <span class="pager-info">
                  第 {{ runPage }} / {{ runTotalPages }} 页 · 共 {{ runs.length }} 条 · 每页 {{ runPageSize }} 条
                </span>
                <el-pagination
                  v-model:current-page="runPage"
                  v-model:page-size="runPageSize"
                  :total="runs.length"
                  :page-sizes="[20, 50, 100]"
                  layout="sizes, prev, pager, next"
                  size="small"
                  background
                />
              </div>
            </section>

            <MonitorOfflinePlaceholder class="section-gap" variant="overview" />
          </template>
          <div v-else class="empty-box">汇总数据加载失败，请点击右上角刷新重试。</div>
        </div>
      </el-tab-pane>

      <!-- 页签 2：闭环与基线 -->
      <el-tab-pane label="闭环与基线" name="loop">
        <div class="tab-body">
          <div ref="incidentSectionRef">
            <MonitorIncidentPanel
              :incidents="incidents"
              :loading="loadingIncidents"
              :error="incidentsError"
              :scenario-options="scenarioOptions"
              :status-filter="incidentStatusFilter"
              :scenario-filter="scenario"
              @update:status-filter="incidentStatusFilter = $event"
              @update:scenario-filter="scenario = $event"
              @refresh="handleLoopRefresh"
              @open-run="openRun"
            />
          </div>

          <div ref="reviewSectionRef" class="section-gap">
            <MonitorReviewQueue
              :queue="reviewQueue"
              :evaluation="evaluation"
              :loading="loadingQueue"
              :error="queueError"
              @review="openReview"
              @open-run="openRun"
            />
          </div>

          <div class="section-gap">
            <MonitorDefinitionCatalog
              :definitions="definitions"
              :loading="loadingDefinitions"
              :error="definitionsError"
            />
          </div>

          <MonitorOfflinePlaceholder class="section-gap" variant="loop" />
        </div>
      </el-tab-pane>
    </el-tabs>

    <AgentRunDrawer
      v-model="drawerOpen"
      :run-id="selectedRunId"
      :attempt-no="selectedAttemptNo"
      :reload-key="drawerReloadKey"
      @refresh="handleDrawerRefresh"
      @review="openReview"
    />

    <MonitorReviewDialog v-model="reviewDialogVisible" :assessment="reviewTarget" @done="handleReviewDone" />
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { agentMonitorApi } from '@/api/agentMonitor'
import { agentEvalApi } from '@/api/agentEval'
import {
  buildAgentMonitorExport,
  downloadAgentMonitorExport,
  type AgentMonitorExportFormat,
} from '@/utils/agentMonitorExport'
import type {
  AgentMonitorFailure,
  AgentMonitorRun,
  AgentMonitorSummary,
} from '@/types/agentMonitor'
import type {
  AgentEvalAssessment,
  AgentEvalDefinition,
  AgentEvalIncident,
  AgentEvalOverview,
  AgentEvalTodo,
} from '@/types/agentEval'
import MonitorKpiCard from '@/components/agent-monitor/MonitorKpiCard.vue'
import MonitorTrendChart from '@/components/agent-monitor/MonitorTrendChart.vue'
import MonitorVerdictBar from '@/components/agent-monitor/MonitorVerdictBar.vue'
import MonitorTodoQueue from '@/components/agent-monitor/MonitorTodoQueue.vue'
import MonitorScenarioQualityCard from '@/components/agent-monitor/MonitorScenarioQualityCard.vue'
import MonitorFailureRootCard from '@/components/agent-monitor/MonitorFailureRootCard.vue'
import MonitorCostCard from '@/components/agent-monitor/MonitorCostCard.vue'
import MonitorIncidentPanel from '@/components/agent-monitor/MonitorIncidentPanel.vue'
import MonitorReviewQueue from '@/components/agent-monitor/MonitorReviewQueue.vue'
import MonitorReviewDialog from '@/components/agent-monitor/MonitorReviewDialog.vue'
import MonitorDefinitionCatalog from '@/components/agent-monitor/MonitorDefinitionCatalog.vue'
import MonitorOfflinePlaceholder from '@/components/agent-monitor/MonitorOfflinePlaceholder.vue'
import AgentRunDrawer from '@/components/agent-monitor/AgentRunDrawer.vue'
import {
  formatCi,
  formatDuration,
  formatPct,
  formatScore,
  formatTime,
  formatTokens,
} from '@/components/agent-monitor/format'
import {
  isControlRun,
  runStatusTagType,
  scenarioLabel,
  scenarioWithCode,
  verdictTagType,
} from '@/components/agent-monitor/labels'

/** 场景静态回落列表；接口失败时仍保证覆盖全部已知场景。 */
const fallbackScenarioOptions = [
  'MAIN_CHAT',
  'ROLEPLAY',
  'PAPER_WAREHOUSE_ANALYST',
  'PAPER_TRADER',
  'PAPER_RESEARCH',
  'PAPER_TRADE_EVALUATOR',
  'PAPER_TRADE_REVIEW',
  'INTERVIEWER',
  'CONTRACT_REVIEW',
  'WORKSPACE_AUDIT',
  'MARKET_ANALYSIS',
]
const scenarioOptions = ref<string[]>([...fallbackScenarioOptions])

/** 运行状态筛选（与后端 status 参数一致）。 */
const runStatusOptions = [
  { value: 'SUCCEEDED', label: 'SUCCEEDED 成功' },
  { value: 'FAILED', label: 'FAILED 失败' },
  { value: 'PAUSED', label: 'PAUSED 暂停' },
  { value: 'WAITING_APPROVAL', label: 'WAITING_APPROVAL 等待审批' },
  { value: 'BUDGET_EXHAUSTED', label: 'BUDGET_EXHAUSTED 预算耗尽' },
  { value: 'CANCELLED', label: 'CANCELLED 已取消' },
]

/** 质量筛选（与后端 quality 参数一致）。 */
const qualityOptions = [
  { value: 'EVALUATED', label: 'EVALUATED 已评估' },
  { value: 'PASS', label: 'PASS 通过' },
  { value: 'WARN', label: 'WARN 警告' },
  { value: 'FAIL', label: 'FAIL 不通过' },
  { value: 'SKIPPED', label: 'SKIPPED 跳过' },
  { value: 'UNKNOWN', label: 'UNKNOWN 未知' },
  { value: 'UNASSESSED', label: 'UNASSESSED 未评估' },
]

/** 复核筛选（与后端 review 参数一致）。 */
const reviewOptions = [
  { value: 'PENDING', label: 'PENDING 待复核' },
  { value: 'DONE', label: 'DONE 已复核' },
  { value: 'NONE', label: 'NONE 未抽检' },
]

/** 顶部窗口 / 场景筛选（作用于汇总、明细与事故台账）。 */
const days = ref(7)
const scenario = ref('')
const activeTab = ref<'overview' | 'loop'>('overview')

/** 明细列筛选（仅作用于 /runs，不改变结论条）。 */
const status = ref('')
const rootCauseFilter = ref('')
const qualityFilter = ref('')
const reviewFilter = ref('')

/** 数据源。 */
const summary = ref<AgentMonitorSummary | null>(null)
const runs = ref<AgentMonitorRun[]>([])
const incidents = ref<AgentEvalIncident[]>([])
const reviewQueue = ref<AgentEvalAssessment[]>([])
const definitions = ref<AgentEvalDefinition[]>([])

/** 各数据源加载态与错误。 */
const loadingSummary = ref(false)
const exporting = ref(false)
const loadingRuns = ref(false)
const loadingIncidents = ref(false)
const loadingQueue = ref(false)
const loadingDefinitions = ref(false)
const summaryError = ref('')
const runsError = ref('')
const incidentsError = ref('')
const queueError = ref('')
const definitionsError = ref('')

/** 事故台账状态筛选（场景复用顶部 scenario）。 */
const incidentStatusFilter = ref('')

/** 明细本地分页。 */
const runPage = ref(1)
const runPageSize = ref(20)

/** 诊断抽屉与复核弹窗。 */
const drawerOpen = ref(false)
const selectedRunId = ref('')
const selectedAttemptNo = ref<number | null>(null)
const drawerReloadKey = ref(0)
const reviewDialogVisible = ref(false)
const reviewTarget = ref<AgentEvalAssessment | null>(null)

/** 页内锚点（待办 / 结论条点击定位）。 */
const qualitySectionRef = ref<HTMLElement | null>(null)
const costSectionRef = ref<HTMLElement | null>(null)
const incidentSectionRef = ref<HTMLElement | null>(null)
const reviewSectionRef = ref<HTMLElement | null>(null)

let summarySeq = 0
let runsSeq = 0
let incidentsSeq = 0
let queueSeq = 0
let definitionsSeq = 0

/** 评估概览（可能为 null：评估关闭/旧后端）。 */
const evaluation = computed<AgentEvalOverview | null>(() => summary.value?.evaluation ?? null)

/** 顶栏刷新按钮加载态。 */
const refreshing = computed(
  () => loadingSummary.value || loadingRuns.value || loadingIncidents.value || loadingQueue.value || loadingDefinitions.value,
)

/** 终态总数（成功率分母）；旧后端缺少新计数时按已知字段兜底。 */
const terminalCount = computed(() => {
  const t = summary.value?.totals
  if (!t) return 0
  return (t.succeeded ?? 0) + (t.failed ?? 0) + (t.cancelled ?? 0) + (t.budgetExhausted ?? 0)
})

/** 统计窗口文案；旧后端无 window 字段时隐藏。 */
const windowInfo = computed(() => {
  const w = summary.value?.window
  if (!w || !w.from || !w.to) return ''
  return `统计窗口 ${w.from} ~ ${w.to}（${w.zone || 'Asia/Shanghai'}）`
})

/** 成功率分母：优先后端 successRateN，旧后端回退终态数。 */
const successRateN = computed(() => summary.value?.metrics.successRateN ?? terminalCount.value)

/** 动作步 / 工具 KPI 主值（旧后端字段缺失时兜底 0）。 */
const actionKpiValue = computed(() => {
  const m = summary.value?.metrics
  return `${m?.actionSteps ?? 0} · ${m?.tools ?? 0}`
})

/** 动作步 / 工具 KPI 副标题。 */
const actionKpiSub = computed(() => {
  const m = summary.value?.metrics
  return `模型调用 ${m?.modelCalls ?? 0} · ToolCalls ${m?.toolCalls ?? 0} · Span ${m?.spanCount ?? 0}`
})

/** 失败 / 待处理 KPI 副标题。 */
const failedKpiSub = computed(() => {
  const t = summary.value?.totals
  return `预算耗尽 ${t?.budgetExhausted ?? 0} · 暂停 ${t?.paused ?? 0} · 待审批 ${t?.pendingApprovals ?? 0}`
})

/** 成功率 KPI 文案：null 显示样本不足。 */
const successKpiValue = computed(() => {
  const rate = summary.value?.metrics.successRate
  if (rate === null || rate === undefined) return '样本不足'
  return formatPct(rate)
})

/** 成功率 KPI 色调。 */
const successKpiTone = computed<'default' | 'good' | 'warn' | 'bad'>(() => {
  const rate = summary.value?.metrics.successRate
  if (rate === null || rate === undefined) return 'default'
  if (rate >= 0.9) return 'good'
  if (rate >= 0.75) return 'warn'
  return 'bad'
})

/** Token KPI：生成 / 评估分开展示。 */
const tokenKpiValue = computed(() => {
  const s = summary.value
  if (!s) return '—'
  const cost = s.evaluation?.cost
  if (!cost) return `${formatTokens(s.metrics.totalTokens)} / —`
  return `${formatTokens(cost.generationTokens)} / ${formatTokens(cost.evalTokens)}`
})

/** 耗时口径中文说明。 */
const durationBasisText = computed(() => {
  const basis = summary.value?.metrics.durationBasis ?? ''
  const map: Record<string, string> = {
    ELAPSED: '执行耗时',
    WALL_CLOCK: '墙钟',
    MIXED: '混合口径',
    NONE: '无样本',
  }
  return map[basis] ?? (basis || '—')
})

/** 根因筛选选项：汇总失败 Top + 当前明细中出现的非控制类根因。 */
const rootCauseOptions = computed<Array<{ value: string; label: string }>>(() => {
  const map = new Map<string, string>()
  for (const item of summary.value?.failures ?? []) {
    if (item.rootCauseCode) map.set(item.rootCauseCode, item.reason || item.rootCauseCode)
  }
  for (const run of runs.value) {
    if (run.rootCauseCode && !isControlRun(run) && !map.has(run.rootCauseCode)) {
      map.set(run.rootCauseCode, run.rootCauseTitle || run.rootCauseCode)
    }
  }
  const selected = rootCauseFilter.value
  if (selected && !map.has(selected)) map.set(selected, selected)
  return [...map.entries()].map(([value, label]) => ({ value, label }))
})

/** 当前根因筛选的展示名。 */
const rootCauseLabel = computed(() => {
  const selected = rootCauseFilter.value
  if (!selected) return ''
  return rootCauseOptions.value.find((item) => item.value === selected)?.label ?? selected
})

/** 明细是否存在筛选。 */
const runFilterActive = computed(
  () => !!(status.value || rootCauseFilter.value || qualityFilter.value || reviewFilter.value),
)

/** 明细总页数。 */
const runTotalPages = computed(() => Math.max(1, Math.ceil(runs.value.length / runPageSize.value)))

/** 当前页明细。 */
const pagedRuns = computed(() => {
  const start = (runPage.value - 1) * runPageSize.value
  return runs.value.slice(start, start + runPageSize.value)
})

/** 提取错误文案。 */
function errorText(error: unknown, fallback: string): string {
  if (error instanceof Error && error.message) return error.message
  if (typeof error === 'string' && error) return error
  return fallback
}

/** 运行明细质量单元格 tooltip。 */
function qualityTip(run: AgentMonitorRun): string {
  const parts: string[] = []
  if (run.qualityVerdict === 'SKIPPED') {
    if (run.qualitySkipReason) parts.push(`跳过原因：${run.qualitySkipReason}`)
    else parts.push('质量评估跳过')
  }
  if (run.qualityDefinitionId) parts.push(`定义：${run.qualityDefinitionId}`)
  if (run.reviewStatus === 'PENDING') parts.push('待人工复核')
  return parts.join(' · ')
}

/** 场景成功率分母展示（旧后端无 successRateN 时省略）。 */
function scenarioRateN(item: { successRateN?: number | null }): string {
  return item.successRateN === null || item.successRateN === undefined ? '' : `（n=${item.successRateN}）`
}

/** 明细行动作步 / 工具文案。 */
function runActionText(run: AgentMonitorRun): string {
  return `${run.actionSteps ?? 0} 步 / ${run.toolCount ?? 0} 工具`
}

/** 明细行动作步 tooltip（模型调用 / Span）。 */
function runActionTip(run: AgentMonitorRun): string {
  return `模型调用 ${run.modelCalls ?? 0} · Span ${run.spanCount ?? 0}`
}

/** 场景条宽度。 */
function scenarioWidth(count: number): number {
  const max = Math.max(1, ...(summary.value?.scenarios ?? []).map((item) => item.runs))
  return Math.max(6, Math.round((count / max) * 100))
}

/** 场景成功率颜色。 */
function scenarioColor(rate: number | null): string {
  if (rate === null) return '#cbd5e1'
  if (rate >= 0.95) return '#4ade80'
  if (rate >= 0.85) return '#60a5fa'
  return '#fbbf24'
}

/** 加载汇总（运行口径 + 评估概览）。 */
async function loadSummary() {
  const seq = ++summarySeq
  loadingSummary.value = true
  summaryError.value = ''
  try {
    const data = await agentMonitorApi.summary(days.value, scenario.value || undefined)
    if (seq !== summarySeq) return
    summary.value = data
  } catch (error) {
    if (seq !== summarySeq) return
    summaryError.value = errorText(error, 'Agent 运行与评估汇总加载失败')
  } finally {
    if (seq === summarySeq) loadingSummary.value = false
  }
}

/** 加载运行明细（服务端应用全部列筛选）。 */
async function loadRuns() {
  const seq = ++runsSeq
  loadingRuns.value = true
  runsError.value = ''
  try {
    const data = await agentMonitorApi.runs({
      days: days.value,
      scenario: scenario.value || undefined,
      status: status.value || undefined,
      rootCause: rootCauseFilter.value || undefined,
      quality: qualityFilter.value || undefined,
      review: reviewFilter.value || undefined,
      limit: 200,
    })
    if (seq !== runsSeq) return
    runs.value = Array.isArray(data) ? data : []
    const maxPage = Math.max(1, Math.ceil(runs.value.length / runPageSize.value))
    if (runPage.value > maxPage) runPage.value = maxPage
  } catch (error) {
    if (seq !== runsSeq) return
    runsError.value = errorText(error, '运行明细加载失败')
  } finally {
    if (seq === runsSeq) loadingRuns.value = false
  }
}

/** 加载事故台账（状态 + 顶部场景）。 */
async function loadIncidents() {
  const seq = ++incidentsSeq
  loadingIncidents.value = true
  incidentsError.value = ''
  try {
    const data = await agentEvalApi.incidents({
      status: incidentStatusFilter.value || undefined,
      scenario: scenario.value || undefined,
      limit: 200,
    })
    if (seq !== incidentsSeq) return
    incidents.value = Array.isArray(data) ? data : []
  } catch (error) {
    if (seq !== incidentsSeq) return
    incidentsError.value = errorText(error, '事故台账加载失败')
  } finally {
    if (seq === incidentsSeq) loadingIncidents.value = false
  }
}

/** 加载人工复核队列（全局待复核，最久等待在前）。 */
async function loadQueue() {
  const seq = ++queueSeq
  loadingQueue.value = true
  queueError.value = ''
  try {
    const data = await agentEvalApi.reviewQueue()
    if (seq !== queueSeq) return
    reviewQueue.value = Array.isArray(data) ? data : []
  } catch (error) {
    if (seq !== queueSeq) return
    queueError.value = errorText(error, '人工复核队列加载失败')
  } finally {
    if (seq === queueSeq) loadingQueue.value = false
  }
}

/** 加载评估定义目录（只读）。 */
async function loadDefinitions() {
  const seq = ++definitionsSeq
  loadingDefinitions.value = true
  definitionsError.value = ''
  try {
    const data = await agentEvalApi.definitions()
    if (seq !== definitionsSeq) return
    definitions.value = Array.isArray(data) ? data : []
  } catch (error) {
    if (seq !== definitionsSeq) return
    definitionsError.value = errorText(error, '评估定义目录加载失败')
  } finally {
    if (seq === definitionsSeq) loadingDefinitions.value = false
  }
}

/** 刷新汇总 / 明细 / 事故 / 复核队列（不重载静态定义目录）。 */
async function refreshAll() {
  await Promise.allSettled([loadSummary(), loadRuns(), loadIncidents(), loadQueue()])
}

/** 手动刷新：额外重载定义目录。 */
async function refresh() {
  await Promise.allSettled([loadSummary(), loadRuns(), loadIncidents(), loadQueue(), loadDefinitions()])
}

/** 导出当前看板快照：HTML 看板 / JSON 数据包 / CSV 运行明细。 */
function onExport(format: AgentMonitorExportFormat) {
  if (!summary.value && runs.value.length === 0) {
    ElMessage.warning('暂无可导出的数据')
    return
  }
  exporting.value = true
  try {
    const file = buildAgentMonitorExport({
      days: days.value,
      scenario: scenario.value,
      filters: {
        status: status.value || undefined,
        rootCause: rootCauseFilter.value || undefined,
        quality: qualityFilter.value || undefined,
        review: reviewFilter.value || undefined,
      },
      summary: summary.value,
      runs: runs.value,
      incidents: incidents.value,
      reviewQueue: reviewQueue.value,
      definitions: definitions.value,
    }, format)
    downloadAgentMonitorExport(file)
    ElMessage.success(`已导出 ${file.filename}`)
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '导出失败')
  } finally {
    exporting.value = false
  }
}

/** 用后端场景目录刷新筛选器；与静态列表合并，保证已知场景可选。 */
async function loadScenarioOptions() {
  try {
    const options = await agentMonitorApi.scenarios()
    const ids = options.map((item) => item.id).filter(Boolean)
    if (ids.length) scenarioOptions.value = [...new Set([...ids, ...fallbackScenarioOptions])]
  } catch {
    // 目录接口不可用时沿用 fallbackScenarioOptions
  }
}

/** 重置明细列筛选。 */
function resetRunFilters() {
  status.value = ''
  rootCauseFilter.value = ''
  qualityFilter.value = ''
  reviewFilter.value = ''
  runPage.value = 1
}

/** 打开 Run 诊断抽屉；attemptNo 优先取调用方，其次从当前明细补全。 */
function openRun(runId: string, attemptNo?: number | null) {
  if (!runId) return
  const matched = runs.value.find((item) => item.id === runId)
  selectedRunId.value = runId
  selectedAttemptNo.value = attemptNo ?? matched?.attemptNo ?? null
  drawerOpen.value = true
}

/** 点击失败根因行：设置根因过滤（重置冲突筛选）并打开最近失败 Run 抽屉。 */
function handleFailureSelect(failure: AgentMonitorFailure) {
  const code = failure.rootCauseCode || failure.code
  if (!code) return
  rootCauseFilter.value = code
  status.value = ''
  qualityFilter.value = ''
  reviewFilter.value = ''
  runPage.value = 1
  activeTab.value = 'overview'
  if (failure.latestRunId) openRun(failure.latestRunId)
}

/** 打开人工复核弹窗。 */
function openReview(assessment: AgentEvalAssessment) {
  reviewTarget.value = assessment
  reviewDialogVisible.value = true
}

/** 抽屉内操作（转用例 / 状态流转 / 复核等）后：刷新全部看板数据并重载抽屉。 */
async function handleDrawerRefresh() {
  await refreshAll()
  drawerReloadKey.value += 1
}

/** 闭环页签动作（回填 / 状态流转 / 转用例）后刷新。 */
async function handleLoopRefresh() {
  await refreshAll()
  if (drawerOpen.value) drawerReloadKey.value += 1
}

/** 人工复核提交成功：刷新全部数据并同步抽屉。 */
async function handleReviewDone() {
  await refreshAll()
  if (drawerOpen.value) drawerReloadKey.value += 1
}

/** 平滑滚动到页内锚点。 */
function scrollToAnchor(el: HTMLElement | null) {
  if (el) el.scrollIntoView({ behavior: 'smooth', block: 'start' })
}

/** 按目标切换页签并滚动到对应模块（待办 / 结论条 / 告警共用）。 */
async function focusTarget(target: string) {
  if (target === 'reviews' || target === 'incidents') {
    activeTab.value = 'loop'
    await nextTick()
    scrollToAnchor(target === 'reviews' ? reviewSectionRef.value : incidentSectionRef.value)
    return
  }
  activeTab.value = 'overview'
  await nextTick()
  scrollToAnchor(target === 'cost' ? costSectionRef.value : qualitySectionRef.value)
}

/** 待我处理点击：EVAL_FAILED 固定定位复核队列，其余按 target 跳转。 */
function handleTodoSelect(todo: AgentEvalTodo) {
  const target = todo.type === 'EVAL_FAILED' ? 'reviews' : todo.target
  void focusTarget(target || 'quality')
}

watch([days, scenario], () => {
  runPage.value = 1
  void refreshAll()
})

watch([status, rootCauseFilter, qualityFilter, reviewFilter], () => {
  runPage.value = 1
  void loadRuns()
})

watch(incidentStatusFilter, () => {
  void loadIncidents()
})

watch(runPageSize, () => {
  runPage.value = 1
})

onMounted(() => {
  void loadScenarioOptions()
  void refresh()
})
</script>

<style scoped lang="less">
.agent-monitor { height: 100%; overflow: auto; padding: 16px 20px 26px; background: #f8fafc; }
.page-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 16px; margin-bottom: 10px; flex-wrap: wrap; }
.page-head h1 { margin: 0; font-size: 22px; color: #1e3a8a; letter-spacing: -0.3px; }
.page-head p { margin: 3px 0 0; color: #64748b; font-size: 12px; line-height: 1.5; }
.actions { display: flex; align-items: center; gap: 8px; }
.seg { display: inline-flex; border: 1px solid #e2e8f0; border-radius: 6px; overflow: hidden; }
.seg button { border: 0; border-right: 1px solid #e2e8f0; background: #fff; padding: 5px 11px; font: 12px inherit; cursor: pointer; color: #475569; }
.seg button:last-child { border-right: 0; }
.seg button.on { background: #eff6ff; color: #2563eb; font-weight: 600; }
.filters { display: flex; align-items: center; gap: 10px; margin-bottom: 9px; flex-wrap: wrap; }
.window-info { color: #64748b; font-size: 11px; }
.hint { margin-left: auto; color: #94a3b8; font-size: 11px; }
.alert { margin-bottom: 9px; }
.readonly-strip { background: #eff6ff; border: 1px solid #bfdbfe; color: #1d4ed8; border-radius: 6px; padding: 5px 10px; font-size: 11px; line-height: 1.55; margin-bottom: 9px; }
.readonly-strip b { font-weight: 700; }
.page-tabs :deep(.el-tabs__header) { margin-bottom: 10px; }
.page-tabs :deep(.el-tabs__item) { font-size: 13px; height: 34px; line-height: 34px; font-weight: 600; }
.page-tabs :deep(.el-tabs__content) { overflow: visible; }
.tab-body { display: flex; flex-direction: column; gap: 0; }
.loading-box { min-height: 280px; }
.empty-box { padding: 26px; text-align: center; color: #94a3b8; font-size: 12px; background: #fff; border: 1px dashed #cbd5e1; border-radius: 8px; }
.kpis { display: grid; grid-template-columns: repeat(6, minmax(0, 1fr)); gap: 9px; margin-bottom: 10px; }
.grid { display: grid; gap: 10px; }
.grid.two { grid-template-columns: 1.55fr 1fr; align-items: stretch; }
.grid-item { min-width: 0; display: flex; flex-direction: column; }
.grid-item > * { flex: 1; }
.section-gap { margin-top: 10px; }
.panel { background: #fff; border: 1px solid #e2e8f0; border-radius: 8px; overflow: hidden; }
.panel > header { display: flex; justify-content: space-between; align-items: center; gap: 8px; padding: 8px 12px; border-bottom: 1px solid #f1f5f9; flex-wrap: wrap; }
.panel-head { display: flex; align-items: baseline; gap: 8px; min-width: 0; flex-wrap: wrap; }
.panel h3 { margin: 0; font-size: 13px; color: #0f172a; }
.panel header span { color: #94a3b8; font-size: 10px; }
.filter-badge { background: #eff6ff; color: #1d4ed8 !important; border: 1px solid #bfdbfe; border-radius: 10px; padding: 1px 8px; font-size: 10px !important; white-space: nowrap; }
.scenario-list { padding: 10px 12px 12px; }
.scenario-row { margin-bottom: 10px; }
.scenario-row:last-child { margin-bottom: 0; }
.scenario-meta { display: flex; justify-content: space-between; gap: 8px; font-size: 11px; margin-bottom: 3px; }
.scenario-meta b { font-weight: 600; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; color: #1e293b; }
.scenario-meta b code { margin-left: 4px; font-size: 9px; color: #94a3b8; background: #f1f5f9; padding: 0 4px; border-radius: 3px; }
.scenario-meta span { color: #64748b; white-space: nowrap; }
.track { height: 7px; background: #f1f5f9; border-radius: 4px; overflow: hidden; }
.track i { display: block; height: 100%; border-radius: 4px; }
.scenario-sub { margin-top: 2px; color: #94a3b8; font-size: 10px; }
.table-panel { margin-top: 0; }
.run-filters { display: flex; align-items: center; gap: 7px; flex-wrap: wrap; padding: 8px 12px; border-bottom: 1px solid #f1f5f9; background: #fcfdff; }
.run-filters .hint { margin-left: auto; }
.option-code { float: right; margin-left: 14px; color: #94a3b8; font-size: 10px; }
.table-alert { margin: 8px 12px 0; }
.table-wrap { overflow: auto; }
.runs-table { width: 100%; border-collapse: collapse; font-size: 11px; min-width: 1240px; }
.runs-table th { text-align: left; background: #f8fafc; padding: 7px 9px; color: #64748b; font-weight: 600; border-bottom: 1px solid #e2e8f0; white-space: nowrap; position: sticky; top: 0; z-index: 1; }
.runs-table td { padding: 7px 9px; border-bottom: 1px solid #f1f5f9; color: #334155; vertical-align: top; }
.runs-table tbody tr { cursor: pointer; }
.runs-table tbody tr:hover td { background: #f8fbff; }
.runs-table td.actions-cell {
  position: sticky;
  right: 0;
  z-index: 1;
  background: #fff;
  box-shadow: -6px 0 8px -6px rgba(15, 23, 42, 0.12);
  min-width: 84px;
}
.runs-table th.actions-col {
  position: sticky;
  top: 0;
  right: 0;
  z-index: 2;
  box-shadow: -6px 0 8px -6px rgba(15, 23, 42, 0.12);
}
.runs-table tbody tr:hover td.actions-cell { background: #f8fbff; }
.scenario-tag { color: #334155; font-size: 11px; font-weight: 600; }
.cell-sub { color: #94a3b8; font-size: 9px; margin-top: 2px; line-height: 1.45; overflow-wrap: anywhere; }
.cell-sub.warn-text { color: #b45309; }
.cell-sub.error-text { color: #b91c1c; max-width: 200px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.biz-cell { max-width: 170px; }
.biz-label { display: inline-block; max-width: 140px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; vertical-align: bottom; color: #334155; }
.biz-cell :deep(.el-tag) { margin-left: 3px; height: 17px; line-height: 15px; padding: 0 4px; font-size: 9px; }
.quality-cell { min-width: 150px; max-width: 210px; }
.quality-cell :deep(.el-tag) { height: 18px; line-height: 16px; padding: 0 5px; font-size: 10px; }
.q-score { margin-left: 4px; font-size: 10px; font-weight: 700; color: #0f172a; }
.pending-tag { margin-left: 4px; }
.root-cell { min-width: 170px; max-width: 240px; }
.root-title { color: #1e293b; font-weight: 600; line-height: 1.45; overflow-wrap: anywhere; }
.root-cell code, .failure-code { font-size: 9px; color: #64748b; background: #f1f5f9; padding: 0 4px; border-radius: 3px; overflow-wrap: anywhere; }
.muted { color: #94a3b8; }
.empty-cell { text-align: center; color: #94a3b8; padding: 26px; }
.pager { display: flex; align-items: center; justify-content: space-between; gap: 10px; flex-wrap: wrap; padding: 8px 12px; border-top: 1px solid #f1f5f9; background: #fcfdff; }
.pager-info { color: #64748b; font-size: 10px; }
@media (max-width: 1280px) {
  .kpis { grid-template-columns: repeat(3, minmax(0, 1fr)); }
}
@media (max-width: 1200px) {
  .grid.two { grid-template-columns: 1fr; }
  .run-filters .hint { margin-left: 0; width: 100%; }
}
@media (max-width: 760px) {
  .agent-monitor { padding: 12px 12px 20px; }
  .kpis { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .hint { margin-left: 0; }
}
</style>
