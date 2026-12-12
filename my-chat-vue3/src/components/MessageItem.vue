<template>
  <div class="msg-item" :class="isUser ? 'msg-user' : 'msg-ai'">
    <template v-if="isUser">
      <p class="user-text">{{ message.text }}</p>
    </template>
    <div v-else class="ai-body">
      <AgentActivityTimeline :parts="message.parts" />
      <MarkdownRenderer v-if="message.text" :content="message.text" />
      <KbCitationTags :citations="uniqueKbCitations(message.parts)" />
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
}>()
defineEmits<{ (e: 'action', id: string, message: Message): void }>()

const isUser = computed(() => props.message.messageType === MessageType.USER)
</script>

<style scoped lang="less">
.msg-item {
  display: flex;
  flex-direction: column;
  max-width: 82%;
  font-size: 14px;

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
}
</style>
