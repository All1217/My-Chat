<template>
  <section class="placeholder-panel">
    <header>
      <div class="panel-head">
        <h3>{{ variant === 'loop' ? '锚点 / 离线占位' : '离线 / 后续占位' }}</h3>
        <span class="panel-sub">折叠占位 · 只读 · 暂未接入在线数据</span>
      </div>
    </header>
    <el-collapse class="placeholder-collapse">
      <el-collapse-item v-for="(item, index) in items" :key="item.title" :name="index" :title="item.title">
        <p class="placeholder-text">{{ item.detail }}</p>
      </el-collapse-item>
    </el-collapse>
  </section>
</template>

<script setup lang="ts">
import { computed } from 'vue'

const props = withDefaults(defineProps<{ variant?: 'overview' | 'loop' }>(), { variant: 'overview' })

interface PlaceholderItem {
  title: string
  detail: string
}

/** 占位条目：按页签给出离线/后续能力说明。 */
const items = computed<PlaceholderItem[]>(() => {
  if (props.variant === 'loop') {
    return [
      {
        title: '锚点评估（离线）',
        detail: '锚点用例（Golden Set）与离线锚点运行尚未接入本页；当前「转回归用例」会把 EvalCase 草稿导出到服务端 inbox 目录，由离线评测链路消费。',
      },
      {
        title: '离线批量评测与回放（后续）',
        detail: '计划在闭环页签展示离线评估批次、通过/失败用例与回归趋势，并支持按批次重跑；不占用在线评估 Token 周预算。',
      },
      {
        title: '基线对比（后续）',
        detail: '计划支持按评估定义版本、Playbook 版本、Profile 版本对比质量通过率、事故复发与人工改判率；当前仅展示在线窗口数据。',
      },
    ]
  }
  return [
    {
      title: '离线锚点 / Golden Set（离线）',
      detail: '离线锚点用例与机制回归评估尚未接入在线看板；当前在线质量覆盖 = 运行后自动评估（确定性 + 抽样 LLM judge / 会话复盘）。',
    },
    {
      title: '离线回放与批量评测（后续）',
      detail: '计划接入离线批量回放、成本预估与批量评测报告；不占用在线评估 Token 周预算。',
    },
    {
      title: '基线对比（后续）',
      detail: '计划支持按 Profile / Playbook / 评估定义版本对比成功率与质量通过率，识别版本回归；当前按统一窗口展示在线数据。',
    },
  ]
})
</script>

<style scoped lang="less">
.placeholder-panel {
  background: #fff;
  border: 1px dashed #cbd5e1;
  border-radius: 8px;
  overflow: hidden;
}
.placeholder-panel > header {
  display: flex;
  align-items: baseline;
  gap: 8px;
  padding: 8px 12px;
  background: #fcfdff;
}
.panel-head { display: flex; align-items: baseline; gap: 8px; flex-wrap: wrap; }
.panel-head h3 { margin: 0; font-size: 12px; color: #475569; }
.panel-sub { color: #94a3b8; font-size: 10px; }
.placeholder-collapse { border-top: 1px solid #f1f5f9; border-bottom: 0; }
.placeholder-collapse :deep(.el-collapse-item__header) {
  height: 32px;
  line-height: 32px;
  font-size: 11px;
  color: #475569;
  padding: 0 12px;
  background: #fff;
  border-bottom-color: #f1f5f9;
}
.placeholder-collapse :deep(.el-collapse-item__wrap) { border-bottom-color: #f1f5f9; }
.placeholder-collapse :deep(.el-collapse-item__content) { padding: 6px 12px 9px; background: #fcfdff; }
.placeholder-text { margin: 0; color: #64748b; font-size: 10px; line-height: 1.7; }
</style>
