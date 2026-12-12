import { ragClient } from '@/utils/http'
import type { ChatSessionVO, ChatSessionDTO, Message } from '@/types/AiModule/types'
import type { ContextUsage } from '@/types/AiModule/streamEvents'

/** 手动压缩结果 */
export interface CompactionResponse {
  tokensBefore: number
  tokensAfter: number
  tokensSaved: number
  strategy: string
  summary: string
  compactionId: string
  canUndo: boolean
}

export const chatApi = {
  /** 获取会话列表（可选按 kbId 过滤） */
  getConversations: (kbId?: string) =>
    ragClient.get<ChatSessionVO[]>('/ai/history/getConversations', {
      params: kbId ? { kbId } : undefined,
    }),

  addConversation: (conversationId: string, kbId?: string, workDir?: string) =>
    ragClient.post<void>('/ai/history/addConversation', null, {
      params: {
        conversationId,
        ...(kbId ? { kbId } : {}),
        ...(workDir ? { workDir } : {}),
      },
    }),

  updateConversation: (dto: ChatSessionDTO) =>
    ragClient.post<void>('/ai/history/update', dto),

  deleteConversation: (id: string) =>
    ragClient.delete<void>('/ai/history/deleteById', { params: { id } }),

  getMessages: (conversationId: string) =>
    ragClient.get<Message[]>(`/ai/history/getMessages/${conversationId}`),

  /** 最近一轮上下文用量；无记录返回 null */
  getContextUsage: (chatId: string) =>
    ragClient.get<ContextUsage | null>('/ai/normalChat/usage', { params: { chatId } }),

  /** 手动压缩上下文 */
  compressContext: (chatId: string, keepRecentEvents = 20) =>
    ragClient.post<CompactionResponse>(`/ai/normalChat/${chatId}/compress`, {
      keepRecentEvents,
    }),

  /** 撤销最近一次压缩 */
  undoCompaction: (chatId: string) =>
    ragClient.post<boolean>(`/ai/normalChat/${chatId}/compress/undo`, {}),
}
