<template>
  <section class="incident-panel">
    <header>
      <div class="panel-head">
        <h3>事故台账</h3>
        <span class="panel-sub">异常终态自动建单 · 状态机流转 · 转回归用例 · 只读诊断</span>
      </div>
      <div class="head-actions">
        <el-select
          :model-value="scenarioFilter"
          clearable
          placeholder="全部场景"
          size="small"
          style="width: 168px"
          @change="onScenarioChange"
        >
          <el-option v-for="item in scenarioOptions" :key="item" :label="scenarioWithCode(item)" :value="item" />
        </el-select>
        <el-select
          :model-value="statusFilter"
          clearable
          placeholder="全部状态"
          size="small"
          style="width: 128px"
          @change="onStatusChange"
        >
          <el-option v-for="item in statusOptions" :key="item" :label="incidentStatusLabel(item)" :value="item">
            <span>{{ incidentStatusLabel(item) }}</span>
            <span class="option-code">{{ item }}</span>
          </el-option>
        </el-select>
        <el-button size="small" type="primary" plain :loading="backfilling" @click="handleBackfill">
          回填近 7 天
        </el-button>
      </div>
    </header>

    <div class="panel-hint">
      事故来自 FAILED / BUDGET_EXHAUSTED / GUARD_PAUSED 异常终态；控制类与等待审批不建单。回填会为近 7 天尚未建单的异常 Run 补建事故（幂等）。
    </div>

    <el-alert v-if="error" type="error" :title="error" :closable="false" class="panel-alert" />

    <div v-loading="loading" class="table-wrap">
      <table>
        <thead>
          <tr>
            <th>状态</th>
            <th>根因</th>
            <th>次数</th>
            <th>场景</th>
            <th>最近 Run</th>
            <th>最近出现</th>
            <th>回归用例</th>
            <th class="actions-col">操作</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="incident in incidents" :key="incident.id">
            <td>
              <el-tag
                size="small"
                :type="incidentStatusTagType(incident.status)"
                :title="`原码：${incident.status}${incident.verifiedBy ? ` · 验证人 ${incident.verifiedBy}` : ''}`"
              >{{ incidentStatusLabel(incident.status) }}</el-tag>
              <div class="cell-sub" :title="incident.status">{{ incident.status }}</div>
            </td>
            <td class="root-cell">
              <div class="root-title" :title="incident.explanation || incident.rootCauseTitle">
                {{ incident.rootCauseTitle || incident.rootCauseCode }}
              </div>
              <div class="root-meta">
                <code :title="`根因码：${incident.rootCauseCode}`">{{ incident.rootCauseCode }}</code>
                <el-tag v-if="incident.category" size="small" type="info" effect="plain" :title="`分类：${incident.category}`">
                  {{ incident.category }}
                </el-tag>
                <span v-if="incident.failureCode" class="muted">失败码 {{ incident.failureCode }}</span>
              </div>
              <div v-if="incident.fixNote" class="root-note" :title="incident.fixNote">备注：{{ incident.fixNote }}</div>
            </td>
            <td><span class="count-pill">{{ incident.occurrenceCount }}</span></td>
            <td :title="scenarioWithCode(incident.scenario)">{{ scenarioLabel(incident.scenario) }}</td>
            <td>
              <button
                type="button"
                class="run-link"
                :title="`打开 Run 诊断：${incident.lastRunId || incident.runId}`"
                @click="emit('open-run', incident.lastRunId || incident.runId)"
              >{{ incident.lastRunId || incident.runId }}</button>
            </td>
            <td>
              <div>{{ formatTime(incident.lastSeenAt) }}</div>
              <div class="cell-sub">首次 {{ formatTime(incident.firstSeenAt) }}</div>
            </td>
            <td>
              <code v-if="incident.caseRef" class="case-ref" :title="incident.caseRef">{{ caseFileName(incident.caseRef) }}</code>
              <span v-else class="muted">—</span>
            </td>
            <td class="actions-cell">
              <div class="actions">
                <el-button
                  link
                  type="primary"
                  size="small"
                  @click="emit('open-run', incident.lastRunId || incident.runId)"
                >诊断</el-button>
                <el-button
                  v-if="canToCase(incident)"
                  link
                  type="primary"
                  size="small"
                  :loading="busyKey === `${incident.id}:to-case`"
                  :disabled="!!busyKey"
                  @click="handleToCase(incident)"
                >转用例</el-button>
                <el-button
                  v-for="target in targetsOf(incident)"
                  :key="target"
                  link
                  :type="target === 'WONTFIX' ? 'warning' : 'primary'"
                  size="small"
                  :loading="busyKey === `${incident.id}:${target}`"
                  :disabled="!!busyKey"
                  @click="handleTransition(incident, target)"
                >{{ incidentTransitionLabel(target) }}</el-button>
              </div>
            </td>
          </tr>
          <tr v-if="!incidents.length && !loading">
            <td colspan="8" class="empty-cell">暂无事故台账。可点击「回填近 7 天」从历史异常终态补建；控制类与等待审批不计入事故。</td>
          </tr>
        </tbody>
      </table>
    </div>
  </section>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { agentEvalApi } from '@/api/agentEval'
import type { AgentEvalIncident } from '@/types/agentEval'
import {
  incidentStatusLabel,
  incidentStatusTagType,
  incidentTransitionLabel,
  incidentTransitionTargets,
  scenarioLabel,
  scenarioWithCode,
} from './labels'
import { fileNameFromPath, formatTime } from './format'
import { confirmIncidentToCase, confirmIncidentTransition } from './incidentActions'

defineProps<{
  incidents: AgentEvalIncident[]
  loading?: boolean
  error?: string
  scenarioOptions: string[]
  statusFilter: string
  scenarioFilter: string
}>()
const emit = defineEmits<{
  (e: 'update:statusFilter', value: string): void
  (e: 'update:scenarioFilter', value: string): void
  (e: 'refresh'): void
  (e: 'open-run', runId: string): void
}>()

const statusOptions = ['OPEN', 'TRIAGED', 'REPRODUCED', 'FIXED', 'VERIFIED', 'CLOSED', 'WONTFIX']
const backfilling = ref(false)
const busyKey = ref('')

/** 场景筛选变化（清空时回传空串）。 */
function onScenarioChange(value: string | undefined) {
  emit('update:scenarioFilter', value || '')
}

/** 状态筛选变化（清空时回传空串）。 */
function onStatusChange(value: string | undefined) {
  emit('update:statusFilter', value || '')
}

/** 事故可流转目标。 */
function targetsOf(incident: AgentEvalIncident): string[] {
  return incidentTransitionTargets(incident.status)
}

/** 已关闭/不修复事故不提供转用例入口。 */
function canToCase(incident: AgentEvalIncident): boolean {
  return incident.status !== 'CLOSED' && incident.status !== 'WONTFIX'
}

/** 回归用例文件名。 */
function caseFileName(caseRef?: string | null): string {
  return fileNameFromPath(caseRef)
}

/** 回填近 7 天事故：confirm 后调用并刷新。 */
async function handleBackfill() {
  if (backfilling.value) return
  try {
    await ElMessageBox.confirm(
      '扫描近 7 天内尚未建单的异常终态 Run（FAILED / BUDGET_EXHAUSTED / GUARD_PAUSED），按根因指纹补建事故台账。操作幂等，不会为已有事故重复建单；控制类与等待审批跳过。',
      '回填事故台账',
      { type: 'info', confirmButtonText: '开始回填', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  backfilling.value = true
  try {
    const result = await agentEvalApi.backfill(7)
    ElMessage.success(`回填完成：新建 ${result.processed} 条事故`)
    emit('refresh')
  } catch {
    // ragClient 已统一 ElMessage.error
  } finally {
    backfilling.value = false
  }
}

/** 状态流转。 */
async function handleTransition(incident: AgentEvalIncident, target: string) {
  const key = `${incident.id}:${target}`
  if (busyKey.value) return
  busyKey.value = key
  try {
    const updated = await confirmIncidentTransition(incident, target)
    if (updated) emit('refresh')
  } finally {
    busyKey.value = ''
  }
}

/** 转回归用例。 */
async function handleToCase(incident: AgentEvalIncident) {
  if (busyKey.value) return
  busyKey.value = `${incident.id}:to-case`
  try {
    const result = await confirmIncidentToCase(incident)
    if (result) emit('refresh')
  } finally {
    busyKey.value = ''
  }
}
</script>

<style scoped lang="less">
.incident-panel {
  background: #fff;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  overflow: hidden;
}
.incident-panel > header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
  padding: 9px 12px;
  border-bottom: 1px solid #f1f5f9;
}
.panel-head { display: flex; align-items: baseline; gap: 8px; min-width: 0; flex-wrap: wrap; }
.panel-head h3 { margin: 0; font-size: 13px; color: #0f172a; }
.panel-sub { color: #94a3b8; font-size: 10px; }
.head-actions { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; }
.option-code { float: right; color: #94a3b8; font-size: 10px; margin-left: 12px; }
.panel-hint { padding: 6px 12px; color: #94a3b8; font-size: 10px; line-height: 1.6; background: #fcfdff; border-bottom: 1px solid #f1f5f9; }
.panel-alert { margin: 8px 12px 0; }
.table-wrap { overflow: auto; max-height: 480px; }
table { width: 100%; border-collapse: collapse; font-size: 11px; min-width: 1120px; }
th { position: sticky; top: 0; z-index: 1; text-align: left; background: #f8fafc; padding: 7px 9px; color: #64748b; font-weight: 600; border-bottom: 1px solid #e2e8f0; white-space: nowrap; }
td { padding: 7px 9px; border-bottom: 1px solid #f1f5f9; color: #334155; vertical-align: top; }
tbody tr:hover td { background: #f8fbff; }
.cell-sub { color: #94a3b8; font-size: 9px; margin-top: 2px; }
.root-cell { min-width: 220px; max-width: 340px; }
.root-title { font-weight: 600; color: #1e293b; overflow-wrap: anywhere; line-height: 1.45; }
.root-meta { display: flex; align-items: center; flex-wrap: wrap; gap: 4px; margin-top: 2px; }
.root-meta code { font-size: 9px; color: #64748b; background: #f1f5f9; padding: 0 4px; border-radius: 3px; }
.root-meta :deep(.el-tag) { height: 17px; line-height: 15px; padding: 0 4px; font-size: 9px; }
.root-note { margin-top: 3px; color: #64748b; font-size: 10px; line-height: 1.5; overflow: hidden; text-overflow: ellipsis; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; }
.count-pill { display: inline-block; min-width: 24px; text-align: center; background: #fee2e2; color: #b91c1c; border-radius: 9px; padding: 0 6px; font-weight: 700; font-size: 11px; line-height: 18px; }
.run-link { border: 0; background: transparent; padding: 0; color: #2563eb; font: 10px Consolas, 'Courier New', monospace; cursor: pointer; text-align: left; max-width: 150px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; display: inline-block; vertical-align: bottom; }
.run-link:hover { text-decoration: underline; }
.case-ref { font-size: 10px; color: #7e22ce; background: #f3e8ff; padding: 1px 4px; border-radius: 3px; display: inline-block; max-width: 150px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.muted { color: #94a3b8; }
.actions-cell {
  min-width: 210px;
  position: sticky;
  right: 0;
  z-index: 1;
  background: #fff;
  box-shadow: -6px 0 8px -6px rgba(15, 23, 42, 0.12);
}
th.actions-col {
  position: sticky;
  top: 0;
  right: 0;
  z-index: 2;
  box-shadow: -6px 0 8px -6px rgba(15, 23, 42, 0.12);
}
tbody tr:hover td.actions-cell { background: #f8fbff; }
.actions { display: flex; align-items: center; flex-wrap: wrap; gap: 2px 4px; }
.actions :deep(.el-button + .el-button) { margin-left: 0; }
.actions :deep(.el-button) { padding: 0 2px; height: 18px; font-size: 11px; }
.empty-cell { text-align: center; color: #94a3b8; padding: 26px; }
</style>
