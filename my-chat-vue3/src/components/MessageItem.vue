<template>
  <div class="msg-item" :class="isUser ? 'msg-user' : 'msg-ai'">
    <template v-if="isUser">
      <p class="user-text">{{ message.text }}</p>
    </template>
    <div v-else class="ai-body">
      <AgentActivityTimeline :parts="message.parts" />
      <!-- 兼容：整轮思考（旧数据 / 无 parts 的回合），步骤级思考已在时间线内展示 -->
      <details v-if="showTurnThinking" class="thinking-fold">
        <summary>思考过程 · {{ message.thinking?.length ?? 0 }} 字</summary>
        <pre class="thinking-pre">{{ message.thinking }}</pre>
      </details>
      <MarkdownRenderer v-if="message.text" :content="message.text" />
      <KbCitationTags :citations="uniqueKbCitations(message.parts)" />
      <span v-if="streaming" class="streaming-caret" />
    </div>

    <div v-if="actions.length || $slots.actions" class="msg-actions">
      <button v-for="action in actions" :key="action.id" class="msg-action" :title="action.title"
        :disabled="action.disabled" @click="$emit('action', action.id, message)">
        <component :is="action.icon" v-if="action.icon" class="action-icon" />
        <span v-else>{{ action.title }}</span>
      </button>
      <slot name="actions" :message="message" />
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import AgentActivityTimeline from '@/components/AgentActivityTimeline.vue'
import MarkdownRenderer from '@/components/MarkdownRenderer.vue'
import KbCitationTags from '@/components/KbCitationTags.vue'
import { MessageType } from '@/types/AiModule/enums'
import { uniqueKbCitations } from '@/types/AiModule/streamEvents'
import type { MessageAction } from '@/types/AiModule/chatActions'
import type { Message } from '@/types/AiModule/types'

const props = defineProps<{
  message: Message
  actions: MessageAction[]
  streaming?: boolean
}>()
defineEmits<{ (e: 'action', id: string, message: Message): void }>()

const isUser = computed(() => props.message.messageType === MessageType.USER)

/** 步骤级已有思考时不再重复展示整轮思考，避免同一段推理出现两次。 */
const showTurnThinking = computed(() => {
  const thinking = props.message.thinking
  if (!thinking || thinking.trim().length === 0) return false
  const steps = props.message.parts ?? []
  return !steps.some(part => part.type === 'step' && part.thinking?.trim())
})
</script>

<style scoped lang="less">
.msg-item {
  display: flex;
  flex-direction: column;
  max-width: 82%;
  font-size: 14px;

  .streaming-caret {
    display: inline-block;
    width: 2px;
    height: 15px;
    margin-left: 2px;
    vertical-align: -2px;
    background: #7c5cff;
    animation: caret-blink 1s steps(2, start) infinite;
  }

  &.msg-user {
    align-self: flex-end;

    .user-text {
      margin: 0;
      padding: 10px 13px;
      white-space: pre-wrap;
      color: #1f2328;
      background: #edf3fe;
      border-radius: 12px;
    }
  }

  &.msg-ai {
    align-self: flex-start;
    max-width: 100%;

    .ai-body {
      padding: 4px 2px;
      font-size: 14px;
      color: #1f2328;
      overflow-wrap: anywhere;
    }
  }

  .msg-actions {
    display: flex;
    gap: 8px;
    height: 22px;
    margin-top: 4px;
    align-items: center;
    opacity: 0.55;
    transition: opacity .15s;

    &:hover {
      opacity: 1;
    }
  }

  .msg-action {
    display: inline-flex;
    align-items: center;
    gap: 4px;
    padding: 0 2px;
    border: 0;
    background: transparent;
    color: #6b7280;
    font-size: 12px;
    cursor: pointer;

    &:hover {
      color: #4f46e5;
    }

    &:disabled {
      cursor: not-allowed;
      opacity: .4;
    }
  }

  .action-icon {
    width: 16px;
    height: 16px;
  }

  /* 整轮思考折叠（与 AgentActivityTimeline 的步骤级思考同款视觉） */
  .thinking-fold {
    margin-bottom: 8px;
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
    }

    &[open] > summary::before {
      transform: rotate(90deg);
    }
  }

  .thinking-pre {
    margin: 0;
    padding: 8px 12px;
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
}
@keyframes caret-blink {
  to {
    opacity: 0;
  }
}
</style>
