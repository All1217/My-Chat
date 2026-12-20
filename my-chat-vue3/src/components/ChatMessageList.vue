<template>
  <div class="message-scroll">
    <div ref="scrollEl" class="message-list">
      <div v-if="messages.length === 0 && !isStreaming" class="empty-advice">
        <h1>在下方聊天框输入您想问的问题……</h1>
      </div>

      <template v-for="(msg, index) in messages" :key="index">
        <slot name="message" :message="msg" :index="index">
          <MessageItem :message="msg" :actions="actions"
            @action="(id, m) => $emit('action', id, m)" />
        </slot>
      </template>

      <slot v-if="isStreaming" name="streaming" :message="streamingMessage">
        <MessageItem :message="streamingMessage" :actions="[]" :streaming="true" />
      </slot>
    </div>

    <div v-if="showScrollbar" class="custom-scrollbar" @mousedown="startDrag">
      <div class="custom-scrollbar-thumb"
        :style="{ height: thumbHeight + '%', top: thumbTop + '%' }" />
    </div>

    <slot name="overlay" />
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import MessageItem from '@/components/MessageItem.vue'
import { MessageType } from '@/types/AiModule/enums'
import type { MessageAction } from '@/types/AiModule/chatActions'
import type { Message } from '@/types/AiModule/types'
import type { MessagePart } from '@/types/AiModule/streamEvents'

const props = defineProps<{
  messages: Message[]
  isStreaming: boolean
  streamingContent: string
  streamingParts: MessagePart[]
  actions: MessageAction[]
}>()
const emit = defineEmits<{
  (e: 'action', id: string, message: Message): void
  (e: 'scroll'): void
}>()
const scrollEl = ref<HTMLElement | null>(null)

/** 正在流式输出的临时消息，复用 MessageItem 渲染。 */
const streamingMessage = computed<Message>(() => ({
  messageType: MessageType.ASSISTANT,
  text: props.streamingContent,
  parts: props.streamingParts,
}))

// ---------- 自定义滚动条 ----------
const showScrollbar = ref(false)
const thumbHeight = ref(50)
const thumbTop = ref(0)
let dragState: { startY: number; startTop: number } | null = null

function updateThumb() {
  const el = scrollEl.value
  if (!el) return
  if (el.scrollHeight / el.clientHeight <= 1) {
    showScrollbar.value = false
    return
  }
  showScrollbar.value = true
  thumbHeight.value = (el.clientHeight / el.scrollHeight) * 100
  thumbTop.value = (el.scrollTop / (el.scrollHeight - el.clientHeight)) * (100 - thumbHeight.value)
  emit('scroll')
}

function startDrag(e: MouseEvent) {
  e.preventDefault()
  if (!(e.target as HTMLElement).closest('.custom-scrollbar-thumb')) return
  dragState = { startY: e.clientY, startTop: thumbTop.value }
  document.body.style.userSelect = 'none'
  document.addEventListener('mousemove', onDrag)
  document.addEventListener('mouseup', stopDrag)
}

function onDrag(e: MouseEvent) {
  const el = scrollEl.value
  if (!dragState || !el) return
  const deltaY = e.clientY - dragState.startY
  const trackHeight = el.clientHeight
  const thumbActualHeight = trackHeight * (thumbHeight.value / 100)
  const maxTop = trackHeight - thumbActualHeight
  const newTop = Math.max(0, Math.min(maxTop, (dragState.startTop / 100) * trackHeight + deltaY))
  thumbTop.value = (newTop / trackHeight) * 100
  const scrollRange = el.scrollHeight - el.clientHeight
  el.scrollTop = (newTop / (trackHeight - thumbActualHeight)) * scrollRange
}

function stopDrag() {
  dragState = null
  document.body.style.userSelect = ''
  document.removeEventListener('mousemove', onDrag)
  document.removeEventListener('mouseup', stopDrag)
}

function onScroll() {
  updateThumb()
}

watch(() => [props.messages.length, props.streamingContent.length],
  () => nextTick(updateThumb))
onMounted(() => {
  scrollEl.value?.addEventListener('scroll', onScroll)
  nextTick(updateThumb)
})
onUnmounted(() => {
  scrollEl.value?.removeEventListener('scroll', onScroll)
  document.removeEventListener('mousemove', onDrag)
  document.removeEventListener('mouseup', stopDrag)
})

defineExpose({ scrollEl })
</script>

<style scoped lang="less">
.message-scroll {
  position: relative;
  flex: 1;
  min-height: 0;
  overflow: hidden;
  padding: 20px 26px 6px;
}

.message-list {
  height: 100%;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: var(--chat-gap, 16px);
  max-width: var(--chat-content-max-width, 860px);
  margin: 0 auto;
  padding-bottom: 8px;

  &::-webkit-scrollbar {
    display: none;
  }
}

.empty-advice {
  margin: auto;
  text-align: center;
  color: #8b95a1;

  h1 {
    font-size: 18px;
    font-weight: 500;
  }
}

.custom-scrollbar {
  position: absolute;
  right: 4px;
  top: 12px;
  bottom: 12px;
  width: 6px;
  z-index: 3;

  .custom-scrollbar-thumb {
    position: absolute;
    right: 0;
    width: 100%;
    background: rgba(0, 0, 0, .22);
    border-radius: 4px;
    cursor: pointer;

    &:hover {
      background: rgba(0, 0, 0, .4);
    }
  }
}
</style>
