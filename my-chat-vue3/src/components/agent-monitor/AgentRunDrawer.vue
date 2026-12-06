<template>
  <el-dialog
    v-model="visible"
    title="运行详情"
    width="min(1100px, 92vw)"
    align-center
    append-to-body
    destroy-on-close
    class="agent-run-dialog"
  >
    <div v-loading="loading" class="drawer-body">
      <div v-if="error" class="drawer-error">
        <el-alert type="error" :title="error" :closable="false" />
      </div>
      <template v-else-if="detail">
        <div class="summary-row">
          <div class="summary-item">
            <span>状态</span>
            <el-tag size="small" :type="statusType(detail.run.status)">{{ detail.run.status }}</el-tag>
          </div>
          <div class="summary-item">
            <span>场景</span>
            <b>{{ detail.run.scenario }}</b>
          </div>
          <div class="summary-item"><span>Token</span><b>{{ formatTokens(detail.run.totalTokens) }}</b></div>
          <div class="summary-item"><span>当前步</span><b>{{ detail.run.currentStep ?? '—' }}</b></div>
        </div>

        <div class="kv"><span>Run ID</span><code>{{ detail.run.id }}</code></div>
        <div class="kv"><span>业务引用</span><code>{{ detail.run.businessRef || '—' }}</code></div>
        <div class="kv"><span>创建 / 完成</span><span>{{ formatTime(detail.run.createdAt) }} / {{ formatTime(detail.run.completedAt) }}</span></div>
        <div v-if="detail.run.errorMessage" class="kv error-line">
          <span>错误</span><span>{{ detail.run.errorMessage }}</span>
        </div>

        <h3 class="section-title">Step / Tool 时间线</h3>
        <div v-if="!detail.timeline.length" class="empty">暂无时间线</div>
        <div v-else class="timeline">
          <div v-for="event in detail.timeline" :key="event.stepId" class="timeline-item" :class="{ failed: event.status === 'FAILED' }">
            <div class="timeline-title">
              <b>{{ event.displayName || event.type }}</b>
              <el-tag size="small" :type="statusType(event.status)">{{ event.status }}</el-tag>
              <span class="muted">{{ event.elapsedMs }}ms</span>
            </div>
            <div v-if="event.publicSummary" class="timeline-summary">{{ event.publicSummary }}</div>
          </div>
        </div>

        <h3 class="section-title">审批</h3>
        <div v-if="!detail.approvals.length" class="empty">无审批记录</div>
        <div v-else class="approval-list">
          <div v-for="approval in detail.approvals" :key="approval.id" class="approval-item">
            <div>
              <el-tag size="small" :type="approval.status === 'PENDING' ? 'warning' : 'info'">
                {{ approval.status }}
              </el-tag>
              <b>{{ approval.actionId || '审批' }}</b>
            </div>
            <p>{{ approval.requestSummary || '—' }}</p>
            <span class="muted">请求 {{ formatTime(approval.requestedAt) }}<template v-if="approval.decidedBy"> · 处理人 {{ approval.decidedBy }}</template></span>
          </div>
        </div>
        <div class="readonly-note">只读：审批通过/拒绝、Run 取消/恢复不在本页操作。</div>
      </template>
    </div>
  </el-dialog>
</template>

<script setup lang="ts">
import { ref, watch } from 'vue'
import { agentMonitorApi } from '@/api/agentMonitor'
import type { AgentMonitorRunDetail } from '@/types/agentMonitor'
import { formatTime, formatTokens } from './format'

const props = defineProps<{ runId?: string | null }>()
const visible = defineModel<boolean>({ default: false })
const loading = ref(false)
const detail = ref<AgentMonitorRunDetail | null>(null)
const error = ref('')

/** 状态标签类型。 */
function statusType(status: string) {
  if (status === 'SUCCEEDED') return 'success'
  if (status === 'FAILED' || status === 'CANCELLED') return 'danger'
  if (status === 'PAUSED' || status === 'WAITING_APPROVAL') return 'warning'
  return 'info'
}

/** 抽屉打开或 Run 变化时加载详情。 */
async function load() {
  if (!visible.value || !props.runId) return
  loading.value = true
  error.value = ''
  try {
    detail.value = await agentMonitorApi.detail(props.runId)
  } catch (e) {
    error.value = e instanceof Error ? e.message : '运行详情加载失败'
    detail.value = null
  } finally {
    loading.value = false
  }
}

watch([visible, () => props.runId], load)
</script>

<style scoped lang="less">
.agent-run-dialog :deep(.el-dialog__body) {
  max-height: 72vh;
  overflow: auto;
  padding-top: 8px;
}
.drawer-body { min-height: 200px; }
.summary-row {
  display: grid;
  grid-template-columns: 0.8fr 1.6fr 0.8fr 0.6fr;
  gap: 8px;
  margin-bottom: 12px;
}
.summary-item {
  border: 1px solid #e2e8f0;
  border-radius: 7px;
  padding: 8px 9px;
  display: flex;
  flex-direction: column;
  gap: 3px;
  min-width: 0;
  overflow: hidden;
}
.summary-item span { color: #64748b; font-size: 10px; }
.summary-item b {
  font-size: 12px;
  line-height: 1.4;
  overflow-wrap: anywhere;
  word-break: break-word;
}
.summary-item :deep(.el-tag) { max-width: 100%; width: fit-content; }
.kv { display: flex; justify-content: space-between; gap: 16px; padding: 6px 0; border-bottom: 1px dashed #eef2f6; font-size: 12px; }
.kv:last-of-type { border-bottom: 0; }
.kv span:first-child { color: #64748b; flex: 0 0 88px; }
.kv code { background: #f6f8fa; padding: 1px 5px; border-radius: 4px; font-size: 11px; overflow-wrap: anywhere; }
.error-line { color: #b91c1c; }
.section-title { margin: 18px 0 8px; font-size: 13px; }
.timeline { border-left: 2px solid #e2e8f0; margin-left: 5px; padding-left: 12px; }
.timeline-item { position: relative; padding: 0 0 11px; }
.timeline-item::before { content: ''; position: absolute; left: -17px; top: 4px; width: 7px; height: 7px; border-radius: 50%; background: #22c55e; }
.timeline-item.failed::before { background: #ef4444; }
.timeline-title { display: flex; align-items: center; gap: 6px; font-size: 12px; }
.timeline-summary { color: #64748b; font-size: 11px; margin-top: 3px; white-space: pre-wrap; }
.approval-list { display: flex; flex-direction: column; gap: 8px; }
.approval-item { border: 1px solid #e2e8f0; border-radius: 7px; padding: 9px; }
.approval-item > div { display: flex; align-items: center; gap: 8px; font-size: 12px; }
.approval-item p { margin: 5px 0; color: #475569; font-size: 11px; white-space: pre-wrap; }
.muted { color: #94a3b8; font-size: 10px; }
.empty { color: #94a3b8; font-size: 12px; padding: 8px 0; }
.drawer-error { padding: 8px 0; }
.readonly-note { margin-top: 18px; padding: 8px 10px; background: #f8fafc; border-radius: 6px; color: #94a3b8; font-size: 11px; }
</style>
