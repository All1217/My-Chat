<template>
  <div v-if="timelineParts.length" class="agent-timeline">
    <el-timeline>
      <el-timeline-item v-for="part in timelineParts" :key="partKey(part)"
        :type="itemType(part)" :hollow="isRunning(part)">
        <!-- 路由决策 -->
        <div v-if="part.type === 'route'" class="route-row">
          <span class="tool-title">
            路由 → {{ routeLabel(part.route) }}
            <el-tag size="small" type="info" effect="plain">已分流</el-tag>
          </span>
        </div>
        <!-- Orchestrator / 质量环步骤 -->
        <div v-else-if="part.type === 'step'" class="step-row">
          <div class="step-head">
            <span class="tool-title">
              <el-icon v-if="part.status === 'running'" class="is-loading" :size="14"><Loading /></el-icon>
              步骤 {{ part.stepIndex }} → {{ part.displayName || actionLabel(part.action) }}
              <el-tag size="small" :type="statusTagType(part.status || 'done')" effect="plain">
                {{ statusLabel(part.status || 'done') }}
              </el-tag>
              <el-tag v-if="part.action === 'retrieve_kb' && part.kbScope" size="small"
                :type="part.kbScope === 'catalog' ? 'info' : 'success'" effect="plain">
                {{ part.kbScope === 'catalog' ? '文档目录' : '向量检索' }}
              </el-tag>
            </span>
            <span v-if="part.elapsedMs != null" class="elapsed">{{ part.elapsedMs }} ms</span>
          </div>
          <!-- 模型思考：运行中默认展开，完成后收起，避免长推理淹没主干 -->
          <details v-if="hasThinking(part)" class="thinking-fold" :open="part.status === 'running'">
            <summary>
              <el-icon v-if="part.status === 'running'" class="is-loading" :size="12"><Loading /></el-icon>
              <span>{{ thinkingTitle(part) }}</span>
            </summary>
            <pre class="thinking-pre">{{ part.thinking }}</pre>
            <div v-if="part.thinkingTruncated" class="thinking-truncated">思考过长，已截断</div>
          </details>
          <KbCitationTags v-if="part.action === 'retrieve_kb'" :citations="part.citations" />
          <el-collapse v-if="hasStepDetail(part)">
            <el-collapse-item title="查看结果摘要" :name="part.id">
              <div v-if="part.observation" class="detail-block">
                <div class="detail-label">结果摘要</div>
                <pre class="detail-pre">{{ part.observation }}</pre>
              </div>
            </el-collapse-item>
          </el-collapse>
          <div v-if="childTools(part.id).length" class="tool-children">
            <div v-for="tool in childTools(part.id)" :key="tool.id" class="tool-child">
              <el-icon v-if="tool.status === 'running'" class="is-loading" :size="13"><Loading /></el-icon>
              <span>{{ tool.displayName || toolDisplayName(tool.name) }}</span>
              <el-tag size="small" :type="statusTagType(tool.status)" effect="plain">
                {{ statusLabel(tool.status) }}
              </el-tag>
              <span v-if="tool.elapsedMs != null" class="elapsed">{{ tool.elapsedMs }} ms</span>
            </div>
          </div>
        </div>
        <!-- 工具调用 -->
        <div v-else-if="part.type === 'tool'" class="tool-row">
          <span class="tool-title">
            <el-icon v-if="part.status === 'running'" class="is-loading" :size="14">
              <Loading />
            </el-icon>
            {{ toolDisplayName(part.name) }}
            <el-tag size="small" :type="statusTagType(part.status)" effect="plain">
              {{ statusLabel(part.status) }}
            </el-tag>
          </span>
          <el-collapse v-if="hasDetail(part)">
            <el-collapse-item :title="detailTitle(part)" :name="part.id">
              <div v-if="part.resultPreview" class="detail-block">
                <div class="detail-label">结果摘要</div>
                <pre class="detail-pre">{{ part.resultPreview }}</pre>
              </div>
            </el-collapse-item>
          </el-collapse>
        </div>
      </el-timeline-item>
    </el-timeline>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { Loading } from '@element-plus/icons-vue'
import type {
  MessagePart,
  RouteMessagePart,
  StepMessagePart,
  ToolMessagePart,
} from '@/types/AiModule/streamEvents'
import { toolDisplayName } from '@/utils/toolDisplayNames'
import KbCitationTags from '@/components/KbCitationTags.vue'

const props = defineProps<{
  parts?: MessagePart[] | null
}>()

type TimelinePart = ToolMessagePart | RouteMessagePart | StepMessagePart

const ROUTE_LABELS: Record<string, string> = {
  file: '文件工具',
  kb: '知识库',
  search: '联网搜索',
  general: '普通对话',
  orchestrate: '多步编排',
}

const ACTION_LABELS: Record<string, string> = {
  retrieve_kb: '知识库检索',
  file: '文件工具',
  search: '联网搜索',
  general: '普通对话',
  finish: '完成',
  evaluate_optimize: '写盘质量环',
  planner: '思考与决策',
}

const timelineParts = computed(() =>
  (props.parts ?? []).filter(
    (p): p is TimelinePart =>
      p.type === 'route' || p.type === 'step'
      || (p.type === 'tool' && !p.parentStepId),
  ),
)

function partKey(part: TimelinePart) {
  return part.id
}

function isRunning(part: TimelinePart) {
  return (part.type === 'tool' || part.type === 'step') && part.status === 'running'
}

function itemType(part: TimelinePart) {
  if (part.type === 'route') return 'info'
  if (part.type === 'step') return timelineType(part.status || 'done')
  return timelineType(part.status)
}

function routeLabel(route: string) {
  return ROUTE_LABELS[route] ?? route
}

function actionLabel(action: string) {
  return ACTION_LABELS[action] ?? action
}

function hasStepDetail(part: StepMessagePart) {
  return !!part.observation
}

/** 该步骤是否有模型思考可展示。 */
function hasThinking(part: StepMessagePart) {
  return !!part.thinking && part.thinking.trim().length > 0
}

/** 思考折叠标题：运行中提示「思考中」，完成后给字数。 */
function thinkingTitle(part: StepMessagePart) {
  if (part.status === 'running') {
    return '思考中…'
  }
  return `思考过程 · ${part.thinking?.length ?? 0} 字`
}

function childTools(stepId: string): ToolMessagePart[] {
  return (props.parts ?? []).filter(
    (part): part is ToolMessagePart =>
      part.type === 'tool' && part.parentStepId === stepId,
  )
}

function timelineType(status: ToolMessagePart['status']) {
  switch (status) {
    case 'done':
      return 'success'
    case 'error':
      return 'danger'
    case 'cancelled':
      return 'warning'
    default:
      return 'primary'
  }
}

function statusTagType(status: ToolMessagePart['status']) {
  switch (status) {
    case 'done':
      return 'success'
    case 'error':
      return 'danger'
    case 'cancelled':
      return 'warning'
    default:
      return 'info'
  }
}

function statusLabel(status: ToolMessagePart['status']) {
  switch (status) {
    case 'running':
      return '执行中'
    case 'done':
      return '完成'
    case 'error':
      return '失败'
    case 'cancelled':
      return '已取消'
    default:
      return status
  }
}

function hasDetail(part: ToolMessagePart) {
  return !!part.resultPreview
}

function detailTitle(part: ToolMessagePart) {
  if (part.status === 'running') return '查看参数'
  return '查看参数 / 结果'
}

</script>

<style scoped lang="less">
.agent-timeline {
  margin-bottom: 10px;
  padding: 4px 0 0 8px;
  max-width: 100%;

  :deep(.el-timeline) {
    padding-left: 2px;
  }

  :deep(.el-timeline-item__wrapper) {
    padding-left: 24px;
  }

  /* 折叠面板：header 补横向内边距，否则标题文字贴边 */
  :deep(.el-collapse-item__header) {
    font-size: 12px;
    height: 32px;
    line-height: 32px;
    padding: 0 10px 0 12px;
    color: #606266;
    border-radius: 6px;
  }

  :deep(.el-collapse-item__content) {
    padding: 0 12px 8px;
  }
}

.tool-row,
.route-row,
.step-row {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.step-head {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.tool-title {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  font-weight: 500;
  color: #303133;
}

.route-reason {
  font-size: 12px;
  color: #909399;
  line-height: 1.45;
}

.elapsed {
  font-size: 11px;
  color: #909399;
}

.tool-children {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 6px 10px 6px 12px;
  background: #f7f8fa;
  border-radius: 6px;
}

.tool-child {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: #606266;
}

.detail-block {
  margin-top: 4px;
}

.detail-label {
  font-size: 11px;
  color: #909399;
  margin-bottom: 2px;
}

.detail-pre {
  margin: 0;
  padding: 8px;
  font-size: 12px;
  line-height: 1.45;
  white-space: pre-wrap;
  word-break: break-word;
  background: #f5f7fa;
  border-radius: 6px;
  max-height: 200px;
  overflow: auto;
}

/* 思考折叠：与 el-collapse 视觉一致，但用原生 details 避免受控状态打架 */
.thinking-fold {
  border: 1px solid #e4e7ed;
  border-radius: 6px;
  background: #fbfcfd;
  overflow: hidden;

  > summary {
    display: flex;
    align-items: center;
    gap: 6px;
    padding: 4px 10px 4px 12px;
    font-size: 12px;
    color: #606266;
    cursor: pointer;
    list-style: none;
    user-select: none;

    &::-webkit-details-marker {
      display: none;
    }

    &::before {
      content: '▸';
      font-size: 10px;
      color: #909399;
      transition: transform .15s;
    }

    &:hover {
      background: #f2f4f7;
    }
  }

  &[open] > summary::before {
    transform: rotate(90deg);
  }
}

.thinking-pre {
  margin: 0;
  /* 左侧多留出箭头与间距，正文与 summary 文字左对齐 */
  padding: 8px 12px 8px 28px;
  border-top: 1px solid #e4e7ed;
  font-size: 12px;
  line-height: 1.6;
  color: #5c6470;
  background: #fafbfc;
  white-space: pre-wrap;
  word-break: break-word;
  max-height: 240px;
  overflow: auto;
}

.thinking-truncated {
  padding: 4px 12px 6px 28px;
  font-size: 11px;
  color: #b88230;
  background: #fafbfc;
}
</style>
