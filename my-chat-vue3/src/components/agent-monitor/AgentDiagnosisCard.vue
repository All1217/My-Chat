<template>
  <div class="diag-card">
    <template v-if="diagnosis">
      <div v-if="diagnosis.control" class="control-banner">
        <b>控制类 / 等待审批，不计入事故与失败统计</b>
        <span>该 Run 的终态由取消、外部暂停或等待人工审批触发，不是模型/系统失败；到运维入口处理审批或恢复即可。</span>
      </div>

      <div class="diag-head">
        <div class="diag-title">
          <b class="root-title">{{ diagnosis.rootCauseTitle || diagnosis.rootCauseCode || '未归因失败' }}</b>
          <code class="root-code" :title="`根因码：${diagnosis.rootCauseCode}`">{{ diagnosis.rootCauseCode || 'UNKNOWN' }}</code>
          <el-tag size="small" :type="severityTagType(diagnosis.severity)" effect="dark">{{ diagnosis.severity || '—' }}</el-tag>
          <el-tag size="small" type="info" effect="plain">{{ diagnosis.category || 'UNKNOWN' }}</el-tag>
          <el-tag v-if="diagnosis.control" size="small" type="warning" effect="plain">控制类</el-tag>
          <el-tag v-if="diagnosis.degraded" size="small" type="warning" effect="plain">降级</el-tag>
        </div>
        <div class="diag-meta">
          <span>Run 状态 {{ diagnosis.status || run.status || '—' }}</span>
          <span v-if="diagnosis.failureCode">失败码 {{ diagnosis.failureCode }}</span>
          <span>playbook {{ diagnosis.playbookVersion || '—' }}</span>
          <span v-if="originText">{{ originText }}</span>
        </div>
      </div>

      <el-alert
        v-if="diagnosis.historicalLimited"
        type="warning"
        :closable="false"
        show-icon
        title="历史 Run 缺少内部 Trace，根因按错误文案推断；证据与建议以现有错误信息为准。"
        class="diag-alert"
      />

      <div class="diag-cols">
        <div class="diag-box">
          <div class="sec-label">根因解释</div>
          <p class="diag-text">{{ diagnosis.explanation || '暂无解释' }}</p>
        </div>
        <div class="diag-box suggestion">
          <div class="sec-label">建议下一步</div>
          <p class="diag-text">{{ diagnosis.suggestion || '暂无建议' }}</p>
        </div>
      </div>

      <div v-if="diagnosis.errorMessage" class="error-box">
        <span class="sec-label">错误信息</span>
        <p>{{ diagnosis.errorMessage }}</p>
      </div>

      <div class="attempts">
        <div class="sec-head">
          <span class="sec-label">模型调用尝试（{{ diagnosis.attempts.length }}）</span>
          <span class="sec-note">原始输出预览已脱敏、最多 500 字，仅诊断可见</span>
        </div>
        <div v-if="!diagnosis.attempts.length" class="empty-line">无模型调用尝试记录（可能为历史 Run 或未落 MODEL span）。</div>
        <div v-for="(attempt, index) in diagnosis.attempts" :key="`${attempt.attempt}-${index}`" class="attempt">
          <div class="attempt-head">
            <span class="attempt-no">#{{ attempt.attempt }}</span>
            <el-tag v-if="attempt.status" size="small" :type="runStatusTagType(attempt.status)">{{ attempt.status }}</el-tag>
            <el-tag v-if="attempt.failureKind" size="small" type="danger" effect="plain">{{ attempt.failureKind }}</el-tag>
            <span v-if="attempt.modelName" class="attempt-meta">模型 {{ attempt.modelName }}</span>
            <span class="attempt-meta">
              prompt {{ formatTokens(attempt.promptTokens) }} · completion {{ formatTokens(attempt.completionTokens) }}
            </span>
            <span v-if="attempt.elapsedMs !== null && attempt.elapsedMs !== undefined" class="attempt-meta">
              耗时 {{ formatDuration(attempt.elapsedMs) }}
            </span>
            <span v-if="attempt.stepId" class="attempt-meta">step {{ attempt.stepId }}</span>
          </div>
          <p v-if="attempt.error" class="attempt-error">{{ attempt.error }}</p>
          <pre class="raw-preview" :class="{ empty: !attempt.rawOutputPreview }">{{ attempt.rawOutputPreview || '无原始预览' }}</pre>
        </div>
      </div>

      <div class="diag-cols">
        <div class="diag-box">
          <div class="sec-label">证据（{{ diagnosis.evidence.length }}）</div>
          <div v-if="!diagnosis.evidence.length" class="empty-line">无证据条目</div>
          <div v-else class="ev-list">
            <div v-for="(ev, index) in diagnosis.evidence" :key="`${ev.kind}-${ev.ref}-${index}`" class="ev-row">
              <el-tag size="small" type="info" effect="plain">{{ ev.kind || '证据' }}</el-tag>
              <code class="ev-ref">{{ ev.ref || '—' }}</code>
              <span class="ev-summary">{{ ev.summary || '—' }}</span>
            </div>
          </div>
        </div>
        <div class="diag-box">
          <div class="sec-label">复现步骤（{{ diagnosis.reproduce.length }}）</div>
          <div v-if="!diagnosis.reproduce.length" class="empty-line">无复现步骤</div>
          <ol v-else class="reproduce-list">
            <li v-for="(step, index) in diagnosis.reproduce" :key="index">{{ step }}</li>
          </ol>
        </div>
      </div>
    </template>

    <div v-else class="success-state">
      <span class="success-icon">✓</span>
      <div>
        <b>{{ run.status === 'SUCCEEDED' ? '运行成功，无失败诊断' : `当前 Run 状态为 ${run.status || '未知'}，未生成失败诊断` }}</b>
        <p>无根因 / attempt 证据；下方仍会展示质量评估与业务关联。</p>
      </div>
    </div>

    <div v-if="incident" class="incident-box">
      <div class="incident-head">
        <span class="sec-label">关联事故</span>
        <el-tag size="small" :type="incidentStatusTagType(incident.status)" :title="`原码：${incident.status}`">
          {{ incidentStatusLabel(incident.status) }} · {{ incident.status }}
        </el-tag>
        <span class="incident-meta">出现 {{ incident.occurrenceCount }} 次</span>
        <span class="incident-meta">首次 {{ formatTime(incident.firstSeenAt) }} · 最近 {{ formatTime(incident.lastSeenAt) }}</span>
        <span v-if="incident.closedAt" class="incident-meta">关闭 {{ formatTime(incident.closedAt) }}</span>
      </div>
      <div class="incident-grid">
        <div class="kv"><span>事故 ID</span><code>{{ incident.id }}</code></div>
        <div class="kv">
          <span>回归用例</span>
          <span v-if="incident.caseRef" :title="incident.caseRef"><code>{{ caseFileName(incident.caseRef) }}</code></span>
          <span v-else class="muted">尚未导出</span>
        </div>
        <div class="kv"><span>修复备注</span><span class="kv-text">{{ incident.fixNote || '—' }}</span></div>
        <div class="kv">
          <span>验证</span>
          <span class="kv-text">{{ incident.verifiedBy ? `${incident.verifiedBy} · ${formatTime(incident.verifiedAt)}` : '—' }}</span>
        </div>
        <div class="kv"><span>根因</span><span class="kv-text">{{ incident.rootCauseTitle || incident.rootCauseCode }}（{{ incident.rootCauseCode }}）</span></div>
        <div class="kv"><span>指纹</span><code class="fingerprint" :title="incident.fingerprint">{{ incident.fingerprint || '—' }}</code></div>
      </div>
      <div v-if="!diagnosis?.control" class="incident-actions">
        <el-button
          size="small"
          type="primary"
          :loading="busyKey === 'to-case'"
          :disabled="!!busyKey"
          @click="handleToCase"
        >转回归用例</el-button>
        <el-button
          v-for="target in targets"
          :key="target"
          size="small"
          plain
          :type="target === 'WONTFIX' ? 'warning' : 'default'"
          :loading="busyKey === `status:${target}`"
          :disabled="!!busyKey"
          @click="handleTransition(target)"
        >{{ incidentTransitionLabel(target) }}</el-button>
        <span class="actions-hint">操作会二次确认，成功后自动刷新看板与诊断数据。</span>
      </div>
      <div v-else class="actions-hint control-hint">控制类/等待审批不产生事故流转与回归用例操作。</div>
    </div>
    <div v-else-if="diagnosis && !diagnosis.control" class="no-incident">
      尚未生成关联事故：可到「闭环与基线 → 事故台账」回填近 7 天历史失败，或确认评估/事故总开关是否开启。
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import type { AgentRunSummary, RunDiagnosis } from '@/types/agentMonitor'
import type { AgentEvalIncident } from '@/types/agentEval'
import {
  incidentStatusLabel,
  incidentStatusTagType,
  incidentTransitionLabel,
  incidentTransitionTargets,
  runStatusTagType,
  severityTagType,
} from './labels'
import { fileNameFromPath, formatDuration, formatTime, formatTokens } from './format'
import { confirmIncidentToCase, confirmIncidentTransition } from './incidentActions'

const props = defineProps<{
  diagnosis: RunDiagnosis | null
  incident: AgentEvalIncident | null
  run: AgentRunSummary
}>()
const emit = defineEmits<{ (e: 'refresh'): void }>()

const busyKey = ref('')

/** 当前事故可流转到的目标状态。 */
const targets = computed(() => (props.incident ? incidentTransitionTargets(props.incident.status) : []))

/** 根因定位信息：stepId / stepIndex / attempt。 */
const originText = computed(() => {
  const d = props.diagnosis
  if (!d) return ''
  const parts: string[] = []
  if (d.originStepId) parts.push(`originStepId=${d.originStepId}`)
  if (d.originStepIndex !== null && d.originStepIndex !== undefined) parts.push(`stepIndex=${d.originStepIndex}`)
  if (d.originAttempt !== null && d.originAttempt !== undefined) parts.push(`attempt=${d.originAttempt}`)
  return parts.length ? `定位：${parts.join(' · ')}` : ''
})

/** 回归用例文件名。 */
function caseFileName(caseRef?: string | null): string {
  return fileNameFromPath(caseRef)
}

/** 转回归用例：confirm 后调用，成功后刷新。 */
async function handleToCase() {
  if (!props.incident || busyKey.value) return
  busyKey.value = 'to-case'
  try {
    const result = await confirmIncidentToCase(props.incident)
    if (result) emit('refresh')
  } finally {
    busyKey.value = ''
  }
}

/** 状态流转：prompt 确认后调用，成功后刷新。 */
async function handleTransition(target: string) {
  if (!props.incident || busyKey.value) return
  busyKey.value = `status:${target}`
  try {
    const updated = await confirmIncidentTransition(props.incident, target)
    if (updated) emit('refresh')
  } finally {
    busyKey.value = ''
  }
}
</script>

<style scoped lang="less">
.diag-card { display: flex; flex-direction: column; gap: 8px; min-width: 0; }
.control-banner {
  display: flex;
  flex-direction: column;
  gap: 2px;
  background: #fffbeb;
  border: 1px solid #fde68a;
  border-radius: 7px;
  padding: 7px 9px;
  color: #92400e;
  font-size: 11px;
  line-height: 1.6;
}
.control-banner b { font-size: 12px; }
.control-banner span { color: #b45309; font-size: 10px; }
.diag-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 8px; flex-wrap: wrap; }
.diag-title { display: flex; align-items: center; flex-wrap: wrap; gap: 5px; min-width: 0; }
.root-title { font-size: 13px; color: #0f172a; overflow-wrap: anywhere; }
.root-code { font-size: 10px; color: #b91c1c; background: #fef2f2; border: 1px solid #fecaca; padding: 1px 5px; border-radius: 4px; overflow-wrap: anywhere; }
.diag-meta { display: flex; flex-wrap: wrap; gap: 2px 9px; color: #64748b; font-size: 10px; line-height: 1.5; }
.diag-alert :deep(.el-alert) { padding: 5px 9px; }
.diag-alert :deep(.el-alert__title) { font-size: 11px; }
.diag-cols { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 8px; }
.diag-box { border: 1px solid #e2e8f0; border-radius: 7px; padding: 7px 9px; background: #fcfdff; min-width: 0; display: flex; flex-direction: column; gap: 4px; }
.diag-box.suggestion { background: #f0fdf4; border-color: #bbf7d0; }
.sec-label { color: #475569; font-size: 11px; font-weight: 700; }
.sec-note { color: #94a3b8; font-size: 10px; }
.sec-head { display: flex; align-items: baseline; justify-content: space-between; gap: 8px; flex-wrap: wrap; }
.diag-text { margin: 0; color: #334155; font-size: 11px; line-height: 1.65; overflow-wrap: anywhere; white-space: pre-wrap; }
.diag-box.suggestion .diag-text { color: #166534; }
.error-box { border: 1px solid #fecaca; background: #fef2f2; border-radius: 7px; padding: 6px 9px; display: flex; flex-direction: column; gap: 2px; }
.error-box p { margin: 0; color: #b91c1c; font-size: 11px; line-height: 1.6; overflow-wrap: anywhere; white-space: pre-wrap; }
.attempts { border: 1px solid #e2e8f0; border-radius: 7px; padding: 7px 9px; display: flex; flex-direction: column; gap: 6px; min-width: 0; }
.attempt { border: 1px solid #eef2f6; border-radius: 6px; padding: 5px 7px; background: #fff; display: flex; flex-direction: column; gap: 4px; min-width: 0; }
.attempt-head { display: flex; align-items: center; flex-wrap: wrap; gap: 4px 7px; }
.attempt-no { font-size: 11px; font-weight: 800; color: #334155; }
.attempt-meta { color: #64748b; font-size: 10px; white-space: nowrap; }
.attempt-error { margin: 0; color: #b91c1c; font-size: 10px; line-height: 1.5; overflow-wrap: anywhere; white-space: pre-wrap; }
.raw-preview {
  margin: 0;
  font-family: Consolas, 'Courier New', monospace;
  font-size: 10px;
  line-height: 1.55;
  color: #334155;
  background: #f8fafc;
  border: 1px solid #eef2f6;
  border-radius: 5px;
  padding: 5px 7px;
  max-height: 140px;
  overflow: auto;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
.raw-preview.empty { color: #94a3b8; font-style: italic; }
.ev-list { display: flex; flex-direction: column; gap: 4px; }
.ev-row { display: flex; align-items: flex-start; flex-wrap: wrap; gap: 4px; font-size: 10px; line-height: 1.5; }
.ev-ref { color: #64748b; background: #f1f5f9; padding: 0 4px; border-radius: 3px; overflow-wrap: anywhere; }
.ev-summary { flex: 1; min-width: 120px; color: #475569; overflow-wrap: anywhere; }
.reproduce-list { margin: 0; padding-left: 16px; display: flex; flex-direction: column; gap: 2px; }
.reproduce-list li { color: #475569; font-size: 10px; line-height: 1.6; overflow-wrap: anywhere; }
.empty-line { color: #94a3b8; font-size: 10px; padding: 2px 0; }
.success-state {
  display: flex;
  align-items: center;
  gap: 9px;
  background: #f0fdf4;
  border: 1px solid #bbf7d0;
  border-radius: 7px;
  padding: 9px 11px;
}
.success-icon {
  flex: 0 0 22px;
  width: 22px;
  height: 22px;
  line-height: 22px;
  text-align: center;
  border-radius: 50%;
  background: #22c55e;
  color: #fff;
  font-weight: 800;
  font-size: 12px;
}
.success-state b { font-size: 12px; color: #166534; }
.success-state p { margin: 2px 0 0; color: #4d7c0f; font-size: 10px; }
.incident-box { border: 1px solid #e2e8f0; border-radius: 7px; padding: 7px 9px; display: flex; flex-direction: column; gap: 6px; background: #fcfdff; min-width: 0; }
.incident-head { display: flex; align-items: center; flex-wrap: wrap; gap: 5px 8px; }
.incident-meta { color: #64748b; font-size: 10px; }
.incident-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 2px 12px; }
.kv { display: flex; align-items: baseline; gap: 8px; padding: 3px 0; border-bottom: 1px dashed #eef2f6; font-size: 10px; min-width: 0; }
.kv > span:first-child { flex: 0 0 56px; color: #94a3b8; }
.kv code { background: #f1f5f9; padding: 1px 4px; border-radius: 3px; font-size: 10px; color: #334155; overflow-wrap: anywhere; }
.kv-text { color: #334155; overflow-wrap: anywhere; }
.fingerprint { max-width: 100%; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; display: inline-block; vertical-align: bottom; }
.muted { color: #94a3b8; }
.incident-actions { display: flex; align-items: center; flex-wrap: wrap; gap: 6px; padding-top: 2px; }
.incident-actions :deep(.el-button + .el-button) { margin-left: 0; }
.actions-hint { color: #94a3b8; font-size: 10px; }
.actions-hint.control-hint { padding-top: 2px; }
.no-incident { color: #94a3b8; font-size: 10px; line-height: 1.6; background: #f8fafc; border: 1px dashed #e2e8f0; border-radius: 6px; padding: 5px 8px; }
@media (max-width: 820px) {
  .diag-cols, .incident-grid { grid-template-columns: 1fr; }
}
</style>
