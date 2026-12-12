<template>
  <div class="chat-view">
    <aside class="sidebar" :class="{ collapsed: !chatStore.isSidebarOpen }">
      <ChatList />
    </aside>

    <main class="chat-main">
      <header class="chat-header">
        <button v-if="!chatStore.isSidebarOpen" class="icon-btn" title="展开侧边栏"
          @click="chatStore.openSidebar()">
          <Expand />
        </button>
        <span class="chat-title" :title="chatStore.currentTitle || ''">
          {{ chatStore.currentTitle || '新对话' }}
        </span>
        <div class="header-right">
          <span class="model-tag">DeepSeek-V4.1</span>
        </div>
      </header>

      <ChatBox />
    </main>
  </div>
</template>

<script setup lang="ts">
import ChatList from '@/components/ChatList.vue'
import ChatBox from '@/components/ChatBox.vue'
import { useChatStore } from '@/stores/chat'
import { onMounted } from 'vue'
import { useRoute } from 'vue-router'
import { generateChatId } from '@/utils/streamChat'
import { Expand } from '@element-plus/icons-vue'

const route = useRoute()
const chatStore = useChatStore()

onMounted(async () => {
  const qKbId = route.query.kbId as string | undefined
  if (qKbId) {
    const qKbName = route.query.kbName as string | undefined
    chatStore.setKbContext(qKbId, qKbName)
  }
  await chatStore.fetchChatList()
  if (!qKbId) {
    return
  }
  // 知识库入口：优先选中该库已有会话，没有则新建
  const kbConversations = chatStore.chatList.filter(c => c.kbId === qKbId)
  if (kbConversations.length > 0) {
    chatStore.selectConversation(kbConversations[0].conversationId)
  } else {
    const id = generateChatId()
    await chatStore.createConversation(id, qKbId)
  }
})
</script>

<style scoped lang="less">
.chat-view {
  display: flex;
  width: 100vw;
  height: 100dvh;
  overflow: hidden;
  background: #f7f8fa;
}

.sidebar {
  flex-shrink: 0;
  width: var(--chat-sidebar-width, 300px);
  height: 100%;
  overflow: hidden;
  background: #f9fafb;
  border-right: 1px solid #e5e7eb;
  transition: width .28s ease, border-color .28s;

  &.collapsed {
    width: 0;
    border-right-color: transparent;
  }
}

.chat-main {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  height: 100%;
}

.chat-header {
  flex-shrink: 0;
  display: flex;
  align-items: center;
  gap: 10px;
  height: var(--chat-header-height, 56px);
  padding: 0 18px;
  background: #fff;
  border-bottom: 1px solid #e5e7eb;
}

.icon-btn {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 30px;
  height: 30px;
  border: 0;
  border-radius: 8px;
  background: transparent;
  color: #4b5563;
  cursor: pointer;

  &:hover {
    background: #f3f4f6;
  }

  svg {
    width: 17px;
    height: 17px;
  }
}

.chat-title {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: 14px;
  font-weight: 600;
  color: #1f2328;
}

.header-right {
  margin-left: auto;
  display: flex;
  align-items: center;
  gap: 8px;
  flex-shrink: 0;
}

.model-tag {
  padding: 3px 9px;
  border-radius: 999px;
  background: #f3f4f6;
  color: #6b7280;
  font-size: 11.5px;
}
</style>
