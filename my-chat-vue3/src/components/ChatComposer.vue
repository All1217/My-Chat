<template>
  <div class="composer">
    <ComposerUsageRow :usage="usage" :expanded="expanded" @toggle="expanded = !expanded" />
    <UsageDetails v-if="expanded" :usage="usage" :busy="busy"
      @compress="$emit('compress')" @undo="$emit('undo')" />

    <ComposerAttachments :files="files" @remove="$emit('remove-file', $event)" />

    <slot name="before-textarea" />

    <textarea ref="textareaRef" :value="modelValue" :disabled="false" placeholder="输入你的问题……"
      rows="1" @input="onInput" @keydown.enter.exact.prevent="$emit('send')" />

    <div class="toolbar">
      <button class="round plus" title="添加附件" @click="fileInput?.click()">＋</button>
      <input ref="fileInput" class="file-input" type="file" multiple
        accept=".pdf,.txt,.md,text/plain,text/markdown,application/pdf"
        @change="$emit('files-selected', $event)" />

      <slot name="toolbar-left">
        <span v-if="workspaceName" class="tag">📁 {{ workspaceName }}</span>
        <span v-if="kbName" class="tag blue" @click="$emit('kb-click')">📚 {{ kbName }}</span>
      </slot>

      <span class="spacer" />
      <slot name="toolbar-right">
        <button v-for="action in actions" :key="action.id" class="round" :title="action.title"
          :disabled="action.disabled" @click="$emit('action', action.id)">
          {{ action.icon }}
        </button>
      </slot>

      <button v-if="isStreaming" class="round stop" title="停止生成" @click="$emit('stop')">■</button>
      <button v-else class="round" title="发送" :disabled="!modelValue.trim()" @click="$emit('send')">↑</button>
    </div>
  </div>
</template>

<script setup lang="ts">
import { nextTick, onMounted, ref, watch } from 'vue'
import ComposerUsageRow from '@/components/ComposerUsageRow.vue'
import UsageDetails from '@/components/UsageDetails.vue'
import ComposerAttachments from '@/components/ComposerAttachments.vue'
import type { ContextUsage } from '@/types/AiModule/streamEvents'
import type { ComposerAction } from '@/types/AiModule/chatActions'

const props = defineProps<{
  modelValue: string
  files: File[]
  usage: ContextUsage | null
  busy: boolean
  isStreaming: boolean
  workspaceName?: string | null
  kbName?: string | null
  actions: ComposerAction[]
}>()

const emit = defineEmits<{
  (e: 'update:modelValue', value: string): void
  (e: 'send'): void
  (e: 'stop'): void
  (e: 'compress'): void
  (e: 'undo'): void
  (e: 'files-selected', event: Event): void
  (e: 'remove-file', index: number): void
  (e: 'kb-click'): void
  (e: 'action', id: string): void
}>()

const expanded = ref(false)
const textareaRef = ref<HTMLTextAreaElement>()
const fileInput = ref<HTMLInputElement>()

/** 输入同步并自适应高度（56–180px）。 */
function onInput(event: Event) {
  const value = (event.target as HTMLTextAreaElement).value
  emit('update:modelValue', value)
  resize()
}

function resize() {
  const el = textareaRef.value
  if (!el) return
  const max = parseInt(getComputedStyle(el).getPropertyValue('--chat-textarea-max-height') || '180', 10) || 180
  el.style.height = 'auto'
  el.style.height = `${Math.min(max, Math.max(56, el.scrollHeight))}px`
}

watch(() => props.modelValue, () => nextTick(resize))
onMounted(resize)
</script>

<style scoped lang="less">
.composer {
  width: 100%;
  border: 1px solid #d8d5e8;
  border-radius: var(--chat-composer-radius, 14px);
  background: #fff;
  box-shadow: 0 6px 22px rgba(15, 23, 42, .06);
  overflow: hidden;
}

textarea {
  display: block;
  width: 100%;
  max-height: var(--chat-textarea-max-height, 180px);
  min-height: var(--chat-textarea-min-height, 56px);
  padding: 12px 14px 4px;
  border: 0;
  outline: 0;
  resize: none;
  font: inherit;
  color: #1f2328;
  background: transparent;
  overflow-y: auto;

  &::placeholder {
    color: #9ca3af;
  }
}

.file-input {
  display: none;
}

.toolbar {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 6px 10px 10px 12px;
}

.tag {
  padding: 2px 8px;
  border-radius: 999px;
  background: #fff8c5;
  color: #9a6700;
  font-size: 11.5px;
  white-space: nowrap;

  &.blue {
    background: #dbeafe;
    color: #1d4ed8;
    cursor: pointer;
  }
}

.spacer {
  flex: 1;
}

.round {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 32px;
  height: 32px;
  border: 0;
  border-radius: 50%;
  background: linear-gradient(135deg, #7c5cff, #a78bfa);
  color: #fff;
  font-size: 15px;
  cursor: pointer;

  &.plus {
    background: #fff;
    border: 1px solid #e5e7eb;
    color: #4b5563;
    font-size: 17px;
  }

  &.stop {
    background: #ef4444;
    font-size: 12px;
  }

  &:disabled {
    opacity: .45;
    cursor: not-allowed;
  }
}
</style>
