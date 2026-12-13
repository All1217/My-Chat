/** 角色扮演前端类型，与后端 VO 对齐。 */

export interface RoleplayCard {
  id: string
  name: string
  tagline: string
  summary: string
  description: string
  personality: string
  scenario: string
  firstMessage: string
  exampleDialogue: string
  systemPrompt: string
  tags: string[]
  avatarUrl?: string | null
  source: string
  builtinKey?: string | null
  status: string
  cardVersion: number
  createdAt?: string
  updatedAt?: string
}

export interface RoleplayCardRequest {
  name: string
  tagline: string
  description: string
  personality: string
  scenario: string
  firstMessage: string
  exampleDialogue: string
  systemPrompt: string
  tags: string[]
  avatarUrl?: string | null
  extensions?: Record<string, unknown>
}

export interface RoleplaySession {
  id: string
  characterId: string
  characterName: string
  title: string
  status: string
  turnCount: number
  openingMessage: string
  evaluationId?: string | null
  startedAt?: string
  endedAt?: string | null
}

export interface RoleplayMessage {
  index: number
  role: string
  text: string
}

export interface RoleplayEvidence {
  messageIndex: number
  role: string
  quote: string
  verified: boolean
}

export interface RoleplayDimension {
  key: string
  name: string
  score: number
  comment: string
  verified: boolean
  evidence: RoleplayEvidence[]
}

export interface RoleplayEvaluation {
  id: string
  sessionId: string
  status: string
  rubricVersion: string
  overallScore?: number | null
  overallComment?: string | null
  improvements: string[]
  flags: string[]
  modelName?: string | null
  errorMessage?: string | null
  createdAt?: string
  finishedAt?: string | null
  dimensions: RoleplayDimension[]
}

export interface RoleplaySessionDetail {
  session: RoleplaySession
  card: RoleplayCard
  evaluation?: RoleplayEvaluation | null
}

export interface RoleplayEventSummary {
  type: string
  turnNo?: number | null
  payload: Record<string, unknown>
  createdAt?: string
}
