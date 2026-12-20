<template>
  <div class="rp-bubble-turn" :class="isUser ? 'is-user' : 'is-ai'">
    <div v-if="!isUser" class="rp-turn-avatar">
      <img v-if="avatarUrl" :src="avatarUrl" alt="角色头像" />
      <span v-else>{{ characterInitial }}</span>
    </div>
    <div class="rp-bubble-stack">
      <div
        v-for="(bubble, index) in bubbles"
        :key="index"
        class="rp-bubble"
        :class="[
          isUser ? 'rp-bubble-user' : 'rp-bubble-ai',
          bubble.kind === 'action' ? 'is-action' : 'is-speech',
          { 'is-streaming': streaming && index === bubbles.length - 1 },
        ]"
      >
        <span class="rp-bubble-text">{{ bubble.text }}</span>
        <span
          v-if="streaming && index === bubbles.length - 1"
          class="rp-streaming-caret"
        />
      </div>
      <div
        v-if="streaming && bubbles.length === 0"
        class="rp-bubble rp-bubble-ai is-action is-streaming"
      >
        <span class="rp-streaming-caret" />
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { parseRoleplayAssistantText, parseRoleplayUserText } from '@/apps/roleplay/utils/bubbles'

const props = defineProps<{
  role: 'USER' | 'ASSISTANT' | string
  text?: string
  streaming?: boolean
  avatarUrl?: string | null
  characterName?: string
}>()

const isUser = computed(() => props.role === 'USER')
const characterInitial = computed(() => props.characterName?.trim().slice(0, 1) || '角')
const bubbles = computed(() => isUser.value
  ? parseRoleplayUserText(props.text || '')
  : parseRoleplayAssistantText(props.text || ''))
</script>

<style scoped lang="less">
.rp-bubble-turn {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  min-width: 0;
  max-width: 100%;

  &.is-user {
    align-self: flex-end;
    justify-content: flex-end;
    max-width: 82%;
  }

  &.is-ai {
    align-self: flex-start;
    max-width: 100%;
  }
}

.rp-turn-avatar {
  flex-shrink: 0;
  width: 44px;
  height: 44px;
  overflow: hidden;
  display: flex;
  align-items: center;
  justify-content: center;
  background: linear-gradient(135deg, #9d48ff, #6f8cff);
  border-radius: 50%;
  color: #fff;
  font-size: 16px;
  font-weight: 700;

  img {
    width: 100%;
    height: 100%;
    object-fit: cover;
    display: block;
  }
}

.rp-bubble-stack {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 6px;
  min-width: 0;
  max-width: 100%;
}

.rp-bubble-turn.is-user .rp-bubble-stack {
  align-items: flex-end;
}

.rp-bubble {
  position: relative;
  box-sizing: border-box;
  max-width: 100%;
  padding: 9px 13px;
  font-size: 14px;
  line-height: 1.7;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  word-break: break-word;
  animation: bubble-in .18s ease-out;

  &.is-action {
    font-size: 13px;
  }

  &.rp-bubble-user {
    &.is-speech {
      color: #1f2328;
      background: #eaf2ff;
      border: 1px solid #d7e6ff;
      border-bottom-right-radius: 4px;
    }

    &.is-action {
      color: #5b4b78;
      background: #f5efff;
      border: 1px dashed #d7c5f5;
      border-bottom-right-radius: 4px;
    }
  }

  &.rp-bubble-ai {
    &.is-speech {
      color: #1f2328;
      background: #fff;
      border: 1px solid #e6dcf7;
      border-bottom-left-radius: 4px;
      box-shadow: 0 1px 2px rgba(90, 60, 140, .04);
    }

    &.is-action {
      color: #5c536d;
      background: #f8f5fe;
      border: 1px solid #ece4f8;
      border-bottom-left-radius: 4px;
    }
  }
}

.rp-bubble-text {
  white-space: pre-wrap;
}

.rp-streaming-caret {
  display: inline-block;
  width: 2px;
  height: 14px;
  margin-left: 3px;
  vertical-align: -2px;
  background: #7c5cff;
  animation: rp-caret-blink 1s steps(2, start) infinite;
}

@keyframes rp-caret-blink {
  to {
    opacity: 0;
  }
}

@keyframes bubble-in {
  from {
    opacity: 0;
    transform: translateY(3px);
  }
  to {
    opacity: 1;
    transform: translateY(0);
  }
}
</style>
