/** 事故台账共用交互：状态流转（prompt 可填备注）与转回归用例（confirm 二次确认）。 */
import { ElMessage, ElMessageBox } from 'element-plus'
import { agentEvalApi } from '@/api/agentEval'
import type {
  AgentEvalIncident,
  AgentEvalIncidentStatus,
  AgentEvalToCaseResult,
} from '@/types/agentEval'
import { incidentStatusLabel, incidentTransitionLabel } from './labels'

/** 判断 MessageBox 是否因取消/关闭而 reject。 */
function isMessageBoxCancel(error: unknown): boolean {
  if (error === 'cancel' || error === 'close') return true
  return error instanceof Error && (error.message === 'cancel' || error.message === 'close')
}

/** 用于提示的事故标题：优先中文根因标题，其次根因码。 */
function incidentTitle(incident: AgentEvalIncident): string {
  return incident.rootCauseTitle || incident.rootCauseCode || incident.id
}

/**
 * 事故状态流转：弹出可填写备注的确认框（ElMessageBox.prompt），确认后调用后端。
 * 成功返回更新后的事故并提示；取消或失败返回 null（失败提示由 ragClient 统一弹出）。
 */
export async function confirmIncidentTransition(
  incident: AgentEvalIncident,
  target: AgentEvalIncidentStatus | string,
): Promise<AgentEvalIncident | null> {
  const fromLabel = incidentStatusLabel(incident.status)
  const toLabel = incidentStatusLabel(target)
  const actionLabel = incidentTransitionLabel(target)
  let note = ''
  try {
    const { value } = await ElMessageBox.prompt(
      `确认将事故「${incidentTitle(incident)}」从「${fromLabel}」流转为「${toLabel}」？可填写处理备注（可选）。`,
      `确认${actionLabel}`,
      {
        confirmButtonText: '确认流转',
        cancelButtonText: '取消',
        inputType: 'textarea',
        inputPlaceholder: '可选：处理备注（分诊/修复/验证/关闭时建议填写，最多 500 字）',
        inputValidator: (input: string) => !input || input.length <= 500 || '备注最多 500 字',
        type: target === 'WONTFIX' ? 'warning' : 'info',
      },
    )
    note = (value ?? '').trim()
  } catch (error) {
    if (!isMessageBoxCancel(error)) {
      // 非取消异常（极少见）也静默返回，避免重复报错
    }
    return null
  }
  try {
    const updated = await agentEvalApi.transition(incident.id, {
      status: target,
      note: note || undefined,
    })
    ElMessage.success(`事故已流转为「${toLabel}」`)
    return updated
  } catch {
    // ragClient 已统一 ElMessage.error
    return null
  }
}

/**
 * 事故转回归用例：ElMessageBox.confirm 二次确认后调用后端导出。
 * runnable=false 时在成功提示中注明是暂不能机制复现的占位用例。
 */
export async function confirmIncidentToCase(incident: AgentEvalIncident): Promise<AgentEvalToCaseResult | null> {
  try {
    await ElMessageBox.confirm(
      `确认将事故「${incidentTitle(incident)}」转回归用例？将导出用例文件到服务端 inbox 目录，并把事故状态推进为「已复现」（当前状态：${incidentStatusLabel(incident.status)}）。`,
      '转回归用例',
      {
        type: 'warning',
        confirmButtonText: '确认导出',
        cancelButtonText: '取消',
      },
    )
  } catch (error) {
    if (!isMessageBoxCancel(error)) {
      // 忽略非取消异常，仅视为未确认
    }
    return null
  }
  try {
    const result = await agentEvalApi.toCase(incident.id)
    ElMessage.success(
      result.runnable
        ? `已导出：${result.path}`
        : `已导出：${result.path}（占位用例，暂不能机制复现）`,
    )
    return result
  } catch {
    // ragClient 已统一 ElMessage.error
    return null
  }
}
