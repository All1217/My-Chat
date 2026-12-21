<template>
  <el-dialog
    v-model="visible"
    title="运行诊断"
    width="min(1100px, 92vw)"
    align-center
    append-to-body
    destroy-on-close
    class="agent-run-dialog"
  >
    <div v-loading="loading" class="drawer-body">
      <div v-if="error && !hasContent" class="drawer-error">
        <el-alert type="error" :title="error" :closable="false" />
      </div>

      <template v-else-if="hasContent">
        <el-alert v-if="error" type="warning" :title="error" :closable="false" class="drawer-alert" />

        <template v-if="runInfo">
          <div class="drawer-head">
            <div class="head-main">
              <div class="head-title">
                <b class="scenario-name">{{ scenarioWithCode(runInfo.scenario) }}</b>
                <el-tag size="small" :type="runStatusTagType(runInfo.status)">{{ runInfo.status }}</el-tag>
                <el-tag v-if="runInfo.degraded" size="small" type="warning" effect="plain">降级</el-tag>
                <el-tag v-if="attemptNo && attemptNo > 1" size="small" type="warning" effect="plain">#尝试 {{ attemptNo }}</el-tag>
                <el-tag v-if="primaryQualityInfo" size="small" :type="primaryQualityInfo.tagType">
                  {{ primaryQualityInfo.isSession ? '会话复盘' : '质量' }} {{ primaryQualityInfo.verdict }} {{ primaryQualityInfo.label }}
                </el-tag>
                <span v-if="primaryQualityInfo?.scoreText" class="quality-score">
                  得分 {{ primaryQualityInfo.scoreText }}
                </span>
              </div>
              <div class="head-meta">
                <span class="run-id">Run <code>{{ runInfo.id }}</code></span>
                <el-button link type="primary" size="small" @click="copyRunId">复制</el-button>
                <span>业务引用 <code>{{ runInfo.businessRef || '—' }}</code></span>
                <span>耗时 {{ formatDuration(runDuration) }}</span>
                <span>Token {{ formatTokens(runInfo.totalTokens) }}</span>
                <span v-if="runInfo.profileVersion">Profile {{ runInfo.profileVersion }}</span>
              </div>
              <div class="head-meta muted">
                <span>创建 {{ formatTime(runInfo.createdAt) }}</span>
                <span>完成 {{ formatTime(runInfo.completedAt) }}</span>
                <span v-if="runInfo.currentStep">当前步 {{ runInfo.currentStep }}</span>
                <span v-if="runInfo.conversationId">会话 {{ runInfo.conversationId }}</span>
              </div>
            </div>
            <div class="head-actions">
              <el-button size="small" :loading="loading" @click="load">刷新</el-button>
            </div>
          </div>
          <el-alert
            v-if="runInfo.errorMessage && !diagnosis?.diagnosis?.errorMessage"
            type="error"
            :title="runInfo.errorMessage"
            :closable="false"
            class="drawer-alert"
          />
        </template>

        <div class="section-grid two">
          <section class="drawer-section">
            <h4>输入摘要</h4>
            <p class="summary-text">{{ runInfo?.inputSummary || '—' }}</p>
          </section>
          <section class="drawer-section">
            <h4>输出摘要</h4>
            <p class="summary-text">{{ runInfo?.outputSummary || '—' }}</p>
          </section>
        </div>

        <section class="drawer-section">
          <h4>失败诊断</h4>
          <el-alert
            v-if="diagnosisError"
            type="warning"
            :title="diagnosisError"
            :closable="false"
          />
          <AgentDiagnosisCard
            v-else-if="diagnosis"
            :diagnosis="diagnosis.diagnosis"
            :incident="diagnosis.incident"
            :run="diagnosis.run"
            @refresh="handleDiagnosisRefresh"
          />
          <div v-else-if="!loading" class="empty">暂无诊断数据。</div>
        </section>

        <section class="drawer-section">
          <h4>质量评估</h4>
          <el-alert
            v-if="diagnosisError"
            type="warning"
            title="诊断接口加载失败，质量评估暂不可用；可点击右上角刷新重试。"
            :closable="false"
          />
          <template v-else-if="diagnosis">
            <div v-if="diagnosis.assessments.length" class="sub-block">
              <div class="sub-title">Run 级评估（{{ diagnosis.assessments.length }}）</div>
              <AgentQualityCard :assessments="diagnosis.assessments" @review="emit('review', $event)" />
            </div>
            <div v-else class="quality-empty">暂无 Run 级评估记录（评估未启用、未抽样或 Run 未结束）。</div>
            <div v-if="diagnosis.sessionAssessments.length" class="sub-block session-block">
              <div class="sub-title">角色会话复盘（会话级 · {{ diagnosis.sessionAssessments.length }}）</div>
              <AgentQualityCard :assessments="diagnosis.sessionAssessments" @review="emit('review', $event)" />
            </div>
            <div class="quality-note">
              口径说明：ROLEPLAY 以会话级复盘（SESSION）为主；每 Run 的接地事实记录在确定性评估的 attributes.grounding 中。
            </div>
          </template>
          <div v-else-if="!loading" class="empty">暂无评估数据。</div>
        </section>

        <section class="drawer-section">
          <h4>业务关联</h4>
          <div v-if="!hasBusinessInfo" class="empty">暂无业务关联信息。</div>
          <template v-else>
            <div v-if="links.length" class="link-list">
              <button
                v-for="(link, index) in links"
                :key="`${link.kind}-${link.ref}-${index}`"
                type="button"
                class="link-btn"
                :title="`跳转：${link.route || '无路由'}`"
                @click="goLink(link)"
              >
                <el-tag size="small" type="info" effect="plain">{{ link.kind }}</el-tag>
                <b>{{ link.label }}</b>
                <code>{{ link.ref }}</code>
                <span class="link-route">{{ link.route }} →</span>
              </button>
            </div>
            <div v-if="runInfo?.businessRef" class="kv"><span>业务引用</span><code>{{ runInfo.businessRef }}</code></div>
            <div v-if="businessEntries.length" class="biz-grid">
              <div v-for="[key, value] in businessEntries" :key="key" class="kv">
                <span class="biz-key">{{ key }}</span>
                <span class="kv-text">{{ value }}</span>
              </div>
            </div>
          </template>
        </section>

        <section class="drawer-section">
          <div class="timeline-head">
            <h4>Step / Tool 时间线 <span class="count-note">（{{ filteredTimeline.length }} / {{ timeline.length }}）</span></h4>
            <div class="timeline-filters">
              <el-select v-model="timelineType" clearable placeholder="全部类型" size="small" style="width: 150px">
                <el-option v-for="type in timelineTypes" :key="type" :label="timelineTypeLabel(type)" :value="type" />
              </el-select>
              <label class="failed-switch">
                <el-switch v-model="failedOnly" size="small" />
                <span>仅失败</span>
              </label>
            </div>
          </div>
          <el-alert v-if="error && !detail" type="warning" title="Run 详情接口加载失败，时间线与审批暂不可用" :closable="false" />
          <template v-else>
            <div v-if="!filteredTimeline.length" class="empty">
              {{ timeline.length ? '当前筛选无匹配事件' : '暂无时间线' }}
            </div>
            <div v-else class="timeline">
              <div
                v-for="event in filteredTimeline"
                :key="event.stepId"
                class="timeline-item"
                :class="timelineClass(event)"
              >
                <div class="timeline-title">
                  <el-tag size="small" type="info" effect="plain" :title="`事件类型：${event.type}`">
                    {{ timelineTypeLabel(event.type) }}
                  </el-tag>
                  <b>{{ event.displayName || event.type }}</b>
                  <el-tag size="small" :type="runStatusTagType(event.status)">{{ event.status }}</el-tag>
                  <span class="muted">{{ formatDuration(event.elapsedMs) }}</span>
                </div>
                <div v-if="event.publicSummary" class="timeline-summary">{{ event.publicSummary }}</div>
              </div>
            </div>
          </template>
        </section>

        <section class="drawer-section">
          <h4>审批（{{ detail?.approvals.length ?? 0 }}）</h4>
          <div v-if="!detail" class="empty">审批记录随 Run 详情加载。</div>
          <div v-else-if="!detail.approvals.length" class="empty">无审批记录</div>
          <div v-else class="approval-list">
            <div v-for="approval in detail.approvals" :key="approval.id" class="approval-item">
              <div class="approval-head">
                <el-tag size="small" :type="approval.status === 'PENDING' ? 'warning' : 'info'">{{ approval.status }}</el-tag>
                <b>{{ approval.actionId || '审批' }}</b>
                <span class="muted">请求 {{ formatTime(approval.requestedAt) }}</span>
                <span v-if="approval.decidedBy" class="muted">· 处理人 {{ approval.decidedBy }}</span>
                <span v-if="approval.decidedAt" class="muted">· {{ formatTime(approval.decidedAt) }}</span>
              </div>
              <p>{{ approval.requestSummary || '—' }}</p>
            </div>
          </div>
        </section>

        <div class="readonly-notes">
          <div class="readonly-note">
            只读边界：审批通过/拒绝、Run 取消/恢复不在本页操作；人工复核、事故状态流转与转回归用例均需二次确认，成功后自动刷新看板数据。
          </div>
          <div class="readonly-note">
            诊断脱敏边界：原始输出预览已脱敏、最多 500 字，仅诊断接口可见；公开时间线只使用 <code>/monitor/runs/{id}</code> 的 publicSummary，不展示原始输出、系统提示、完整工具结果与密钥。
          </div>
        </div>
      </template>

      <div v-else-if="!loading" class="empty">暂无运行数据。</div>
    </div>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { agentMonitorApi } from '@/api/agentMonitor'
import type {
  AgentDiagnosisLink,
  AgentMonitorRunDetail,
  AgentMonitorTimelineEvent,
  AgentRunDiagnosis,
} from '@/types/agentMonitor'
import type { AgentEvalAssessment } from '@/types/agentEval'
import AgentDiagnosisCard from './AgentDiagnosisCard.vue'
import AgentQualityCard from './AgentQualityCard.vue'
import {
  runStatusTagType,
  scenarioWithCode,
  verdictLabel,
  verdictTagType,
} from './labels'
import {
  durationBetween,
  formatDuration,
  formatScore,
  formatTime,
  formatTokens,
} from './format'

const props = defineProps<{
  runId?: string | null
  /** 列表行携带的尝试序号（诊断接口不返回，可选展示）。 */
  attemptNo?: number | null
  /** 父级数据刷新版本号；变化时重新加载抽屉。 */
  reloadKey?: number
}>()
const visible = defineModel<boolean>({ default: false })
const emit = defineEmits<{
  (e: 'refresh'): void
  (e: 'review', assessment: AgentEvalAssessment): void
}>()

const router = useRouter()
const loading = ref(false)
const detail = ref<AgentMonitorRunDetail | null>(null)
const diagnosis = ref<AgentRunDiagnosis | null>(null)
const error = ref('')
const diagnosisError = ref('')
const timelineType = ref('')
const failedOnly = ref(false)
const loadedRunId = ref('')
let loadSeq = 0

const hasContent = computed(() => !!detail.value || !!diagnosis.value)
const runInfo = computed(() => diagnosis.value?.run ?? detail.value?.run ?? null)
const links = computed<AgentDiagnosisLink[]>(() => diagnosis.value?.links ?? [])
const timeline = computed<AgentMonitorTimelineEvent[]>(() => detail.value?.timeline ?? [])

/** 顶部质量结论：优先取 Run 级决定性结论，其次任意 Run 级评估，最后会话复盘。 */
const primaryQuality = computed<AgentEvalAssessment | null>(() => {
  const list = diagnosis.value?.assessments ?? []
  const decisive = list.find((item) => item.verdict === 'PASS' || item.verdict === 'WARN' || item.verdict === 'FAIL')
  if (decisive) return decisive
  if (list.length) return list[0]
  return diagnosis.value?.sessionAssessments?.[0] ?? null
})
/** 顶部质量标签渲染信息（避免模板中反复判空）。 */
const primaryQualityInfo = computed(() => {
  const q = primaryQuality.value
  if (!q) return null
  return {
    verdict: q.verdict,
    tagType: verdictTagType(q.verdict),
    label: verdictLabel(q.verdict),
    isSession: !(diagnosis.value?.assessments ?? []).includes(q),
    scoreText: q.score === null || q.score === undefined ? '' : formatScore(q.score),
  }
})

/** Run 耗时：终态优先 completedAt，其次 updatedAt；未终态不展示。 */
const runDuration = computed(() => {
  const run = runInfo.value
  if (!run) return null
  const terminal = ['SUCCEEDED', 'FAILED', 'CANCELLED', 'BUDGET_EXHAUSTED']
  if (run.completedAt) return durationBetween(run.createdAt, run.completedAt)
  if (terminal.includes(run.status)) return durationBetween(run.createdAt, run.updatedAt)
  return null
})

/** 业务摘要键值对（空对象不显示）。 */
const businessEntries = computed<Array<[string, string]>>(() => {
  const summary = diagnosis.value?.businessSummary
  if (!summary || typeof summary !== 'object' || Array.isArray(summary)) return []
  return Object.entries(summary)
    .map(([key, value]) => [key, valueText(value)] as [string, string])
    .filter(([, value]) => value !== '')
})

const hasBusinessInfo = computed(
  () => links.value.length > 0 || !!runInfo.value?.businessRef || businessEntries.value.length > 0,
)

/** 时间线中出现的类型（按固定顺序 + 未知类型）。 */
const timelineTypes = computed<string[]>(() => {
  const present = new Set(timeline.value.map((event) => event.type).filter(Boolean))
  const order = ['WORKFLOW', 'ACTION', 'MODEL', 'TOOL', 'GUARDRAIL', 'HANDOFF', 'EVALUATOR', 'APPROVAL']
  const known = order.filter((type) => present.has(type))
  const unknown = [...present].filter((type) => !order.includes(type)).sort()
  return [...known, ...unknown]
})

/** 过滤后的时间线（类型 + 仅失败）。 */
const filteredTimeline = computed(() => {
  return timeline.value.filter((event) => {
    if (timelineType.value && event.type !== timelineType.value) return false
    if (failedOnly.value && event.status !== 'FAILED') return false
    return true
  })
})

/** 任意值转可读文本。 */
function valueText(value: unknown): string {
  if (value === null || value === undefined) return ''
  if (typeof value === 'string') return value
  if (typeof value === 'number' || typeof value === 'boolean') return String(value)
  if (Array.isArray(value)) return value.map((item) => valueText(item)).filter(Boolean).join('、')
  try {
    return JSON.stringify(value)
  } catch {
    return String(value)
  }
}

/** 时间线类型中文名。 */
function timelineTypeLabel(type: string): string {
  const map: Record<string, string> = {
    WORKFLOW: '工作流',
    ACTION: '动作',
    MODEL: '模型',
    TOOL: '工具',
    GUARDRAIL: '守卫',
    HANDOFF: '交接',
    EVALUATOR: '评估',
    APPROVAL: '审批',
  }
  const label = map[type]
  return label ? `${label} ${type}` : type
}

/** 时间线节点样式类。 */
function timelineClass(event: AgentMonitorTimelineEvent): string {
  if (event.status === 'FAILED') return 'failed'
  if (event.status === 'SKIPPED') return 'skipped'
  if (event.status === 'RUNNING' || event.status === 'PENDING') return 'running'
  return ''
}

/** 错误信息提取。 */
function errorText(reason: unknown, fallback: string): string {
  if (reason instanceof Error && reason.message) return reason.message
  if (typeof reason === 'string' && reason) return reason
  return fallback
}

/** 并行加载 Run 详情与诊断；诊断失败不阻塞详情展示。 */
async function load() {
  if (!visible.value || !props.runId) return
  const runId = props.runId
  const seq = ++loadSeq
  loading.value = true
  error.value = ''
  diagnosisError.value = ''
  if (loadedRunId.value !== runId) {
    detail.value = null
    diagnosis.value = null
    timelineType.value = ''
    failedOnly.value = false
    loadedRunId.value = runId
  }
  try {
    const [detailResult, diagnosisResult] = await Promise.allSettled([
      agentMonitorApi.detail(runId),
      agentMonitorApi.diagnosis(runId),
    ])
    if (seq !== loadSeq) return
    if (detailResult.status === 'fulfilled') {
      detail.value = detailResult.value
    } else {
      detail.value = null
      error.value = errorText(detailResult.reason, '运行详情加载失败')
    }
    if (diagnosisResult.status === 'fulfilled') {
      diagnosis.value = diagnosisResult.value
    } else {
      diagnosis.value = null
      diagnosisError.value = errorText(diagnosisResult.reason, '运行诊断加载失败')
    }
  } finally {
    if (seq === loadSeq) loading.value = false
  }
}

/** 复制 Run ID。 */
async function copyRunId() {
  const id = runInfo.value?.id
  if (!id) return
  try {
    if (navigator.clipboard?.writeText) {
      await navigator.clipboard.writeText(id)
    } else {
      throw new Error('clipboard unavailable')
    }
    ElMessage.success('Run ID 已复制')
  } catch {
    ElMessage.warning('复制失败，请手动选择 Run ID')
  }
}

/** 跳转业务关联路由。 */
function goLink(link: AgentDiagnosisLink) {
  const route = link.route
  if (!route) {
    ElMessage.warning('该关联未提供跳转路由')
    return
  }
  if (/^https?:\/\//i.test(route)) {
    window.open(route, '_blank', 'noopener')
    return
  }
  router.push(route).catch(() => {
    ElMessage.warning(`无法跳转：${route}`)
  })
}

/** 诊断卡内操作成功后：交父级刷新全部数据并重载抽屉。 */
function handleDiagnosisRefresh() {
  emit('refresh')
}

watch(
  [visible, () => props.runId, () => props.reloadKey],
  () => {
    if (visible.value) void load()
  },
  { immediate: true },
)
</script>

<style scoped lang="less">
.agent-run-dialog :deep(.el-dialog__body) {
  max-height: 78vh;
  overflow: auto;
  padding-top: 8px;
}
.drawer-body { min-height: 200px; display: flex; flex-direction: column; gap: 9px; }
.drawer-alert :deep(.el-alert) { padding: 5px 9px; }
.drawer-alert :deep(.el-alert__title) { font-size: 11px; }
.drawer-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 10px;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  padding: 9px 11px;
  background: #fcfdff;
}
.head-main { min-width: 0; display: flex; flex-direction: column; gap: 5px; }
.head-title { display: flex; align-items: center; flex-wrap: wrap; gap: 5px; }
.scenario-name { font-size: 13px; color: #0f172a; }
.quality-score { font-size: 11px; font-weight: 700; color: #0f172a; }
.head-meta { display: flex; align-items: center; flex-wrap: wrap; gap: 2px 10px; color: #64748b; font-size: 10px; line-height: 1.5; }
.head-meta.muted { color: #94a3b8; }
.head-meta code { background: #f1f5f9; padding: 1px 4px; border-radius: 3px; font-size: 10px; color: #334155; overflow-wrap: anywhere; }
.run-id code { font-family: Consolas, 'Courier New', monospace; }
.head-actions { flex: 0 0 auto; }
.section-grid.two { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 8px; }
.drawer-section {
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  padding: 8px 10px 10px;
  background: #fff;
  display: flex;
  flex-direction: column;
  gap: 6px;
  min-width: 0;
}
.drawer-section h4 { margin: 0; font-size: 12px; color: #0f172a; display: flex; align-items: baseline; gap: 5px; flex-wrap: wrap; }
.summary-text { margin: 0; color: #334155; font-size: 11px; line-height: 1.65; white-space: pre-wrap; overflow-wrap: anywhere; max-height: 150px; overflow: auto; }
.sub-block { display: flex; flex-direction: column; gap: 5px; }
.sub-block.session-block { border-top: 1px dashed #e2e8f0; padding-top: 6px; }
.sub-title { color: #475569; font-size: 11px; font-weight: 700; }
.quality-empty { color: #94a3b8; font-size: 11px; padding: 3px 0; }
.quality-note { color: #94a3b8; font-size: 10px; line-height: 1.6; }
.link-list { display: flex; flex-wrap: wrap; gap: 6px; }
.link-btn {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  border: 1px solid #e2e8f0;
  background: #f8fafc;
  border-radius: 7px;
  padding: 5px 8px;
  font: 11px inherit;
  cursor: pointer;
  max-width: 100%;
  text-align: left;
  transition: background 0.15s ease, border-color 0.15s ease;
}
.link-btn:hover { background: #eff6ff; border-color: #93c5fd; }
.link-btn b { color: #1e293b; font-size: 11px; }
.link-btn code { color: #64748b; font-size: 10px; background: #fff; border: 1px solid #e2e8f0; padding: 0 4px; border-radius: 3px; overflow-wrap: anywhere; }
.link-route { color: #2563eb; font-size: 10px; white-space: nowrap; }
.kv { display: flex; align-items: baseline; gap: 8px; padding: 3px 0; border-bottom: 1px dashed #eef2f6; font-size: 11px; min-width: 0; }
.kv:last-child { border-bottom: 0; }
.kv > span:first-child { flex: 0 0 88px; color: #64748b; }
.kv code { background: #f6f8fa; padding: 1px 5px; border-radius: 4px; font-size: 10px; overflow-wrap: anywhere; }
.biz-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 0 12px; }
.biz-key { overflow-wrap: anywhere; }
.kv-text { color: #334155; overflow-wrap: anywhere; white-space: pre-wrap; }
.timeline-head { display: flex; align-items: center; justify-content: space-between; gap: 8px; flex-wrap: wrap; }
.timeline-filters { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.failed-switch { display: inline-flex; align-items: center; gap: 4px; color: #64748b; font-size: 11px; cursor: pointer; }
.count-note { color: #94a3b8; font-size: 10px; font-weight: 400; }
.timeline { border-left: 2px solid #e2e8f0; margin-left: 5px; padding-left: 12px; }
.timeline-item { position: relative; padding: 0 0 11px; }
.timeline-item:last-child { padding-bottom: 2px; }
.timeline-item::before { content: ''; position: absolute; left: -17px; top: 4px; width: 7px; height: 7px; border-radius: 50%; background: #22c55e; }
.timeline-item.failed::before { background: #ef4444; }
.timeline-item.skipped::before { background: #cbd5e1; }
.timeline-item.running::before { background: #3b82f6; }
.timeline-title { display: flex; align-items: center; flex-wrap: wrap; gap: 6px; font-size: 12px; }
.timeline-title b { color: #1e293b; overflow-wrap: anywhere; }
.timeline-summary { color: #64748b; font-size: 11px; margin-top: 3px; white-space: pre-wrap; overflow-wrap: anywhere; }
.approval-list { display: flex; flex-direction: column; gap: 6px; }
.approval-item { border: 1px solid #e2e8f0; border-radius: 7px; padding: 7px 9px; }
.approval-head { display: flex; align-items: center; flex-wrap: wrap; gap: 5px 8px; font-size: 11px; }
.approval-head b { color: #1e293b; }
.approval-item p { margin: 4px 0 0; color: #475569; font-size: 11px; white-space: pre-wrap; overflow-wrap: anywhere; }
.muted { color: #94a3b8; font-size: 10px; }
.empty { color: #94a3b8; font-size: 11px; padding: 4px 0; }
.drawer-error { padding: 8px 0; }
.readonly-notes { display: flex; flex-direction: column; gap: 5px; margin-top: 2px; }
.readonly-note { padding: 7px 10px; background: #f8fafc; border-radius: 6px; color: #94a3b8; font-size: 10px; line-height: 1.65; }
.readonly-note code { background: #eef2f6; padding: 0 4px; border-radius: 3px; font-size: 10px; }
@media (max-width: 820px) {
  .section-grid.two, .biz-grid { grid-template-columns: 1fr; }
}
</style>
