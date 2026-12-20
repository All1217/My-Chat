import { ragClient } from '@/utils/http'
import type {
  RoleplayCard,
  RoleplayCardRequest,
  RoleplayCharacterArc,
  RoleplayCreationDraft,
  RoleplayCreationSaveRequest,
  RoleplayEvaluation,
  RoleplayEventSummary,
  RoleplayGrowthArchive,
  RoleplayKnowledgeBinding,
  RoleplayLorebookEntry,
  RoleplayLorebookEntryRequest,
  RoleplayMessage,
  RoleplaySession,
  RoleplaySessionArc,
  RoleplaySessionDetail,
  RoleplaySessionStartRequest,
  RoleplaySessionKnowledge,
  RoleplayWorkspaceImport,
  RoleplayWorkspaceSaveRequest,
  RoleplayWorkspaceSaveResult,
  RoleplayWorkspaceScan,
  RoleplayWorkspaceStartRequest,
} from '@/apps/roleplay/types'

/** 角色扮演 JSON API；NDJSON 对话见 api/stream.ts。 */
export const roleplayApi = {
  listCharacters: (keyword?: string) =>
    ragClient.get<RoleplayCard[]>('/ai/apps/roleplay/characters', {
      params: keyword ? { keyword } : undefined,
    }),

  getCharacter: (id: string) =>
    ragClient.get<RoleplayCard>(`/ai/apps/roleplay/characters/${id}`),

  createCharacter: (payload: RoleplayCardRequest) =>
    ragClient.post<RoleplayCard>('/ai/apps/roleplay/characters', payload),

  updateCharacter: (id: string, payload: RoleplayCardRequest) =>
    ragClient.put<RoleplayCard>(`/ai/apps/roleplay/characters/${id}`, payload),

  deleteCharacter: (id: string) =>
    ragClient.delete<void>(`/ai/apps/roleplay/characters/${id}`),

  templates: () =>
    ragClient.get<RoleplayCard[]>('/ai/apps/roleplay/templates'),

  copyTemplate: (key: string) =>
    ragClient.post<RoleplayCard>(`/ai/apps/roleplay/templates/${key}/copy`, {}),

  /** 角色当前篇章；ALL 表示通用。 */
  getCharacterArc: (characterId: string) =>
    ragClient.get<RoleplayCharacterArc>(`/ai/apps/roleplay/characters/${characterId}/arc`),

  /** 角色复盘成长档案：按模式分组，各最近 2 条。 */
  getGrowthArchive: (characterId: string) =>
    ragClient.get<RoleplayGrowthArchive>(`/ai/apps/roleplay/characters/${characterId}/growth-archive`),

  /** 清除角色复盘成长档案；传 mode 只清该模式（不传清全部）。 */
  clearGrowthArchive: (characterId: string, conversationMode?: string) =>
    ragClient.delete<number>(`/ai/apps/roleplay/characters/${characterId}/growth-archive`, {
      params: conversationMode ? { conversationMode } : undefined,
    }),

  /** 设置角色当前篇章；只影响之后新建的会话。 */
  updateCharacterArc: (characterId: string, arc: string) =>
    ragClient.put<RoleplayCharacterArc>(`/ai/apps/roleplay/characters/${characterId}/arc`, { arc }),

  startSession: (characterId: string, payload: RoleplaySessionStartRequest) =>
    ragClient.post<RoleplaySessionDetail>(
      `/ai/apps/roleplay/characters/${characterId}/sessions`,
      payload,
    ),

  listSessions: (characterId: string) =>
    ragClient.get<RoleplaySession[]>(`/ai/apps/roleplay/characters/${characterId}/sessions`),

  /** 修改会话标题（仅改展示标题，不影响会话数据/评估）。 */
  updateSessionTitle: (sessionId: string, title: string) =>
    ragClient.put<RoleplaySession>(`/ai/apps/roleplay/sessions/${sessionId}/title`, { title }),

  /** 角色绑定的知识库（含禁用行）。 */
  getCharacterKnowledge: (characterId: string) =>
    ragClient.get<RoleplayKnowledgeBinding[]>(`/ai/apps/roleplay/characters/${characterId}/knowledge-bases`),

  /** 替换角色绑定的知识库；items 为空表示清空；arc 省略时后端按 ALL 处理。 */
  replaceCharacterKnowledge: (
    characterId: string,
    items: Array<{ kbId: string; priority: number; enabled: boolean; arc?: string }>,
  ) =>
    ragClient.put<RoleplayKnowledgeBinding[]>(
      `/ai/apps/roleplay/characters/${characterId}/knowledge-bases`,
      { items },
    ),

  /** 会话篇章：生效篇章与角色当前篇章。 */
  getSessionArc: (sessionId: string) =>
    ragClient.get<RoleplaySessionArc>(`/ai/apps/roleplay/sessions/${sessionId}/arc`),

  /** 覆盖会话篇章；仅 ACTIVE 会话可改，只影响后续轮次。 */
  updateSessionArc: (sessionId: string, arc: string) =>
    ragClient.put<RoleplaySessionArc>(`/ai/apps/roleplay/sessions/${sessionId}/arc`, { arc }),

  /** 会话维度知识库：角色绑定、会话覆盖与生效列表。 */
  getSessionKnowledge: (sessionId: string) =>
    ragClient.get<RoleplaySessionKnowledge>(`/ai/apps/roleplay/sessions/${sessionId}/knowledge-bases`),

  /** 替换会话级覆盖绑定；items 为空表示清空并回退角色绑定；arc 省略时后端按 ALL 处理。 */
  replaceSessionKnowledge: (
    sessionId: string,
    items: Array<{ kbId: string; priority: number; enabled: boolean; arc?: string }>,
  ) =>
    ragClient.put<RoleplaySessionKnowledge>(
      `/ai/apps/roleplay/sessions/${sessionId}/knowledge-bases`,
      { items },
    ),

  /** 角色世界书条目（含禁用行，按优先级降序）。 */
  listLorebook: (characterId: string) =>
    ragClient.get<RoleplayLorebookEntry[]>(`/ai/apps/roleplay/characters/${characterId}/lorebook`),

  /** 新增世界书条目。 */
  createLorebook: (characterId: string, payload: RoleplayLorebookEntryRequest) =>
    ragClient.post<RoleplayLorebookEntry>(
      `/ai/apps/roleplay/characters/${characterId}/lorebook`,
      payload,
    ),

  /** 编辑世界书条目。 */
  updateLorebook: (entryId: string, payload: RoleplayLorebookEntryRequest) =>
    ragClient.put<RoleplayLorebookEntry>(`/ai/apps/roleplay/lorebook/${entryId}`, payload),

  /** 删除世界书条目。 */
  deleteLorebook: (entryId: string) =>
    ragClient.delete<void>(`/ai/apps/roleplay/lorebook/${entryId}`),

  /** 上传资料并提交异步抽取；返回 PENDING 草稿。 */
  extractCreation: (files: File[]) => {
    const formData = new FormData()
    for (const file of files) {
      formData.append('files', file)
    }
    return ragClient.post<RoleplayCreationDraft>('/ai/apps/roleplay/creation/extract', formData, {
      timeout: 60_000,
    })
  },

  /** 轮询创作草稿。 */
  getCreation: (draftId: string) =>
    ragClient.get<RoleplayCreationDraft>(`/ai/apps/roleplay/creation/${draftId}`),

  /** 保存人工编辑后的草稿为角色 + 世界书。 */
  saveCreation: (draftId: string, payload: RoleplayCreationSaveRequest) =>
    ragClient.post<RoleplayCard>(`/ai/apps/roleplay/creation/${draftId}/save`, payload),

  getSession: (sessionId: string) =>
    ragClient.get<RoleplaySessionDetail>(`/ai/apps/roleplay/sessions/${sessionId}`),

  messages: (sessionId: string) =>
    ragClient.get<RoleplayMessage[]>(`/ai/apps/roleplay/sessions/${sessionId}/messages`),

  endSession: (sessionId: string) =>
    ragClient.post<RoleplayEvaluation>(`/ai/apps/roleplay/sessions/${sessionId}/end`, {}),

  evaluation: (sessionId: string) =>
    ragClient.get<RoleplayEvaluation | null>(`/ai/apps/roleplay/sessions/${sessionId}/evaluation`),

  rerunEvaluation: (sessionId: string) =>
    ragClient.post<RoleplayEvaluation>(`/ai/apps/roleplay/sessions/${sessionId}/evaluation/rerun`, {}),

  events: (sessionId: string) =>
    ragClient.get<RoleplayEventSummary[]>(`/ai/apps/roleplay/sessions/${sessionId}/events`),

  /** 扫描服务端本地目录，返回识别报告（不落库、不调 LLM）。 */
  scanWorkspace: (payload: { path: string; collectionId?: string; includeExtras?: boolean }) =>
    ragClient.post<RoleplayWorkspaceScan>('/ai/apps/roleplay/creation/workspace/scan', payload, {
      timeout: 60_000,
    }),

  /** 启动目录一键生成（异步任务）。 */
  startWorkspace: (payload: RoleplayWorkspaceStartRequest) =>
    ragClient.post<RoleplayWorkspaceImport>('/ai/apps/roleplay/creation/workspace/start', payload, {
      timeout: 60_000,
    }),

  /** 轮询目录生成任务。 */
  getWorkspace: (id: string) =>
    ragClient.get<RoleplayWorkspaceImport>(`/ai/apps/roleplay/creation/workspace/${id}`),

  /** 失败后重试（复用已完成节点）。 */
  retryWorkspace: (id: string) =>
    ragClient.post<RoleplayWorkspaceImport>(`/ai/apps/roleplay/creation/workspace/${id}/retry`, {}),

  /** 保存草稿并（可选）直接开始聊天、自动建/绑知识库。 */
  saveWorkspace: (id: string, payload: RoleplayWorkspaceSaveRequest) =>
    ragClient.post<RoleplayWorkspaceSaveResult>(`/ai/apps/roleplay/creation/workspace/${id}/save`, payload, {
      timeout: 120_000,
    }),
}
