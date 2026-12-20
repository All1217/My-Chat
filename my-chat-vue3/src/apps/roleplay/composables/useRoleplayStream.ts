import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import { roleplayApi } from '@/apps/roleplay/api'
import { streamRoleplay } from '@/apps/roleplay/api/stream'
import { MessageType } from '@/types/AiModule/enums'
import type { Message } from '@/types/AiModule/types'
import type { ChatStreamEvent } from '@/types/AiModule/streamEvents'
import type { RoleplayCitation, RoleplayEndInfo } from '@/apps/roleplay/types'
import { composeUserMessageText } from '@/apps/roleplay/utils/bubbles'

/** 角色扮演对话状态：加载历史、发送、流式归约、停止。 */
export function useRoleplayStream() {
  const messages = ref<Message[]>([])
  const citations = ref<RoleplayCitation[]>([])
  const inputText = ref('')
  const supplementText = ref('')
  const supplementFirst = ref(true)
  const isStreaming = ref(false)
  const streamingContent = ref('')
  const loading = ref(false)
  const ended = ref(false)
  const endInfo = ref<RoleplayEndInfo | null>(null)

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
      citations.value = []
    } finally {
      loading.value = false
    }
  }

  /** 发送本轮输入。 */
  function send(sessionId: string) {
    const speech = inputText.value.trim()
    const supplement = supplementText.value.trim()
    if ((!speech && !supplement) || isStreaming.value) return
    const composed = composeUserMessageText(speech, supplement, supplementFirst.value)
    messages.value.push({ messageType: MessageType.USER, text: composed })
    inputText.value = ''
    supplementText.value = ''
    streamingContent.value = ''
    citations.value = []
    ended.value = false
    endInfo.value = null
    isStreaming.value = true

    stopFn = streamRoleplay(sessionId, speech, supplement, supplementFirst.value, {
      onEvent: (event: ChatStreamEvent) => {
        if (event.type === 'text_delta' && event.text) {
          streamingContent.value += event.text
        }
        // 知识检索引用：复用 step 事件的 args.citations，不新增 NDJSON 协议
        if (event.type === 'step' && event.name === 'roleplay_knowledge') {
          const args = event.args as { citations?: RoleplayCitation[] } | undefined
          if (Array.isArray(args?.citations)) {
            citations.value = args.citations
          }
        }
        if (event.type === 'roleplay_end') {
          const args = (event.args || {}) as { endType?: string; reason?: string; summary?: string }
          endInfo.value = {
            endType: String(args.endType || event.name || 'NATURAL_EXIT'),
            reason: String(args.reason || ''),
            summary: String(args.summary || event.message || ''),
          }
          ended.value = true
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

  return {
    messages, citations, inputText, supplementText, supplementFirst,
    isStreaming, streamingContent, loading,
    ended, endInfo, load, send, stop,
  }
}
