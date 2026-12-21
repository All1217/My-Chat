<template>
  <section class="def-panel">
    <header>
      <div class="panel-head">
        <h3>评估定义目录</h3>
        <span class="panel-sub">只读 · 口径 / 版本 / 适用范围 / 指标刻度 / rubric</span>
      </div>
      <span class="panel-count">{{ definitions.length }} 个定义</span>
    </header>
    <div class="panel-hint">
      定义由后端代码声明并种子化；页面只读展示，不提供编辑、启停或版本切换。ACTIVE 为当前启用口径，DRAFT 为后续计划口径。
    </div>
    <el-alert v-if="error" type="error" :title="error" :closable="false" class="panel-alert" />
    <div v-loading="loading" class="table-wrap">
      <table>
        <thead>
          <tr>
            <th>定义</th>
            <th>家族</th>
            <th>版本</th>
            <th>适用范围</th>
            <th>指标</th>
            <th>状态</th>
            <th>启用时间</th>
            <th>操作</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="item in definitions" :key="item.id">
            <td class="def-cell">
              <code class="def-id">{{ item.id }}</code>
              <div class="cell-sub">{{ item.definitionKey }}</div>
            </td>
            <td>
              <el-tag size="small" type="info" effect="plain">{{ familyLabel(item.family) }}</el-tag>
            </td>
            <td><code class="version">{{ item.version }}</code></td>
            <td class="scope-cell">
              <template v-if="item.scenarioScope?.length">
                <el-tag
                  v-for="scope in item.scenarioScope"
                  :key="scope"
                  size="small"
                  effect="plain"
                  type="info"
                  :title="scenarioWithCode(scope)"
                >{{ scenarioLabel(scope) }}</el-tag>
              </template>
              <span v-else class="muted">全场景</span>
            </td>
            <td>{{ item.metricSchema?.length ?? 0 }} 项</td>
            <td>
              <el-tag size="small" :type="statusTagType(item.status)">{{ item.status }}</el-tag>
              <div class="cell-sub">{{ item.active ? '已启用' : '未启用' }}</div>
            </td>
            <td>{{ formatTime(item.activatedAt) }}</td>
            <td>
              <el-button link type="primary" size="small" @click="openDetail(item)">查看口径</el-button>
            </td>
          </tr>
          <tr v-if="!definitions.length && !loading">
            <td colspan="8" class="empty-cell">暂无评估定义（评估未启用或后端未返回目录）。</td>
          </tr>
        </tbody>
      </table>
    </div>

    <el-dialog
      v-model="detailVisible"
      :title="selected ? `评估口径 · ${selected.id}` : '评估口径'"
      width="min(760px, 92vw)"
      align-center
      append-to-body
      destroy-on-close
    >
      <div v-if="selected" class="detail-body">
        <div class="detail-meta">
          <el-tag size="small" :type="statusTagType(selected.status)">{{ selected.status }}</el-tag>
          <el-tag size="small" type="info" effect="plain">{{ familyLabel(selected.family) }}</el-tag>
          <span>版本 {{ selected.version }}</span>
          <span>范围 {{ selected.scenarioScope?.length ? selected.scenarioScope.map(scenarioLabel).join('、') : '全场景' }}</span>
          <span>启用时间 {{ formatTime(selected.activatedAt) }}</span>
        </div>
        <div class="detail-section">
          <div class="sec-label">指标刻度（{{ metricRows.length }}）</div>
          <div v-if="!metricRows.length" class="empty-line">该定义未声明指标刻度。</div>
          <table v-else class="metric-table">
            <thead>
              <tr><th>key</th><th>指标</th><th>类型</th><th>刻度</th><th>阈值</th></tr>
            </thead>
            <tbody>
              <tr v-for="row in metricRows" :key="row.key">
                <td><code>{{ row.key }}</code></td>
                <td>{{ row.label }}</td>
                <td>{{ row.type }}</td>
                <td>{{ row.scale }}</td>
                <td>{{ row.threshold }}</td>
              </tr>
            </tbody>
          </table>
        </div>
        <div class="detail-section">
          <div class="sec-label">Rubric / 判定规则</div>
          <pre class="rubric-pre">{{ prettyRubric }}</pre>
        </div>
        <div class="readonly-note">只读：定义目录不提供修改入口；口径变更需由后端升级版本并重新种子化。</div>
      </div>
    </el-dialog>
  </section>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import type { AgentEvalDefinition } from '@/types/agentEval'
import { familyLabel, scenarioLabel, scenarioWithCode } from './labels'
import { formatTime } from './format'

defineProps<{
  definitions: AgentEvalDefinition[]
  loading?: boolean
  error?: string
}>()

const detailVisible = ref(false)
const selected = ref<AgentEvalDefinition | null>(null)

/** 指标刻度行。 */
const metricRows = computed(() => {
  const def = selected.value
  if (!def || !Array.isArray(def.metricSchema)) return []
  return def.metricSchema.map((item) => {
    const raw = (item ?? {}) as Record<string, unknown>
    const scale = raw.scale && typeof raw.scale === 'object' ? (raw.scale as Record<string, unknown>) : null
    const min = scale && typeof scale.min === 'number' ? scale.min : null
    const max = scale && typeof scale.max === 'number' ? scale.max : null
    return {
      key: String(raw.key ?? '—'),
      label: String(raw.label ?? '—'),
      type: String(raw.type ?? '—'),
      scale: min !== null || max !== null ? `${min ?? '—'} ~ ${max ?? '—'}` : '—',
      threshold: raw.threshold !== null && raw.threshold !== undefined ? String(raw.threshold) : '—',
    }
  })
})

/** Rubric JSON 美化展示。 */
const prettyRubric = computed(() => {
  const rubric = selected.value?.rubric
  if (!rubric || typeof rubric !== 'object' || Object.keys(rubric).length === 0) return '（未声明 rubric）'
  try {
    return JSON.stringify(rubric, null, 2)
  } catch {
    return String(rubric)
  }
})

/** 状态标签类型。 */
function statusTagType(status?: string | null): 'success' | 'info' | 'warning' {
  if (status === 'ACTIVE') return 'success'
  if (status === 'DRAFT') return 'info'
  return 'warning'
}

/** 打开口径详情。 */
function openDetail(item: AgentEvalDefinition) {
  selected.value = item
  detailVisible.value = true
}
</script>

<style scoped lang="less">
.def-panel {
  background: #fff;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  overflow: hidden;
}
.def-panel > header {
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
.panel-count { color: #94a3b8; font-size: 10px; }
.panel-hint { padding: 6px 12px; color: #94a3b8; font-size: 10px; line-height: 1.6; background: #fcfdff; border-bottom: 1px solid #f1f5f9; }
.panel-alert { margin: 8px 12px 0; }
.table-wrap { overflow: auto; }
table { width: 100%; border-collapse: collapse; font-size: 11px; min-width: 860px; }
th { text-align: left; background: #f8fafc; padding: 7px 9px; color: #64748b; font-weight: 600; border-bottom: 1px solid #e2e8f0; white-space: nowrap; }
td { padding: 7px 9px; border-bottom: 1px solid #f1f5f9; color: #334155; vertical-align: top; }
tbody tr:hover td { background: #f8fbff; }
.def-cell { min-width: 200px; max-width: 300px; }
.def-id { font-size: 10px; font-weight: 700; color: #1e293b; background: #f1f5f9; padding: 1px 4px; border-radius: 3px; overflow-wrap: anywhere; }
.cell-sub { color: #94a3b8; font-size: 9px; margin-top: 2px; overflow-wrap: anywhere; }
.version { font-size: 10px; color: #475569; background: #f8fafc; padding: 1px 4px; border-radius: 3px; }
.scope-cell { display: flex; flex-wrap: wrap; gap: 3px; max-width: 250px; }
.scope-cell :deep(.el-tag) { height: 18px; line-height: 16px; padding: 0 5px; font-size: 10px; }
.muted { color: #94a3b8; }
.empty-cell { text-align: center; color: #94a3b8; padding: 26px; }
.detail-body { display: flex; flex-direction: column; gap: 10px; }
.detail-meta { display: flex; align-items: center; flex-wrap: wrap; gap: 6px 10px; color: #64748b; font-size: 11px; }
.detail-section { display: flex; flex-direction: column; gap: 5px; }
.sec-label { color: #475569; font-size: 11px; font-weight: 700; }
.metric-table { width: 100%; border-collapse: collapse; font-size: 11px; }
.metric-table th { text-align: left; background: #f8fafc; padding: 5px 7px; color: #64748b; font-weight: 600; border-bottom: 1px solid #e2e8f0; white-space: nowrap; }
.metric-table td { padding: 5px 7px; border-bottom: 1px solid #f1f5f9; color: #334155; }
.metric-table code { font-size: 10px; color: #334155; background: #f1f5f9; padding: 0 4px; border-radius: 3px; }
.rubric-pre {
  margin: 0;
  font-family: Consolas, 'Courier New', monospace;
  font-size: 10px;
  line-height: 1.55;
  color: #334155;
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  border-radius: 6px;
  padding: 8px 9px;
  max-height: 220px;
  overflow: auto;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
.empty-line { color: #94a3b8; font-size: 11px; }
.readonly-note { color: #94a3b8; font-size: 10px; line-height: 1.6; background: #f8fafc; border-radius: 5px; padding: 5px 8px; }
</style>
