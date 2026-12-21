<template>
  <section class="review-panel">
    <header>
      <div class="panel-head">
        <h3>人工复核队列</h3>
        <span class="panel-sub">待复核评估按最久等待在前 · 复核只写人工结论，不覆盖机评</span>
      </div>
      <el-tag v-if="evaluation" size="small" type="warning" effect="plain">待复核 {{ review.pending }}</el-tag>
      <el-tag v-else size="small" type="info" effect="plain">评估未启用</el-tag>
    </header>

    <div v-if="evaluation" class="review-summary">
      <div class="sum-item">
        <span class="sum-label">待复核</span>
        <b class="sum-value warn">{{ review.pending }}</b>
      </div>
      <div class="sum-item">
        <span class="sum-label">最久等待</span>
        <b class="sum-value">{{ formatHours(review.oldestPendingHours) }}</b>
      </div>
      <div class="sum-item">
        <span class="sum-label">已复核</span>
        <b class="sum-value">{{ review.reviewed }}</b>
      </div>
      <div class="sum-item">
        <span class="sum-label">人工改判率</span>
        <b class="sum-value">{{ formatPct(review.overrideRate) }}</b>
      </div>
      <div class="sum-note">
        改判率 = 人工结论与机评 PASS/FAIL 不一致的比例；待复核 {{ review.pending }} 条，队列加载 {{ queue.length }} 条。
      </div>
    </div>
    <div v-else class="empty-line">评估未启用：暂无复核统计。</div>

    <el-alert v-if="error" type="error" :title="error" :closable="false" class="panel-alert" />

    <div v-loading="loading" class="table-wrap">
      <table>
        <thead>
          <tr>
            <th>场景</th>
            <th>评估定义</th>
            <th>Run</th>
            <th>机评结论</th>
            <th>标记</th>
            <th>抽样 / 原因</th>
            <th>发生时间</th>
            <th>人工复核</th>
            <th class="actions-col">操作</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="item in queue" :key="item.id">
            <td :title="scenarioWithCode(item.scenario)">{{ scenarioLabel(item.scenario) }}</td>
            <td>
              <code class="def-id" :title="`评估定义：${item.definitionId}`">{{ item.definitionId }}</code>
              <div class="cell-sub">
                {{ familyLabel(item.family) }}<template v-if="item.rubricVersion"> · rubric {{ item.rubricVersion }}</template>
              </div>
            </td>
            <td>
              <button
                v-if="item.runId"
                type="button"
                class="run-link"
                :title="`打开 Run 诊断：${item.runId}`"
                @click="openRun(item.runId)"
              >{{ item.runId }}</button>
              <span v-else class="muted">—</span>
              <div v-if="item.subjectType === 'SESSION'" class="cell-sub">会话级 {{ item.subjectId }}</div>
            </td>
            <td>
              <el-tag size="small" :type="verdictTagType(item.verdict)">{{ item.verdict }} {{ verdictLabel(item.verdict) }}</el-tag>
              <span v-if="item.score !== null && item.score !== undefined" class="score">得分 {{ formatScore(item.score) }}</span>
              <div v-if="item.confidence !== null && item.confidence !== undefined" class="cell-sub">
                置信 {{ formatScore(item.confidence) }}
              </div>
            </td>
            <td>
              <div v-if="item.flags?.length" class="flag-list">
                <el-tag
                  v-for="flag in item.flags"
                  :key="flag"
                  size="small"
                  type="danger"
                  effect="plain"
                  :title="flag"
                >{{ flagLabel(flag) }}</el-tag>
              </div>
              <span v-else class="muted">—</span>
            </td>
            <td class="reason-cell">
              <div v-if="item.sampleReason" :title="item.sampleReason">抽样：{{ item.sampleReason }}</div>
              <div v-if="item.skipReason" :title="item.skipReason">跳过：{{ item.skipReason }}</div>
              <span v-if="!item.sampleReason && !item.skipReason" class="muted">—</span>
            </td>
            <td>{{ formatTime(item.occurredAt || item.createdAt) }}</td>
            <td class="human-cell">
              <template v-if="item.humanVerdict">
                <el-tag size="small" :type="verdictTagType(item.humanVerdict)">
                  {{ item.humanVerdict }} {{ reviewVerdictLabel(item.humanVerdict) }}
                </el-tag>
                <div v-if="item.humanNote" class="human-note" :title="item.humanNote">{{ item.humanNote }}</div>
              </template>
              <el-tag v-else size="small" type="warning" effect="plain">{{ reviewStatusLabel(item.reviewStatus) }}</el-tag>
            </td>
            <td class="actions-cell">
              <div class="actions">
                <el-button link type="primary" size="small" @click="emit('review', item)">复核</el-button>
                <el-button v-if="item.runId" link type="primary" size="small" @click="openRun(item.runId)">诊断</el-button>
              </div>
            </td>
          </tr>
          <tr v-if="!queue.length && !loading">
            <td colspan="9" class="empty-cell">暂无待复核评估。低置信、证据未验证或抽检命中的评估会进入队列。</td>
          </tr>
        </tbody>
      </table>
    </div>
  </section>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import type { AgentEvalAssessment, AgentEvalOverview } from '@/types/agentEval'
import {
  familyLabel,
  flagLabel,
  reviewStatusLabel,
  reviewVerdictLabel,
  scenarioLabel,
  scenarioWithCode,
  verdictLabel,
  verdictTagType,
} from './labels'
import { formatHours, formatPct, formatScore, formatTime } from './format'

const props = defineProps<{
  queue: AgentEvalAssessment[]
  evaluation: AgentEvalOverview | null
  loading?: boolean
  error?: string
}>()
const emit = defineEmits<{
  (e: 'review', assessment: AgentEvalAssessment): void
  (e: 'open-run', runId: string): void
}>()

const review = computed(
  () => props.evaluation?.reviews ?? { pending: 0, oldestPendingHours: null, reviewed: 0, overrideRate: 0 },
)

/** 打开 Run 诊断（空 Run 不触发）。 */
function openRun(runId?: string | null) {
  if (runId) emit('open-run', runId)
}
</script>

<style scoped lang="less">
.review-panel {
  background: #fff;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  overflow: hidden;
}
.review-panel > header {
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
.review-summary {
  display: flex;
  align-items: stretch;
  gap: 8px;
  flex-wrap: wrap;
  padding: 8px 12px;
  border-bottom: 1px solid #f1f5f9;
  background: #fcfdff;
}
.sum-item {
  display: flex;
  flex-direction: column;
  gap: 1px;
  min-width: 82px;
  border: 1px solid #eef2f6;
  border-radius: 6px;
  padding: 4px 8px;
  background: #fff;
}
.sum-label { color: #64748b; font-size: 10px; }
.sum-value { font-size: 16px; font-weight: 800; color: #0f172a; line-height: 1.3; }
.sum-value.warn { color: #b45309; }
.sum-note { flex: 1; min-width: 180px; align-self: center; color: #94a3b8; font-size: 10px; line-height: 1.6; }
.panel-alert { margin: 8px 12px 0; }
.table-wrap { overflow: auto; max-height: 460px; }
table { width: 100%; border-collapse: collapse; font-size: 11px; min-width: 1120px; }
th { position: sticky; top: 0; z-index: 1; text-align: left; background: #f8fafc; padding: 7px 9px; color: #64748b; font-weight: 600; border-bottom: 1px solid #e2e8f0; white-space: nowrap; }
td { padding: 7px 9px; border-bottom: 1px solid #f1f5f9; color: #334155; vertical-align: top; }
tbody tr:hover td { background: #f8fbff; }
.def-id { font-size: 10px; color: #1e293b; background: #f1f5f9; padding: 1px 4px; border-radius: 3px; overflow-wrap: anywhere; }
.cell-sub { color: #94a3b8; font-size: 9px; margin-top: 2px; overflow-wrap: anywhere; }
.run-link { border: 0; background: transparent; padding: 0; color: #2563eb; font: 10px Consolas, 'Courier New', monospace; cursor: pointer; text-align: left; max-width: 150px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; display: inline-block; vertical-align: bottom; }
.run-link:hover { text-decoration: underline; }
.score { margin-left: 5px; font-size: 11px; font-weight: 700; color: #0f172a; white-space: nowrap; }
.flag-list { display: flex; flex-wrap: wrap; gap: 3px; max-width: 170px; }
.flag-list :deep(.el-tag) { height: 17px; line-height: 15px; padding: 0 4px; font-size: 9px; }
.reason-cell { max-width: 190px; overflow-wrap: anywhere; line-height: 1.5; }
.human-cell { min-width: 90px; }
.human-note { color: #64748b; font-size: 10px; margin-top: 2px; overflow: hidden; text-overflow: ellipsis; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; }
.muted { color: #94a3b8; }
.actions-cell {
  min-width: 96px;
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
.actions { display: flex; align-items: center; gap: 2px 4px; flex-wrap: wrap; }
.actions :deep(.el-button + .el-button) { margin-left: 0; }
.actions :deep(.el-button) { padding: 0 2px; height: 18px; font-size: 11px; }
.empty-cell { text-align: center; color: #94a3b8; padding: 26px; }
.empty-line { padding: 10px 12px; color: #94a3b8; font-size: 11px; }
</style>
