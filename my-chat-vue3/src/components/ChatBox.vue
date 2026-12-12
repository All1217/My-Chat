<template>
  <div class="chat-box-root">
    <ChatMessageList ref="messageListRef" :messages="visibleMessages" :is-streaming="isStreaming"
      :streaming-content="streamingContent" :streaming-parts="streamingParts" :actions="messageActions"
      @action="handleMessageAction">
      <template #overlay>
        <button class="jump-btn" :title="isAtBottom ? '回到顶部' : '回到底部'"
          @click="isAtBottom ? jumpToTop() : jumpToBottom()">
          <ArrowUpBold v-if="isAtBottom" />
          <ArrowDownBold v-else />
        </button>
      </template>
    </ChatMessageList>

    <div class="composer-area">
      <ChatComposer v-model="inputText" :files="selectedFiles" :usage="contextUsage" :busy="compacting"
        :is-streaming="isStreaming" :workspace-name="chatStore.currentWorkspace"
        :kb-name="chatStore.currentChat?.kbId ? chatStore.getKbDisplayName(chatStore.currentChat.kbId) : ''"
        :actions="composerActions" @send="sendMessage" @stop="stopStreaming"
        @compress="compressContext" @undo="undoCompression"
        @files-selected="handleFileSelect" @remove-file="removeFile" @kb-click="goToKnowledgeStore">
        <template #toolbar-left>
          <span v-if="chatStore.currentWorkspace" class="tag">📁 {{ chatStore.currentWorkspace }}</span>
          <span v-if="chatStore.currentChat?.kbId" class="tag blue" @click="goToKnowledgeStore">
            📚 {{ chatStore.getKbDisplayName(chatStore.currentChat.kbId) }}
          </span>
        </template>
      </ChatComposer>
    </div>
  </div>
</template>

<script setup lang="ts">
import { nextTick, onMounted, ref, watch, type Component } from 'vue'
import { CopyDocument, ArrowDownBold, ArrowUpBold } from '@element-plus/icons-vue'
import ChatMessageList from '@/components/ChatMessageList.vue'
import ChatComposer from '@/components/ChatComposer.vue'
import { useChatStore } from '@/stores/chat'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useChatScroll } from '@/composables/useChatScroll'
import { useFileUpload } from '@/composables/useFileUpload'
import { useChatStream } from '@/composables/useChatStream'
import type { MessageAction } from '@/types/AiModule/chatActions'
import type { Message } from '@/types/AiModule/types'

const chatStore = useChatStore()
const router = useRouter()

const messageListRef = ref<InstanceType<typeof ChatMessageList>>()

// ---------- composable: 滚动 ----------
const {
  chatBoxulRef,
  isAtBottom,
  scrollToBottom,
  jumpToTop,
  jumpToBottom,
  updateIsAtBottom,
  connectStreaming,
} = useChatScroll()

// ---------- composable: 文件上传 ----------
const { selectedFiles, handleFileSelect, consumeFiles, formatFileSize } = useFileUpload()

// ---------- composable: 流式聊天 ----------
const {
  visibleMessages,
  inputText,
  isStreaming,
  streamingContent,
  streamingParts,
  contextUsage,
  compacting,
  compressContext,
  undoCompression,
  sendMessage,
  stopStreaming,
} = useChatStream(scrollToBottom, consumeFiles, formatFileSize)

connectStreaming(isStreaming)

/** 消息操作配置：以后新增引用/重试只加一项。 */
const messageActions: MessageAction[] = [
  { id: 'copy', title: '复制文本', icon: CopyDocument as Component },
]

/** 输入区工具栏扩展动作：当前为空，新增能力只加配置。 */
const composerActions: { id: string; title: string; icon?: string; disabled?: boolean }[] = []

/** 消息操作分发。 */
function handleMessageAction(id: string, message: Message) {
  if (id === 'copy') {
    copyText(message.text)
  }
}

function removeFile(index: number) {
  selectedFiles.value.splice(index, 1)
}

// 流式状态联动：消息变化时更新“是否在底部”
watch(visibleMessages, () => nextTick(() => updateIsAtBottom()))

onMounted(() => {
  chatBoxulRef.value = messageListRef.value?.scrollEl ?? undefined
  updateIsAtBottom()
})

function goToKnowledgeStore() {
  router.push({ name: 'store' })
}

function copyText(text: string) {
  navigator.clipboard.writeText(text).then(() => {
    ElMessage.success('复制成功')
  }).catch(() => {
    ElMessage.error('复制失败')
  })
}
</script>

<style scoped lang="less">
.chat-box-root {
  display: flex;
  flex-direction: column;
  flex: 1;
  min-height: 0;
  width: 100%;
  max-width: calc(var(--chat-content-max-width, 860px) + 52px);
  margin: 0 auto;
  padding: 0 0 16px;
}

.composer-area {
  flex-shrink: 0;
  padding: 8px 26px 0;
}

.jump-btn {
  position: absolute;
  right: 26px;
  bottom: 12px;
  z-index: 4;
  display: flex;
  align-items: center;
  justify-content: center;
  width: 30px;
  height: 30px;
  border: 0;
  border-radius: 50%;
  background: #fff;
  color: #4b5563;
  box-shadow: 0 2px 8px rgba(15, 23, 42, .16);
  cursor: pointer;

  svg {
    width: 16px;
    height: 16px;
  }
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
</style>
