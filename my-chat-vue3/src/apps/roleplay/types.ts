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
  chunkId?: string | null
  filename?: string | null
  knowledgeVerified?: boolean | null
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

/** 角色/会话的知识库绑定；arc=ALL 表示通用篇章。 */
export interface RoleplayKnowledgeBinding {
  id: string
  ownerType: string
  ownerId: string
  kbId: string
  kbName: string
  priority: number
  enabled: boolean
  arc: string
  createdAt?: string
  updatedAt?: string
}

/** 角色当前篇章视图；ALL 表示通用。 */
export interface RoleplayCharacterArc {
  currentArc: string
}

/** 会话篇章视图；storyArc 为生效篇章，characterArc 为角色当前篇章（仅提示）。 */
export interface RoleplaySessionArc {
  storyArc: string
  characterArc: string
}

/** 会话维度知识库视图。 */
export interface RoleplaySessionKnowledge {
  character: RoleplayKnowledgeBinding[]
  session: RoleplayKnowledgeBinding[]
  effective: RoleplayKnowledgeBinding[]
}

/** 知识库引用（来自 NDJSON step.args.citations）。 */
export interface RoleplayCitation {
  text?: string
  score?: number
  filename?: string
  documentId?: string
  kbId?: string
  chunkId?: string
  summary?: string
  kind?: string
  rank?: number
}

/** 世界书条目；arc=ALL 表示通用篇章。 */
export interface RoleplayLorebookEntry {
  id: string
  characterId: string
  keys: string[]
  content: string
  priority: number
  position: 'BEFORE_ROLE' | 'AFTER_ROLE' | string
  enabled: boolean
  arc: string
  createdAt?: string
  updatedAt?: string
}

/** 新增/编辑世界书条目请求；arc 省略时后端按 ALL（通用）处理（R3 创作不传）。 */
export interface RoleplayLorebookEntryRequest {
  keys: string[]
  content: string
  priority: number
  position: 'BEFORE_ROLE' | 'AFTER_ROLE' | string
  enabled: boolean
  arc?: string
}

/** 创作草稿中的世界书条目（与保存请求同形）。 */
export type RoleplayCreationLorebookItem = RoleplayLorebookEntryRequest

/** 创作抽取载荷：角色卡 + 世界书草稿。 */
export interface RoleplayCreationPayload {
  card: RoleplayCardRequest
  lorebookEntries: RoleplayCreationLorebookItem[]
}

/** 创作草稿。 */
export interface RoleplayCreationDraft {
  id: string
  status: 'PENDING' | 'RUNNING' | 'SUCCEEDED' | 'FAILED' | string
  jobId?: string | null
  sourceFiles: string[]
  draft?: RoleplayCreationPayload | null
  errorMessage?: string | null
  createdAt?: string | null
  finishedAt?: string | null
  updatedAt?: string | null
}

/** 保存创作草稿请求。 */
export interface RoleplayCreationSaveRequest {
  card: RoleplayCardRequest
  lorebookEntries: RoleplayLorebookEntryRequest[]
}
