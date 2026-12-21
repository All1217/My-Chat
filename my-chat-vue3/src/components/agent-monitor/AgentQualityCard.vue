<template>
  <div class="quality-card">
    <div v-if="title" class="quality-title">{{ title }}</div>
    <div v-if="!views.length" class="empty">{{ emptyText }}</div>
    <article v-for="view in views" :key="view.raw.id" class="q-card">
      <div class="q-head">
        <div class="q-title">
          <code class="def-id" :title="`评估定义：${view.raw.definitionId}`">{{ view.raw.definitionId }}</code>
          <el-tag size="small" effect="plain" type="info">{{ familyLabel(view.raw.family) }}</el-tag>
          <el-tag size="small" effect="plain" :type="view.raw.subjectType === 'SESSION' ? 'warning' : 'info'">
            {{ view.raw.subjectType === 'SESSION' ? '会话级' : '运行级' }}
          </el-tag>
          <span class="q-scenario" :title="scenarioWithCode(view.raw.scenario)">{{ scenarioWithCode(view.raw.scenario) }}</span>
        </div>
        <div class="q-verdict">
          <el-tag size="small" :type="verdictTagType(view.verdict)">{{ view.verdict }} {{ verdictLabel(view.verdict) }}</el-tag>
          <span v-if="view.scoreText" class="q-score">得分 {{ view.scoreText }}</span>
          <span v-if="view.normalizedText" class="q-score muted">归一 {{ view.normalizedText }}</span>
          <el-tag v-if="view.canReview" size="small" type="warning" effect="dark">待人工复核</el-tag>
          <el-button v-if="showReviewAction && view.canReview" size="small" type="primary" plain @click="emit('review', view.raw)">
            去复核
          </el-button>
        </div>
      </div>

      <div class="q-meta">
        <span>评审 {{ view.raw.evaluatorType || '—' }}{{ view.raw.evaluatorModel ? ` · ${view.raw.evaluatorModel}` : '' }}</span>
        <span v-if="view.raw.rubricVersion">rubric {{ view.raw.rubricVersion }}</span>
        <span>{{ formatTokens(view.raw.tokens) }} token</span>
        <span v-if="view.raw.elapsedMs">耗时 {{ formatDuration(view.raw.elapsedMs) }}</span>
        <span v-if="view.raw.occurredAt">发生于 {{ formatTime(view.raw.occurredAt) }}</span>
        <span v-if="view.raw.sampleReason">抽样：{{ view.raw.sampleReason }}</span>
        <span v-if="view.raw.humanVerdict">人工 {{ reviewVerdictLabel(view.raw.humanVerdict) }}</span>
      </div>

      <div v-if="view.flags.length" class="q-flags">
        <el-tag
          v-for="flag in view.flags"
          :key="flag"
          size="small"
          type="danger"
          effect="plain"
          :title="flag"
        >{{ flagLabel(flag) }}</el-tag>
      </div>

      <p v-if="view.summary" class="q-text"><b>摘要：</b>{{ view.summary }}</p>
      <p v-if="view.feedback" class="q-text"><b>反馈：</b>{{ view.feedback }}</p>
      <p v-if="view.overallComment" class="q-text"><b>总评：</b>{{ view.overallComment }}</p>
      <p v-if="view.error && view.verdict !== 'UNKNOWN'" class="q-error"><b>错误：</b>{{ view.error }}</p>
      <div v-if="view.finishedReason || view.rounds" class="q-attrs">
        <span v-if="view.finishedReason">结束原因：{{ view.finishedReason }}</span>
        <span v-if="view.rounds">轮次：{{ view.rounds }}</span>
      </div>
      <div v-if="view.grounding" class="q-grounding">{{ view.grounding }}</div>
      <div v-if="view.verdict === 'SKIPPED'" class="q-note skip">
        跳过原因：{{ view.skipReason || '未提供' }}
      </div>
      <div v-if="view.verdict === 'UNKNOWN'" class="q-note unknown">
        未产出评估结果（UNKNOWN）{{ view.error ? `：${view.error}` : '' }}
      </div>

      <div v-if="view.dimensions.length" class="dims">
        <div class="dims-title">维度（{{ view.dimensions.length }}）</div>
        <div class="dim-grid">
          <div v-for="dim in view.dimensions" :key="dim.key" class="dim" :class="{ scored: dim.scored }">
            <div class="dim-head">
              <span class="dim-label">{{ dim.label }}</span>
              <code v-if="dim.key" class="dim-key" :title="`维度 key：${dim.key}`">{{ dim.key }}</code>
              <span v-if="!dim.scored" class="dim-det" :class="dim.detTone">{{ dim.detText }}</span>
              <template v-else>
                <span class="dim-score" :class="dim.scoreTone">{{ dim.scoreText }}</span>
                <span v-if="dim.verified !== null" class="dim-verify" :class="{ ok: dim.verified }">
                  {{ dim.verified ? '证据已核验' : '证据未核验' }}
                </span>
              </template>
            </div>
            <p v-if="dim.comment" class="dim-comment">{{ dim.comment }}</p>
            <div v-if="dim.evidence.length" class="ev-list">
              <div v-for="(ev, ei) in dim.evidence" :key="ei" class="ev">
                <span class="ev-verify" :class="{ ok: ev.verified }">{{ ev.verified ? '✓' : '✗' }}</span>
                <span class="ev-quote">{{ ev.quote || '（无引用内容）' }}</span>
                <span v-if="ev.ref" class="ev-ref">{{ ev.ref }}</span>
              </div>
            </div>
          </div>
        </div>
      </div>

      <div v-if="view.hasReviewBox" class="review-box">
        <div class="review-head">
          <span class="review-title">人工复核</span>
          <el-tag size="small" :type="reviewTagType(view.raw.reviewStatus)" effect="plain">
            {{ reviewStatusLabel(view.raw.reviewStatus) }}
          </el-tag>
          <el-tag v-if="view.raw.humanVerdict" size="small" :type="verdictTagType(view.raw.humanVerdict)">
            {{ view.raw.humanVerdict }} {{ reviewVerdictLabel(view.raw.humanVerdict) }}
          </el-tag>
          <span v-if="view.raw.humanScore !== null && view.raw.humanScore !== undefined" class="review-meta">
            人工分 {{ formatScore(view.raw.humanScore) }}
          </span>
          <span v-if="view.raw.reviewedBy" class="review-meta">复核人 {{ view.raw.reviewedBy }}</span>
          <span v-if="view.raw.reviewedAt" class="review-meta">{{ formatTime(view.raw.reviewedAt) }}</span>
        </div>
        <p v-if="view.raw.humanNote" class="review-note">复核备注：{{ view.raw.humanNote }}</p>
        <div v-if="view.humanTags.length" class="review-tags">
          <span class="review-tags-label">人工标签：</span>
          <el-tag v-for="tag in view.humanTags" :key="tag" size="small" type="info" effect="plain">{{ tag }}</el-tag>
        </div>
      </div>
    </article>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import type {
  AgentEvalAssessment,
  AgentEvalDimension,
  AgentEvalDimensionEvidence,
} from '@/types/agentEval'
import {
  familyLabel,
  flagLabel,
  reviewStatusLabel,
  reviewVerdictLabel,
  scenarioWithCode,
  verdictLabel,
  verdictTagType,
} from './labels'
import { formatDuration, formatScore, formatTime, formatTokens } from './format'

const props = withDefaults(
  defineProps<{
    assessments: AgentEvalAssessment[]
    title?: string
    /** 是否展示「去复核」按钮（复核弹窗内嵌时关闭）。 */
    showReviewAction?: boolean
    emptyText?: string
  }>(),
  { showReviewAction: true, emptyText: '暂无评估记录' },
)
const emit = defineEmits<{ (e: 'review', assessment: AgentEvalAssessment): void }>()

/** 维度视图模型。 */
interface DimensionView {
  key: string
  label: string
  scored: boolean
  detText: string
  detTone: string
  scoreText: string
  scoreTone: string
  comment: string
  verified: boolean | null
  evidence: Array<{ quote: string; verified: boolean; ref: string }>
}

/** 单条评估视图模型。 */
interface AssessmentView {
  raw: AgentEvalAssessment
  verdict: string
  scoreText: string
  normalizedText: string
  summary: string
  feedback: string
  overallComment: string
  error: string
  finishedReason: string
  rounds: string
  grounding: string
  flags: string[]
  humanTags: string[]
  skipReason: string
  dimensions: DimensionView[]
  canReview: boolean
  hasReviewBox: boolean
}

/** 任意值转可读文本（对象退化为 JSON）。 */
function textOf(value: unknown): string {
  if (value === null || value === undefined || value === '') return ''
  if (typeof value === 'string') return value
  if (typeof value === 'number' || typeof value === 'boolean') return String(value)
  if (Array.isArray(value)) return value.map((item) => textOf(item)).filter(Boolean).join('；')
  try {
    return JSON.stringify(value)
  } catch {
    return String(value)
  }
}

/** 读取 attributes 中的文本字段。 */
function attrText(attributes: Record<string, unknown> | null | undefined, key: string): string {
  if (!attributes || typeof attributes !== 'object') return ''
  return textOf(attributes[key])
}

/** 读取 attributes.humanTags。 */
function attrStringList(attributes: Record<string, unknown> | null | undefined, key: string): string[] {
  if (!attributes || typeof attributes !== 'object') return []
  const value = attributes[key]
  if (!Array.isArray(value)) return []
  return value.map((item) => textOf(item)).filter(Boolean)
}

/** 接地事实：attributes.grounding → 一行文案。 */
function buildGrounding(attributes: Record<string, unknown> | null | undefined): string {
  if (!attributes || typeof attributes !== 'object') return ''
  const raw = attributes.grounding
  if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return ''
  const obj = raw as Record<string, unknown>
  const keys = ['knowledgeHits', 'loreHits', 'filteredCount', 'citationsCount', 'guardrailHits']
  if (!keys.some((key) => typeof obj[key] === 'number')) return ''
  const num = (key: string) => (typeof obj[key] === 'number' ? String(obj[key]) : '0')
  let text = `接地：知识命中 ${num('knowledgeHits')} / 世界书 ${num('loreHits')} / 过滤 ${num('filteredCount')} / 引用 ${num('citationsCount')}`
  if (typeof obj.guardrailHits === 'number') text += ` / 护栏命中 ${obj.guardrailHits}`
  return text
}

/** 是否评分型维度（兼容确定性 value 与评分型 score 两种形态）。 */
function isScoredDimension(dim: AgentEvalDimension): boolean {
  if (dim.score !== null && dim.score !== undefined) return true
  if (dim.value !== null && dim.value !== undefined) return false
  return (
    dim.max !== undefined ||
    dim.comment !== undefined ||
    dim.verified !== undefined ||
    (Array.isArray(dim.evidence) && dim.evidence.length > 0) ||
    dim.score === null
  )
}

/** 评分型维度的分数色调。 */
function scoreTone(score: number | null | undefined, max: number | null | undefined): string {
  if (score === null || score === undefined) return 'neutral'
  if (max !== null && max !== undefined && max > 0) {
    const ratio = score / max
    if (ratio >= 0.8) return 'good'
    if (ratio >= 0.6) return 'warn'
    return 'bad'
  }
  if (score >= 4 || score >= 80) return 'good'
  if (score >= 3 || score >= 60) return 'warn'
  return 'bad'
}

/** 构造单条维度视图。 */
function buildDimension(dim: AgentEvalDimension, index: number): DimensionView {
  const scored = isScoredDimension(dim)
  const rawEvidence = Array.isArray(dim.evidence) ? dim.evidence : []
  const evidence = rawEvidence.map((ev: AgentEvalDimensionEvidence) => {
    const parts: string[] = []
    if (ev?.filename) parts.push(ev.filename)
    if (ev?.chunkId) parts.push(`chunk ${ev.chunkId}`)
    if (ev?.stepId) parts.push(`step ${ev.stepId}`)
    return {
      quote: textOf(ev?.quote),
      verified: ev?.verified === true,
      ref: parts.join(' · '),
    }
  })
  // 确定性维度：value 0/1 显示 是/否，null 显示 不适用
  let detText = ''
  let detTone = 'na'
  if (!scored) {
    if (dim.value === null || dim.value === undefined) {
      detText = '不适用'
    } else if (Number(dim.value) === 1) {
      detText = '是'
      detTone = 'on'
    } else {
      detText = '否'
      detTone = 'off'
    }
  }
  const scoreText =
    dim.score === null || dim.score === undefined
      ? '不适用'
      : `${formatScore(dim.score)}${dim.max !== null && dim.max !== undefined ? ` / ${formatScore(dim.max)}` : ''}`
  return {
    key: dim.key || `dim-${index}`,
    label: dim.label || dim.key || `维度 ${index + 1}`,
    scored,
    detText,
    detTone,
    scoreText,
    scoreTone: scoreTone(dim.score, dim.max),
    comment: textOf(dim.comment),
    verified: dim.verified === undefined ? null : dim.verified === true,
    evidence,
  }
}

/** 构造评估视图。 */
function buildView(raw: AgentEvalAssessment): AssessmentView {
  const attributes = raw.attributes ?? {}
  const verdict = raw.verdict || 'UNKNOWN'
  const rawDimensions = Array.isArray(raw.dimensions) ? raw.dimensions : []
  const dimensions: DimensionView[] = []
  rawDimensions.forEach((dim, index) => {
    if (dim && typeof dim === 'object') dimensions.push(buildDimension(dim, index))
  })
  const flags = Array.isArray(raw.flags) ? raw.flags.map((item) => textOf(item)).filter(Boolean) : []
  const humanTags = attrStringList(attributes, 'humanTags')
  const canReview = raw.manualReviewRequired === true && raw.reviewStatus === 'PENDING'
  const hasReviewBox =
    raw.manualReviewRequired === true ||
    (!!raw.reviewStatus && raw.reviewStatus !== 'NONE') ||
    !!raw.humanVerdict ||
    !!raw.humanNote ||
    !!raw.reviewedAt
  return {
    raw,
    verdict,
    scoreText: raw.score === null || raw.score === undefined ? '' : formatScore(raw.score),
    normalizedText:
      raw.normalizedScore === null || raw.normalizedScore === undefined ? '' : formatScore(raw.normalizedScore),
    summary: attrText(attributes, 'summary'),
    feedback: attrText(attributes, 'feedback'),
    overallComment: attrText(attributes, 'overallComment'),
    error: textOf(raw.errorMessage),
    finishedReason: attrText(attributes, 'finishedReason'),
    rounds: attrText(attributes, 'rounds'),
    grounding: buildGrounding(attributes),
    flags,
    humanTags,
    skipReason: textOf(raw.skipReason),
    dimensions,
    canReview,
    hasReviewBox,
  }
}

const views = computed<AssessmentView[]>(() => {
  const list = Array.isArray(props.assessments) ? props.assessments : []
  return list.map((item) => buildView(item))
})

/** 复核状态标签类型。 */
function reviewTagType(status?: string | null): 'success' | 'warning' | 'info' {
  if (status === 'PENDING') return 'warning'
  if (status === 'DONE') return 'success'
  return 'info'
}
</script>

<style scoped lang="less">
.quality-card { display: flex; flex-direction: column; gap: 7px; }
.quality-title { font-size: 12px; font-weight: 700; color: #334155; }
.q-card {
  border: 1px solid #e2e8f0;
  border-radius: 7px;
  padding: 8px 10px;
  background: #fcfdff;
  display: flex;
  flex-direction: column;
  gap: 5px;
  min-width: 0;
}
.q-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 8px; flex-wrap: wrap; }
.q-title { display: flex; align-items: center; flex-wrap: wrap; gap: 5px; min-width: 0; }
.def-id { font-size: 11px; font-weight: 700; color: #1e293b; background: #f1f5f9; padding: 1px 5px; border-radius: 4px; overflow-wrap: anywhere; }
.q-scenario { color: #64748b; font-size: 10px; overflow-wrap: anywhere; }
.q-verdict { display: flex; align-items: center; flex-wrap: wrap; gap: 5px; justify-content: flex-end; }
.q-score { font-size: 11px; font-weight: 700; color: #0f172a; white-space: nowrap; }
.q-score.muted { color: #64748b; font-weight: 500; }
.q-meta { display: flex; flex-wrap: wrap; gap: 2px 9px; color: #64748b; font-size: 10px; line-height: 1.5; }
.q-flags { display: flex; flex-wrap: wrap; gap: 4px; }
.q-flags :deep(.el-tag) { height: 18px; line-height: 16px; padding: 0 5px; font-size: 10px; }
.q-text { margin: 0; color: #334155; font-size: 11px; line-height: 1.6; overflow-wrap: anywhere; white-space: pre-wrap; }
.q-text b { color: #475569; font-weight: 600; }
.q-error { margin: 0; color: #b91c1c; font-size: 11px; line-height: 1.6; overflow-wrap: anywhere; white-space: pre-wrap; }
.q-attrs { display: flex; flex-wrap: wrap; gap: 2px 10px; color: #64748b; font-size: 10px; }
.q-grounding { color: #1d4ed8; background: #eff6ff; border: 1px solid #dbeafe; border-radius: 5px; padding: 3px 7px; font-size: 10px; line-height: 1.5; overflow-wrap: anywhere; }
.q-note { font-size: 10px; line-height: 1.6; border-radius: 5px; padding: 4px 7px; overflow-wrap: anywhere; }
.q-note.skip { color: #64748b; background: #f8fafc; border: 1px solid #e2e8f0; }
.q-note.unknown { color: #b91c1c; background: #fef2f2; border: 1px solid #fecaca; }
.dims { border-top: 1px dashed #e2e8f0; padding-top: 5px; display: flex; flex-direction: column; gap: 4px; }
.dims-title { color: #64748b; font-size: 10px; font-weight: 600; }
.dim-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 5px; }
.dim { border: 1px solid #eef2f6; border-radius: 6px; padding: 4px 6px; background: #fff; display: flex; flex-direction: column; gap: 2px; min-width: 0; }
.dim-head { display: flex; align-items: center; flex-wrap: wrap; gap: 4px; }
.dim-label { font-size: 11px; font-weight: 600; color: #334155; }
.dim-key { font-size: 9px; color: #94a3b8; background: #f8fafc; padding: 0 3px; border-radius: 3px; }
.dim-det { margin-left: auto; font-size: 10px; font-weight: 700; padding: 0 5px; border-radius: 4px; line-height: 16px; }
.dim-det.on { color: #1d4ed8; background: #eff6ff; }
.dim-det.off { color: #64748b; background: #f1f5f9; }
.dim-det.na { color: #94a3b8; background: #f8fafc; }
.dim-score { margin-left: auto; font-size: 11px; font-weight: 700; white-space: nowrap; }
.dim-score.good { color: #15803d; }
.dim-score.warn { color: #b45309; }
.dim-score.bad { color: #b91c1c; }
.dim-score.neutral { color: #64748b; }
.dim-verify { font-size: 9px; color: #b45309; white-space: nowrap; }
.dim-verify.ok { color: #15803d; }
.dim-comment { margin: 0; color: #475569; font-size: 10px; line-height: 1.5; overflow-wrap: anywhere; white-space: pre-wrap; }
.ev-list { display: flex; flex-direction: column; gap: 2px; margin-top: 2px; }
.ev { display: flex; align-items: flex-start; gap: 4px; font-size: 10px; line-height: 1.5; }
.ev-verify { flex: 0 0 auto; color: #b91c1c; font-weight: 700; }
.ev-verify.ok { color: #15803d; }
.ev-quote { flex: 1; color: #475569; overflow-wrap: anywhere; white-space: pre-wrap; }
.ev-ref { flex: 0 0 auto; color: #94a3b8; font-size: 9px; max-width: 46%; overflow-wrap: anywhere; }
.review-box { border: 1px solid #e2e8f0; border-radius: 6px; background: #f8fafc; padding: 6px 8px; display: flex; flex-direction: column; gap: 4px; }
.review-head { display: flex; align-items: center; flex-wrap: wrap; gap: 5px; }
.review-title { font-size: 11px; font-weight: 700; color: #334155; }
.review-meta { color: #64748b; font-size: 10px; }
.review-note { margin: 0; color: #475569; font-size: 10px; line-height: 1.6; overflow-wrap: anywhere; white-space: pre-wrap; }
.review-tags { display: flex; align-items: center; flex-wrap: wrap; gap: 4px; }
.review-tags-label { color: #64748b; font-size: 10px; }
.review-tags :deep(.el-tag) { height: 18px; line-height: 16px; padding: 0 5px; font-size: 10px; }
.empty { padding: 8px 0; color: #94a3b8; font-size: 11px; }
@media (max-width: 760px) {
  .dim-grid { grid-template-columns: 1fr; }
}
</style>
