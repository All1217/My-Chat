<template>
  <div class="usage-detail">
    <div v-for="row in rows" :key="row.key" class="urow">
      <span class="label"><i :style="{ background: row.color }" />{{ row.name }}</span>
      <span class="mini"><i :style="{ width: row.width + '%', background: row.color }" /></span>
      <span class="num">{{ fmt(row.value) }}</span>
    </div>
    <div class="uactions">
      <button class="btn primary" :disabled="busy || !usage" @click="$emit('compress')">
        {{ busy ? '压缩中…' : '压缩上下文' }}
      </button>
      <button v-if="usage?.canUndo" class="btn" :disabled="busy" @click="$emit('undo')">
        撤销本次压缩
      </button>
      <span class="hint">{{ hint }}</span>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import type { ContextUsage } from '@/types/AiModule/streamEvents'

const props = defineProps<{ usage: ContextUsage | null; busy: boolean }>()
defineEmits<{ (e: 'compress'): void; (e: 'undo'): void }>()

/** 千分位/缩写。 */
function fmt(n?: number): string {
  const v = n ?? 0
  return v >= 1000 ? `${(v / 1000).toFixed(1)}K` : String(v)
}

/** 四类 + 其他，宽度按总量占比。 */
const rows = computed(() => {
  const b = props.usage?.breakdown ?? {}
  const total = Math.max(1, props.usage?.totalTokens ?? 0)
  const defs = [
    { key: 'systemPrompt', name: '系统提示', color: '#8b5cf6', value: b.systemPrompt ?? 0 },
    { key: 'toolDefinitions', name: '工具定义', color: '#22c55e', value: b.toolDefinitions ?? 0 },
    { key: 'dialogueMemory', name: '对话与记忆', color: '#3b82f6', value: b.dialogueMemory ?? 0 },
    { key: 'toolResults', name: '工具结果', color: '#f59e0b', value: b.toolResults ?? 0 },
    { key: 'other', name: '其他', color: '#94a3b8', value: b.other ?? 0 },
  ]
  return defs.map(d => ({ ...d, width: Math.round((d.value / total) * 100) }))
})

const hint = computed(() => {
  if (!props.usage) return '发送一轮后显示用量'
  if (props.usage.canUndo) return '已压缩，可撤销一次'
  return '压缩会保留最近对话，摘要较早内容'
})
</script>

<style scoped lang="less">
.usage-detail {
  padding: 8px 12px 12px;
  border-bottom: 1px solid #f1f0fb;
  background: #fcfbff;
}

.urow {
  display: grid;
  grid-template-columns: 96px 1fr 50px;
  gap: 8px;
  align-items: center;
  margin: 6px 0;
  font-size: 12px;

  .label {
    display: flex;
    align-items: center;
    gap: 6px;
    color: #4b5563;

    i {
      width: 9px;
      height: 9px;
      border-radius: 2px;
    }
  }

  .mini {
    height: 5px;
    border-radius: 999px;
    background: #f1f0fb;
    overflow: hidden;

    i {
      display: block;
      height: 100%;
    }
  }

  .num {
    text-align: right;
    color: #6b7280;
    font-variant-numeric: tabular-nums;
  }
}

.uactions {
  display: flex;
  gap: 8px;
  align-items: center;
  margin-top: 10px;

  .hint {
    margin-left: auto;
    color: #9ca3af;
    font-size: 11.5px;
  }
}

.btn {
  border: 1px solid var(--el-border-color, #e5e7eb);
  background: #fff;
  color: #374151;
  border-radius: 8px;
  padding: 6px 10px;
  font-size: 12px;
  cursor: pointer;

  &.primary {
    background: #7c5cff;
    border-color: #7c5cff;
    color: #fff;
  }

  &:disabled {
    opacity: .45;
    cursor: not-allowed;
  }
}
</style>
