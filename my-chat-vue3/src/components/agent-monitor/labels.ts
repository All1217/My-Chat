/** Agent 运行与评估：场景 / 状态 / 根因等中文文案与标签色。 */
import type { AgentMonitorRun } from '@/types/agentMonitor'

/** 场景中文名（未知场景回落原码）。 */
const SCENARIO_LABELS: Record<string, string> = {
  MAIN_CHAT: '主聊天',
  ROLEPLAY: '角色扮演',
  PAPER_WAREHOUSE_ANALYST: '仓库分析',
  PAPER_TRADER: 'AI 操盘',
  PAPER_RESEARCH: '研究分析',
  PAPER_TRADE_EVALUATOR: '交易评估',
  PAPER_TRADE_REVIEW: '交易复盘',
  INTERVIEWER: 'AI 面试官',
  CONTRACT_REVIEW: '合同审查',
  WORKSPACE_AUDIT: '工作区审计',
  MARKET_ANALYSIS: '市场分析',
}

/** 场景中文名；未知场景直接返回原码。 */
export function scenarioLabel(scenario?: string | null): string {
  if (!scenario) return '未知场景'
  return SCENARIO_LABELS[scenario] ?? scenario
}

/** 场景中文名 + 原码，如「主聊天 · MAIN_CHAT」。 */
export function scenarioWithCode(scenario?: string | null): string {
  if (!scenario) return '未知场景'
  const label = SCENARIO_LABELS[scenario]
  return label ? `${label} · ${scenario}` : scenario
}

/** 事故状态中文名。 */
const INCIDENT_STATUS_LABELS: Record<string, string> = {
  OPEN: '待分诊',
  TRIAGED: '已分诊',
  REPRODUCED: '已复现',
  FIXED: '已修复',
  VERIFIED: '已验证',
  CLOSED: '已关闭',
  WONTFIX: '不修复',
}

/** 事故状态中文名；未知状态返回原码。 */
export function incidentStatusLabel(status?: string | null): string {
  if (!status) return '未知'
  return INCIDENT_STATUS_LABELS[status] ?? status
}

/** 事故状态标签类型。 */
export function incidentStatusTagType(status?: string | null): 'primary' | 'success' | 'info' | 'warning' | 'danger' {
  switch (status) {
    case 'OPEN':
      return 'danger'
    case 'TRIAGED':
    case 'REPRODUCED':
      return 'warning'
    case 'FIXED':
      return 'primary'
    case 'VERIFIED':
      return 'success'
    case 'CLOSED':
    case 'WONTFIX':
      return 'info'
    default:
      return 'info'
  }
}

/** 合法状态流转表（与后端一致）。 */
export const INCIDENT_TRANSITIONS: Record<string, string[]> = {
  OPEN: ['TRIAGED', 'WONTFIX'],
  TRIAGED: ['REPRODUCED', 'FIXED', 'WONTFIX'],
  REPRODUCED: ['FIXED', 'WONTFIX'],
  FIXED: ['VERIFIED', 'WONTFIX'],
  VERIFIED: ['CLOSED', 'FIXED'],
  CLOSED: ['OPEN'],
  WONTFIX: ['OPEN'],
}

/** 按当前状态给出可流转到的目标状态。 */
export function incidentTransitionTargets(status?: string | null): string[] {
  if (!status) return []
  return INCIDENT_TRANSITIONS[status] ?? []
}

/** 状态流转动作文案（按目标状态）。 */
const TRANSITION_LABELS: Record<string, string> = {
  OPEN: '重新打开',
  TRIAGED: '分诊',
  REPRODUCED: '标记已复现',
  FIXED: '标记已修复',
  VERIFIED: '验证通过',
  CLOSED: '关闭',
  WONTFIX: '不修复',
}

/** 状态流转按钮文案（按目标状态）。 */
export function incidentTransitionLabel(target: string): string {
  return TRANSITION_LABELS[target] ?? target
}

/** 评估结论中文名。 */
const VERDICT_LABELS: Record<string, string> = {
  PASS: '通过',
  WARN: '警告',
  FAIL: '不通过',
  SKIPPED: '跳过',
  UNKNOWN: '未知',
  INFO: '信息',
}

/** 评估结论中文名；未知结论返回原码。 */
export function verdictLabel(verdict?: string | null): string {
  if (!verdict) return '未评估'
  return VERDICT_LABELS[verdict] ?? verdict
}

/** 评估结论标签类型：PASS 绿 / WARN 橙 / FAIL 红 / SKIPPED 灰 / UNKNOWN 灰红。 */
export function verdictTagType(verdict?: string | null): 'primary' | 'success' | 'info' | 'warning' | 'danger' {
  switch (verdict) {
    case 'PASS':
      return 'success'
    case 'WARN':
      return 'warning'
    case 'FAIL':
      return 'danger'
    case 'SKIPPED':
      return 'info'
    case 'UNKNOWN':
      return 'danger'
    default:
      return 'info'
  }
}

/** 人工复核结论中文名。 */
const REVIEW_VERDICT_LABELS: Record<string, string> = {
  PASS: '通过',
  FAIL: '不通过',
  UNSURE: '不确定',
}

/** 人工复核结论中文名。 */
export function reviewVerdictLabel(verdict?: string | null): string {
  if (!verdict) return '未复核'
  return REVIEW_VERDICT_LABELS[verdict] ?? verdict
}

/** 人工复核状态中文名。 */
export function reviewStatusLabel(status?: string | null): string {
  switch (status) {
    case 'PENDING':
      return '待复核'
    case 'DONE':
      return '已复核'
    case 'NONE':
      return '未抽检'
    default:
      return status || '未抽检'
  }
}

/** 评估族中文名。 */
const FAMILY_LABELS: Record<string, string> = {
  QUALITY: '质量',
  BUSINESS: '业务',
  RAG: '检索',
  OFFLINE: '离线',
}

/** 评估族中文名。 */
export function familyLabel(family?: string | null): string {
  if (!family) return '未知'
  return FAMILY_LABELS[family] ?? family
}

/** 严重级别标签类型。 */
export function severityTagType(severity?: string | null): 'primary' | 'success' | 'info' | 'warning' | 'danger' {
  switch (severity) {
    case 'HIGH':
    case 'CRITICAL':
      return 'danger'
    case 'MEDIUM':
      return 'warning'
    case 'LOW':
      return 'info'
    default:
      return 'info'
  }
}

/** 评估标记 flags 中文映射（未知保留原码）。 */
export function flagLabel(flag: string): string {
  const map: Record<string, string> = {
    EVIDENCE_UNVERIFIED: '证据未验证',
    LOW_CONFIDENCE: '低置信',
    GUARDRAIL_HIT: '守卫命中',
    JUDGE_FAILED: '评审失败',
    MANUAL_REVIEW_REQUIRED: '需人工复核',
    UNVERIFIED_KNOWLEDGE_REF: '引用未验证',
    UNVERIFIED_KNOWLEDGE_EVIDENCE: '知识证据未验证',
    WEAK_EVIDENCE: '弱证据',
    NO_KNOWLEDGE_CONTEXT: '无知识上下文',
  }
  return map[flag] ?? flag
}

/** Run 状态标签类型。 */
export function runStatusTagType(status?: string | null): 'primary' | 'success' | 'info' | 'warning' | 'danger' {
  if (status === 'SUCCEEDED') return 'success'
  if (status === 'FAILED' || status === 'CANCELLED' || status === 'BUDGET_EXHAUSTED') return 'danger'
  if (status === 'PAUSED' || status === 'WAITING_APPROVAL') return 'warning'
  return 'info'
}

/** 根因码是否控制类（取消 / 外部暂停 / 等待审批），不计入失败与事故。 */
export function isControlRootCause(code?: string | null): boolean {
  if (!code) return false
  return code.startsWith('CONTROL_') || code === 'APPROVAL_PENDING'
}

/** Run 是否控制类/等待审批（不展示为失败根因）。 */
export function isControlRun(
  run: Pick<AgentMonitorRun, 'status' | 'rootCauseCode' | 'failureCode'>,
): boolean {
  if (run.status === 'CANCELLED' || run.status === 'WAITING_APPROVAL') return true
  if (isControlRootCause(run.rootCauseCode)) return true
  // PAUSED 仅 GUARD_PAUSED 属于异常终态；其余暂停（外部信号/未决）按控制类处理
  if (run.status === 'PAUSED' && run.failureCode !== 'GUARD_PAUSED') return true
  return false
}
