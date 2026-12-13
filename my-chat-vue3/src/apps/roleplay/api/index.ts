import { ragClient } from '@/utils/http'
import type {
  RoleplayCard,
  RoleplayCardRequest,
  RoleplayEvaluation,
  RoleplayEventSummary,
  RoleplayMessage,
  RoleplaySession,
  RoleplaySessionDetail,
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

  startSession: (characterId: string) =>
    ragClient.post<RoleplaySessionDetail>(`/ai/apps/roleplay/characters/${characterId}/sessions`, {}),

  listSessions: (characterId: string) =>
    ragClient.get<RoleplaySession[]>(`/ai/apps/roleplay/characters/${characterId}/sessions`),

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
}
