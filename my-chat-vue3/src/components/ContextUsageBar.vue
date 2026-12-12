<template>
  <div class="usage-wrap">
    <div class="usage-bar" :class="{ open: visible }" @click="visible = !visible">
      <span class="ring" />
      <span class="usage-text">
        上下文
        <b>{{ fmt(usage?.totalTokens) }} / {{ fmt(usage?.windowTokens) }}</b>
        · <b>{{ usage?.percent ?? 0 }}%</b>
      </span>
      <span class="track"><i :style="{ width: Math.min(100, usage?.percent ?? 0) + '%' }" /></span>
      <span v-if="usage?.estimated" class="estimate">估算</span>
      <span class="caret">▴</span>
    </div>

    <div v-if="visible" class="panel" @click.stop>
      <div class="panel-head">
        <span>上下文构成</span>
        <span v-if="usage?.tokensSaved" class="saved">已节省 {{ fmt(usage.tokensSaved) }}</span>
      </div>
      <div v-for="row in rows" :key="row.key" class="row">
        <span class="label"><i :style="{ background: row.color }" />{{ row.name }}</span>
        <span class="mini"><i :style="{ width: row.width + '%', background: row.color }" /></span>
        <span class="num">{{ fmt(row.value) }}</span>
      </div>
      <div class="actions">
        <button class="primary" :disabled="busy || !usage" @click="$emit('compress')">
          {{ busy ? '压缩中…' : '压缩上下文' }}
        </button>
        <button v-if="usage?.canUndo" :disabled="busy" @click="$emit('undo')">撤销本次压缩</button>
        <span class="hint">{{ hint }}</span>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import type { ContextUsage } from '@/types/AiModule/streamEvents'

const props = defineProps<{ usage: ContextUsage | null; busy: boolean }>()
defineEmits<{ (e: 'compress'): void; (e: 'undo'): void }>()

const visible = ref(false)

/** 千分位/缩写 */
function fmt(n?: number): string {
  const v = n ?? 0
  if (v >= 1000) return `${(v / 1000).toFixed(1)}K`
  return String(v)
}

/** 四类 + 其他，宽度按总量占比 */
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

<style scoped>
.usage-wrap { position: relative; margin-bottom: 8px; }
.usage-bar {
  display: flex; align-items: center; gap: 10px; padding: 7px 10px;
  border: 1px solid var(--el-border-color, #e5e7eb); border-radius: 10px;
  background: #fcfcfd; cursor: pointer; user-select: none;
}
.usage-bar:hover { border-color: #cfc8ff; }
.ring {
  width: 14px; height: 14px; border-radius: 50%;
  border: 3px solid #e9e7ff; border-top-color: #7c5cff; transform: rotate(45deg);
}
.usage-text { font-size: 12.5px; color: #374151; white-space: nowrap; }
.usage-text b { font-weight: 600; }
.track { flex: 1; height: 6px; border-radius: 999px; background: #e9e7ff; overflow: hidden; }
.track i { display: block; height: 100%; background: linear-gradient(90deg, #7c5cff, #a78bfa); transition: width .3s; }
.estimate { font-size: 11px; color: #9a6700; background: #fff8c5; border-radius: 999px; padding: 0 6px; }
.caret { color: #9ca3af; font-size: 12px; transition: transform .2s; }
.usage-bar.open .caret { transform: rotate(180deg); }
.panel {
  position: absolute; left: 0; right: 0; bottom: 42px; z-index: 8;
  background: #fff; border: 1px solid var(--el-border-color, #e5e7eb); border-radius: 12px;
  box-shadow: 0 12px 30px rgba(15, 23, 42, .14); padding: 12px 14px;
}
.panel-head { display: flex; justify-content: space-between; font-size: 13px; font-weight: 600; color: #374151; margin-bottom: 8px; }
.saved { color: #16a34a; font-weight: 500; font-size: 12px; }
.row { display: grid; grid-template-columns: 92px 1fr 48px; gap: 8px; align-items: center; margin: 6px 0; font-size: 12.5px; }
.label { display: flex; align-items: center; gap: 6px; color: #4b5563; }
.label i { width: 9px; height: 9px; border-radius: 2px; display: inline-block; }
.mini { height: 5px; border-radius: 999px; background: #f1f0fb; overflow: hidden; }
.mini i { display: block; height: 100%; }
.num { text-align: right; color: #6b7280; font-variant-numeric: tabular-nums; }
.actions { display: flex; gap: 10px; align-items: center; margin-top: 12px; }
.actions button {
  border: 1px solid var(--el-border-color, #e5e7eb); background: #fff; color: #374151;
  border-radius: 8px; padding: 6px 11px; font-size: 12.5px; cursor: pointer;
}
.actions button.primary { background: #7c5cff; border-color: #7c5cff; color: #fff; }
.actions button:disabled { opacity: .45; cursor: not-allowed; }
.hint { margin-left: auto; color: #9ca3af; font-size: 11.5px; }
</style>
