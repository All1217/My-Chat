<template>
  <section class="failure-panel">
    <header>
      <div class="panel-head">
        <h3>失败根因 Top</h3>
        <span class="panel-sub">异常终态 · 点击行过滤并打开最近失败 Run</span>
      </div>
      <span v-if="failures.length" class="panel-count">{{ failures.length }} 类</span>
    </header>
    <div v-if="!failures.length" class="empty">窗口内无异常终态（控制类与等待审批不计入失败）。</div>
    <div v-else class="failure-list">
      <div
        v-for="(item, index) in failures"
        :key="item.rootCauseCode || item.code"
        class="failure-row"
        :class="{ expanded: expandedKey === keyOf(item) }"
        :title="`点击按根因「${item.rootCauseCode || item.code}」过滤，并打开最近失败 Run`"
        @click="emit('select', item)"
      >
        <div class="row-main">
          <div class="row-title">
            <span class="rank" :class="`rank-${index + 1}`">{{ index + 1 }}</span>
            <span class="title">{{ item.reason || item.rootCauseCode }}</span>
            <span class="count" :title="`窗口内 ${item.count} 次`">{{ item.count }}</span>
          </div>
          <div class="row-tags">
            <code class="root-code" :title="`根因码：${item.rootCauseCode || item.code}`">{{ item.rootCauseCode || item.code }}</code>
            <el-tag
              v-for="scene in item.scenarios"
              :key="scene"
              size="small"
              type="info"
              effect="plain"
              :title="scenarioWithCode(scene)"
            >{{ scenarioLabel(scene) }}</el-tag>
            <span
              v-for="caseId in item.regressionCaseIds"
              :key="caseId"
              class="case-tag"
              :title="`回归用例：${caseId}`"
            >用例 {{ caseId }}</span>
            <span v-if="item.latestAt" class="latest">最近 {{ formatTime(item.latestAt) }}</span>
            <button type="button" class="toggle-btn" @click.stop="toggle(item)">
              {{ expandedKey === keyOf(item) ? '收起建议' : '建议' }}
            </button>
          </div>
          <div v-if="expandedKey === keyOf(item)" class="row-detail" @click.stop>
            <p v-if="item.hint"><b>解释：</b>{{ item.hint }}</p>
            <p><b>建议：</b>{{ item.suggestion || '暂无建议' }}</p>
            <p class="detail-meta">
              根因码 {{ item.rootCauseCode || item.code }} · 分类 {{ item.category || 'UNKNOWN' }} · 最近失败 Run
              <code>{{ item.latestRunId || '—' }}</code>
            </p>
          </div>
        </div>
      </div>
    </div>
  </section>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import type { AgentMonitorFailure } from '@/types/agentMonitor'
import { formatTime } from './format'
import { scenarioLabel, scenarioWithCode } from './labels'

defineProps<{ failures: AgentMonitorFailure[] }>()
const emit = defineEmits<{ (e: 'select', failure: AgentMonitorFailure): void }>()

const expandedKey = ref('')

/** 根因唯一键。 */
function keyOf(item: AgentMonitorFailure): string {
  return item.rootCauseCode || item.code || item.reason
}

/** 展开 / 收起建议。 */
function toggle(item: AgentMonitorFailure) {
  const key = keyOf(item)
  expandedKey.value = expandedKey.value === key ? '' : key
}
</script>

<style scoped lang="less">
.failure-panel {
  background: #fff;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  overflow: hidden;
  height: 100%;
  display: flex;
  flex-direction: column;
}
.failure-panel > header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 8px 12px;
  border-bottom: 1px solid #f1f5f9;
}
.panel-head { display: flex; align-items: baseline; gap: 8px; min-width: 0; }
.panel-head h3 { margin: 0; font-size: 13px; color: #0f172a; }
.panel-sub { color: #94a3b8; font-size: 10px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.panel-count { color: #94a3b8; font-size: 10px; white-space: nowrap; }
.failure-list { padding: 6px 8px 8px; display: flex; flex-direction: column; gap: 5px; overflow: auto; }
.failure-row {
  border: 1px solid #eef2f6;
  border-radius: 7px;
  padding: 6px 8px;
  cursor: pointer;
  transition: background 0.15s ease, border-color 0.15s ease;
}
.failure-row:hover { background: #f8fbff; border-color: #bfdbfe; }
.failure-row.expanded { background: #f8fafc; border-color: #cbd5e1; }
.row-main { display: flex; flex-direction: column; gap: 4px; min-width: 0; }
.row-title { display: flex; align-items: center; gap: 6px; min-width: 0; }
.rank {
  flex: 0 0 16px;
  height: 16px;
  line-height: 16px;
  text-align: center;
  border-radius: 4px;
  background: #f1f5f9;
  color: #64748b;
  font-size: 10px;
  font-weight: 700;
}
.rank-1 { background: #fee2e2; color: #b91c1c; }
.rank-2 { background: #ffedd5; color: #c2410c; }
.rank-3 { background: #fef3c7; color: #b45309; }
.title { flex: 1; font-size: 12px; font-weight: 600; color: #1e293b; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.count {
  flex: 0 0 auto;
  min-width: 22px;
  text-align: center;
  background: #fee2e2;
  color: #b91c1c;
  border-radius: 9px;
  padding: 0 6px;
  font-size: 11px;
  font-weight: 700;
  line-height: 17px;
}
.row-tags { display: flex; align-items: center; flex-wrap: wrap; gap: 4px; }
.root-code { font-size: 9px; color: #64748b; background: #f1f5f9; padding: 1px 4px; border-radius: 3px; }
.row-tags :deep(.el-tag) { height: 18px; line-height: 16px; padding: 0 5px; font-size: 10px; }
.case-tag { font-size: 10px; color: #7e22ce; background: #f3e8ff; border-radius: 3px; padding: 1px 4px; max-width: 160px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.latest { color: #94a3b8; font-size: 10px; white-space: nowrap; }
.toggle-btn {
  margin-left: auto;
  border: 0;
  background: transparent;
  color: #2563eb;
  font: 10px inherit;
  cursor: pointer;
  padding: 0 2px;
  white-space: nowrap;
}
.toggle-btn:hover { text-decoration: underline; }
.row-detail {
  border-top: 1px dashed #e2e8f0;
  padding-top: 5px;
  display: flex;
  flex-direction: column;
  gap: 3px;
  cursor: default;
}
.row-detail p { margin: 0; color: #475569; font-size: 10px; line-height: 1.6; overflow-wrap: anywhere; }
.row-detail b { color: #334155; }
.detail-meta { color: #94a3b8 !important; }
.detail-meta code { background: #f1f5f9; padding: 0 4px; border-radius: 3px; font-size: 10px; overflow-wrap: anywhere; }
.empty { padding: 16px 12px; color: #94a3b8; font-size: 11px; }
</style>
