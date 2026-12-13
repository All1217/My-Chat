import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import { roleplayApi } from '@/apps/roleplay/api'
import { streamRoleplay } from '@/apps/roleplay/api/stream'
import { MessageType } from '@/types/AiModule/enums'
import type { Message } from '@/types/AiModule/types'
import type { ChatStreamEvent } from '@/types/AiModule/streamEvents'

/** 角色扮演对话状态：加载历史、发送、流式归约、停止。 */
export function useRoleplayStream() {
  const messages = ref<Message[]>([])
  const inputText = ref('')
  const isStreaming = ref(false)
  const streamingContent = ref('')
  const loading = ref(false)

  let stopFn: (() => void) | null = null

  /** 加载会话历史。 */
  async function load(sessionId: string) {
    loading.value = true
    try {
      const rows = await roleplayApi.messages(sessionId)
      messages.value = rows.map(row => ({
        messageType: row.role === 'USER' ? MessageType.USER : MessageType.ASSISTANT,
        text: row.text,
      }))
    } finally {
      loading.value = false
    }
  }

  /** 发送本轮输入。 */
  function send(sessionId: string) {
    const text = inputText.value.trim()
    if (!text || isStreaming.value) return
    messages.value.push({ messageType: MessageType.USER, text })
    inputText.value = ''
    streamingContent.value = ''
    isStreaming.value = true

    stopFn = streamRoleplay(sessionId, text, {
      onEvent: (event: ChatStreamEvent) => {
        if (event.type === 'text_delta' && event.text) {
          streamingContent.value += event.text
        }
        if (event.type === 'error' && event.message) {
          ElMessage.warning(event.message)
        }
      },
      onComplete: () => {
        commit()
        isStreaming.value = false
        stopFn = null
      },
      onError: (error: Error) => {
        if (streamingContent.value.trim()) {
          commit()
        } else {
          messages.value.push({
            messageType: MessageType.ASSISTANT,
            text: `（本轮失败：${error.message}）`,
          })
        }
        isStreaming.value = false
        stopFn = null
      },
    })
  }

  /** 停止生成，保留已输出部分。 */
  function stop() {
    if (!stopFn) return
    stopFn()
    commit()
    isStreaming.value = false
    stopFn = null
  }

  /** 把流式正文提交为一条助手消息。 */
  function commit() {
    const text = streamingContent.value.trim()
    if (text) {
      messages.value.push({ messageType: MessageType.ASSISTANT, text })
    }
    streamingContent.value = ''
  }

  return { messages, inputText, isStreaming, streamingContent, loading, load, send, stop }
}
