<template>
  <div class="usage-row" :class="{ open: expanded }" @click="$emit('toggle')">
    <span class="ring" />
    <span class="usage-text">
      上下文 <b>{{ fmt(usage?.totalTokens) }} / {{ fmt(usage?.windowTokens) }}</b>
      · <b>{{ usage?.percent ?? 0 }}%</b>
    </span>
    <span class="track"><i :style="{ width: Math.min(100, usage?.percent ?? 0) + '%' }" /></span>
    <span v-if="usage?.estimated" class="estimate">估算</span>
    <span class="caret">▴</span>
  </div>
</template>

<script setup lang="ts">
import type { ContextUsage } from '@/types/AiModule/streamEvents'

defineProps<{ usage: ContextUsage | null; expanded: boolean }>()
defineEmits<{ (e: 'toggle'): void }>()

/** 千分位/缩写。 */
function fmt(n?: number): string {
  const v = n ?? 0
  return v >= 1000 ? `${(v / 1000).toFixed(1)}K` : String(v)
}
</script>

<style scoped lang="less">
.usage-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 7px 12px;
  border-bottom: 1px solid #f1f0fb;
  cursor: pointer;
  user-select: none;
  font-size: 12.5px;
  color: #374151;

  &:hover {
    background: #fcfbff;
  }

  b {
    font-weight: 600;
  }
}

.ring {
  width: 13px;
  height: 13px;
  border-radius: 50%;
  border: 3px solid #e9e7ff;
  border-top-color: #7c5cff;
  transform: rotate(45deg);
}

.track {
  flex: 1;
  height: 6px;
  border-radius: 999px;
  background: #e9e7ff;
  overflow: hidden;

  i {
    display: block;
    height: 100%;
    background: linear-gradient(90deg, #7c5cff, #a78bfa);
    transition: width .3s;
  }
}

.estimate {
  font-size: 11px;
  color: #9a6700;
  background: #fff8c5;
  border-radius: 999px;
  padding: 0 6px;
}

.caret {
  color: #9ca3af;
  font-size: 11px;
  transition: transform .2s;
}

.usage-row.open .caret {
  transform: rotate(180deg);
}
</style>
