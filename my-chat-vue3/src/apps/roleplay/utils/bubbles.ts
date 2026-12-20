/** 角色扮演气泡解析与组装：与后端 RoleplayUserTurnComposer 的标记格式保持一致。 */

export const USER_TAG_SPEECH = '【话语】'
export const USER_TAG_SUPPLEMENT = '【动作/背景】'

export type RoleplayBubbleKind = 'speech' | 'action'

export interface RoleplayBubble {
  kind: RoleplayBubbleKind
  text: string
}

/** 用户输入按行拆气泡去空行。 */
function splitInputLines(text: string): string[] {
  return (text || '')
    .split(/\r?\n/)
    .map(line => line.trim())
    .filter(Boolean)
}

/** 本地即时展示用：与后端相同的标记文本（服务端会用同样的规则重新组装持久化）。 */
export function composeUserMessageText(
  speech: string,
  supplement: string,
  supplementFirst: boolean,
): string {
  const speechBubbles = splitInputLines(speech).map(line => `${USER_TAG_SPEECH}${line}`)
  const supplementBubbles = splitInputLines(supplement).map(line => `${USER_TAG_SUPPLEMENT}${line}`)
  return (supplementFirst
    ? [...supplementBubbles, ...speechBubbles]
    : [...speechBubbles, ...supplementBubbles]
  ).join('\n')
}

/** 解析用户消息：兼容旧的无标记文本（按行作为话语气泡）。 */
export function parseRoleplayUserText(text: string): RoleplayBubble[] {
  const bubbles: RoleplayBubble[] = []
  for (const line of (text || '').split(/\r?\n/)) {
    const trimmed = line.trim()
    if (!trimmed) continue
    if (trimmed.startsWith(USER_TAG_SUPPLEMENT)) {
      const content = trimmed.slice(USER_TAG_SUPPLEMENT.length).trim()
      if (content) bubbles.push({ kind: 'action', text: content })
    } else if (trimmed.startsWith(USER_TAG_SPEECH)) {
      const content = trimmed.slice(USER_TAG_SPEECH.length).trim()
      if (content) bubbles.push({ kind: 'speech', text: content })
    } else {
      bubbles.push({ kind: 'speech', text: trimmed })
    }
  }
  return bubbles
}

/** 角色回复按段落拆气泡；单一多行文本时退化为按行拆，保证至少能分开节拍。 */
function splitAssistantParagraphs(text: string): string[] {
  const normalized = (text || '').replace(/\r\n/g, '\n').trim()
  if (!normalized) return []
  let parts = normalized.split(/\n\s*\n+/).map(part => part.trim()).filter(Boolean)
  if (parts.length === 1 && normalized.includes('\n')) {
    parts = normalized.split(/\n+/).map(part => part.trim()).filter(Boolean)
  }
  return parts
}

/** 含引号的段落视为对白气泡，否则视为动作/神态/背景气泡。 */
function classifyAssistantBubble(text: string): RoleplayBubbleKind {
  return /[「」『』“”"]/.test(text) ? 'speech' : 'action'
}

/** 解析角色回复为多个气泡。 */
export function parseRoleplayAssistantText(text: string): RoleplayBubble[] {
  return splitAssistantParagraphs(text).map(part => ({
    kind: classifyAssistantBubble(part),
    text: part,
  }))
}
