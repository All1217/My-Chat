<template>
  <div class="rp-session">
    <header class="rp-session-head">
      <div class="rp-session-head-left">
        <el-button text @click="back">← 角色</el-button>
        <div>
          <div class="rp-session-title">{{ detail?.session.title || '角色会话' }}</div>
          <div class="rp-session-sub">
            {{ detail?.session.characterName }} · {{ detail?.session.turnCount || 0 }} 轮
          </div>
        </div>
      </div>
      <div class="rp-session-head-right">
        <el-button :disabled="isStreaming" @click="endSession" :loading="ending">结束并评估</el-button>
      </div>
    </header>

    <div class="rp-session-body">
      <aside class="rp-aside">
        <div class="rp-aside-name">{{ detail?.card.name }}</div>
        <p class="rp-aside-tagline">{{ detail?.card.tagline }}</p>
        <div class="rp-aside-block">
          <label>人设</label>
          <p>{{ detail?.card.description }}</p>
        </div>
        <div class="rp-aside-block">
          <label>边界</label>
          <p>全年龄向；越界会以角色内方式拒绝。</p>
        </div>
      </aside>

      <section class="rp-chat">
        <div class="rp-messages">
          <ChatMessageList
            :messages="messages"
            :is-streaming="isStreaming"
            :streaming-content="streamingContent"
            :streaming-parts="[]"
            :actions="[]"
          />
        </div>
        <div class="rp-composer">
          <textarea
            v-model="inputText"
            rows="2"
            placeholder="以你的身份说点什么……（Enter 发送，Shift+Enter 换行）"
            @keydown.enter.exact.prevent="sendCurrent"
          />
          <div class="rp-composer-actions">
            <el-button v-if="isStreaming" @click="stopCurrent">停止</el-button>
            <el-button type="primary" :disabled="!inputText.trim() || isStreaming" @click="sendCurrent">
              发送
            </el-button>
          </div>
        </div>
      </section>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import ChatMessageList from '@/components/ChatMessageList.vue'
import { roleplayApi } from '@/apps/roleplay/api'
import type { RoleplaySessionDetail } from '@/apps/roleplay/types'
import { useRoleplayStream } from '@/apps/roleplay/composables/useRoleplayStream'

const route = useRoute()
const router = useRouter()
const detail = ref<RoleplaySessionDetail | null>(null)
const ending = ref(false)
const { messages, inputText, isStreaming, streamingContent, load, send, stop } = useRoleplayStream()

const sessionId = computed(() => String(route.params.sessionId || ''))

/** 加载会话与历史。 */
async function init() {
  try {
    detail.value = await roleplayApi.getSession(sessionId.value)
    await load(sessionId.value)
  } catch (error) {
    ElMessage.error((error as Error).message)
  }
}

/** 发送本轮。 */
function sendMessage() {
  send(sessionId.value)
}

/** 发送（模板绑定）。 */
function sendCurrent() {
  sendMessage()
}

/** 停止生成。 */
function stopCurrent() {
  stop()
}

/** 结束会话并进入复盘。 */
async function endSession() {
  ending.value = true
  try {
    await roleplayApi.endSession(sessionId.value)
    router.push({ name: 'app-roleplay-review', params: { sessionId: sessionId.value } })
  } catch (error) {
    ElMessage.error((error as Error).message)
  } finally {
    ending.value = false
  }
}

/** 返回角色详情。 */
function back() {
  const characterId = detail.value?.session.characterId
  if (characterId) {
    router.push({ name: 'app-roleplay-character', params: { characterId } })
  } else {
    router.push({ name: 'app-roleplay-library' })
  }
}

onMounted(init)
</script>

<style scoped lang="less">
.rp-session {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
}

.rp-session-head {
  flex-shrink: 0;
  height: 60px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 18px;
  background: #fff;
  border-bottom: 1px solid #e8e4f1;
}

.rp-session-head-left {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.rp-session-title {
  font-weight: 700;
  font-size: 15px;
}

.rp-session-sub {
  color: #8a8498;
  font-size: 11px;
  margin-top: 2px;
}

.rp-session-body {
  flex: 1;
  min-height: 0;
  display: flex;
  gap: 0;
  background: #f6f4fb;
}

.rp-aside {
  flex-shrink: 0;
  width: 260px;
  padding: 16px;
  overflow: auto;
  background: #fbfaff;
  border-right: 1px solid #e8e4f1;
}

.rp-aside-name {
  font-weight: 700;
  font-size: 16px;
}

.rp-aside-tagline {
  margin: 4px 0 14px;
  color: #8a8498;
  font-size: 12px;
}

.rp-aside-block {
  margin-bottom: 14px;

  label {
    display: block;
    color: #8a8498;
    font-size: 11px;
    margin-bottom: 4px;
  }

  p {
    margin: 0;
    font-size: 12px;
    line-height: 1.65;
    white-space: pre-wrap;
    color: #4d475a;
  }
}

.rp-chat {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  min-height: 0;
}

.rp-messages {
  flex: 1;
  min-height: 0;
  overflow: hidden;
}

.rp-composer {
  flex-shrink: 0;
  padding: 12px 16px 16px;
  background: #fff;
  border-top: 1px solid #e8e4f1;

  textarea {
    width: 100%;
    resize: none;
    border: 1px solid #ddd6ea;
    border-radius: 10px;
    padding: 10px 12px;
    font-size: 13px;
    line-height: 1.6;
    outline: none;
    font-family: inherit;

    &:focus {
      border-color: #9d48ff;
    }
  }
}

.rp-composer-actions {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
  margin-top: 8px;
}

@media (max-width: 860px) {
  .rp-aside {
    display: none;
  }
}
</style>
