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
  conversationMode?: RoleplayConversationMode | null
  userPersona?: RoleplayUserPersona | null
  /** 结束方：USER=手动结束/生成复盘；CHARACTER=角色主动结束 */
  endedBy?: string | null
  /** 结束原因：USER_MANUAL / NATURAL_EXIT / BOUNDARY_EXIT */
  endReason?: string | null
  /** 角色主动结束时给用户看的摘要 */
  endSummary?: string | null
  startedAt?: string
  endedAt?: string | null
}

/** 角色主动结束对话事件载荷。 */
export interface RoleplayEndInfo {
  endType: string
  reason?: string
  summary?: string
}

/** 角色复盘成长档案：一次成功复盘的建议（不含评分/证据原文）。 */
export interface RoleplayGrowthArchiveEntry {
  id: string
  sessionId: string
  evaluationId: string
  conversationMode: RoleplayConversationMode
  overallComment?: string | null
  improvements: string[]
  flags: string[]
  createdAt?: string | null
}

/** 角色成长档案，按模式分组各自最近 2 条。 */
export interface RoleplayGrowthArchive {
  story: RoleplayGrowthArchiveEntry[]
  companion: RoleplayGrowthArchiveEntry[]
}

/** 会话级对话模式：剧情演绎（场景+开场白+必填用户身份）/ 自由陪伴（无开场白/无身份）。 */
export type RoleplayConversationMode = 'STORY' | 'COMPANION'

/** 剧情模式用户身份（自由陪伴不填）。 */
export interface RoleplayUserPersona {
  name: string
  identity: string
  relationship?: string
  background?: string
  appearance?: string
}

/** 开新会话请求。 */
export interface RoleplaySessionStartRequest {
  conversationMode: RoleplayConversationMode
  userPersona?: RoleplayUserPersona | null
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

/** 目录一键生成：候选集合。 */
export interface RoleplayWorkspaceCollection {
  id: string
  path: string
  language: string
  fileCount: number
  charCount: number
  chapterCount: number
  recommended: boolean
}

/** 目录一键生成：章节预览。 */
export interface RoleplayWorkspaceChapter {
  id: string
  label: string
  order: number
  fileCount: number
  charCount: number
  extra: boolean
}

/** 目录一键生成：忽略组。 */
export interface RoleplayWorkspaceIgnored {
  reason: string
  path: string
  fileCount: number
  bytes: number
}

/** 目录预扫描报告。 */
export interface RoleplayWorkspaceScan {
  sourcePath: string
  rootPath: string
  collections: RoleplayWorkspaceCollection[]
  selectedCollectionId: string
  chapters: RoleplayWorkspaceChapter[]
  ignored: RoleplayWorkspaceIgnored[]
  stats: {
    totalFiles: number
    totalBytes: number
    selectedFiles: number
    selectedBytes: number
    selectedChars: number
    chapterCount: number
    ignoredFiles: number
    ignoredBytes: number
  }
  warnings: string[]
}

/** 生成进度步骤。 */
export interface RoleplayWorkspaceStep {
  key: string
  label: string
  status: 'PENDING' | 'RUNNING' | 'SUCCEEDED' | 'FAILED' | 'SKIPPED' | string
  detail: string
}

/** 生成进度。 */
export interface RoleplayWorkspaceProgress {
  phase: string
  steps: RoleplayWorkspaceStep[]
  chaptersTotal: number
  chaptersDone: number
  mapTotal: number
  mapDone: number
  coverageNote: string
  failedChapters: string[]
  warnings: string[]
}

/** 草稿世界书条目（含篇章与来源引用）。 */
export interface RoleplayWorkspaceLorebookEntry {
  keys: string[]
  content: string
  priority: number
  position: 'BEFORE_ROLE' | 'AFTER_ROLE' | string
  enabled: boolean
  arc: string
  sourceRefs?: string[]
}

/** 草稿篇章视图。 */
export interface RoleplayWorkspaceArc {
  id: string
  label: string
  order: number
  sourceChapters: string[]
  summary: string
  keyState: string
  knowledgeBoundary: string[]
  charCount: number
}

/** Reviewer 问题。 */
export interface RoleplayWorkspaceReviewIssue {
  severity: 'WARN' | 'BLOCK' | string
  target?: string
  message: string
  evidenceRefs?: string[]
  suggestion?: string
}

/** 生成结果草稿。 */
export interface RoleplayWorkspacePayload {
  card: RoleplayCardRequest
  lorebookEntries: RoleplayWorkspaceLorebookEntry[]
  arcs: RoleplayWorkspaceArc[]
  initialArc: string
  targetCharacter?: string
  targetCandidates?: string[]
  selfCheck?: {
    mode: string
    totalChars: number
    sampledChars: number
    coveragePercent: number
    failedChapters: string[]
    warnings: string[]
    issues: RoleplayWorkspaceReviewIssue[]
    blocked: boolean
  }
  coverage?: {
    depth: string
    requestedDepth: string
    totalChars: number
    sampledChars: number
    mapCalls: number
    totalChunks: number
    selectedChunks: number
    failedChunks: number
    percent: number
  }
}

/** 目录一键生成任务。 */
export interface RoleplayWorkspaceImport {
  id: string
  status: 'PENDING' | 'RUNNING' | 'SUCCEEDED' | 'FAILED' | string
  jobId?: string | null
  sourcePath: string
  configJson?: string | null
  progress?: RoleplayWorkspaceProgress | null
  result?: RoleplayWorkspacePayload | null
  errorMessage?: string | null
  savedCharacterId?: string | null
  savedSessionId?: string | null
  createdAt?: string | null
  finishedAt?: string | null
  updatedAt?: string | null
}

/** 目录一键生成保存请求。 */
export interface RoleplayWorkspaceSaveRequest {
  card: RoleplayCardRequest
  lorebookEntries: RoleplayLorebookEntryRequest[]
  initialArc?: string
  startSession?: boolean
  autoKb?: boolean
  conversationMode?: RoleplayConversationMode
  userPersona?: RoleplayUserPersona | null
}

/** 目录一键生成保存结果。 */
export interface RoleplayWorkspaceSaveResult {
  characterId: string
  sessionId?: string | null
  initialArc: string
  kbBindings: RoleplayKnowledgeBinding[]
  warnings: string[]
  kbWarnings: string[]
}

/** 目录一键生成启动请求。 */
export interface RoleplayWorkspaceStartRequest {
  path: string
  collectionId?: string
  includeExtras?: boolean
  targetCharacter?: string
  targetAliases?: string[]
  depth?: 'auto' | 'quick' | 'standard' | 'deep' | string
  autoKb?: boolean
  autoStart?: boolean
}
