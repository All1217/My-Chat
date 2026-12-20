import type { ChatStreamEvent } from '@/types/AiModule/streamEvents'

export interface RoleplayStreamHandlers {
  onEvent?: (event: ChatStreamEvent) => void
  onComplete?: () => void
  onError?: (error: Error) => void
}

/** 角色扮演 NDJSON 流；返回取消函数。 */
export function streamRoleplay(
  sessionId: string,
  prompt: string,
  supplement: string,
  supplementFirst: boolean,
  handlers: RoleplayStreamHandlers,
): () => void {
  const controller = new AbortController()
  const form = new FormData()
  form.append('prompt', prompt)
  if (supplement.trim()) {
    form.append('supplement', supplement)
  }
  form.append('supplementFirst', supplementFirst ? 'true' : 'false')
  form.append('format', 'ndjson')

  fetch(`/rag/ai/apps/roleplay/sessions/${encodeURIComponent(sessionId)}/chat?format=ndjson`, {
    method: 'POST',
    body: form,
    signal: controller.signal,
  })
    .then(async (response) => {
      if (!response.ok) {
        const raw = await response.text()
        throw new Error(parseError(raw, response.status))
      }
      if (!response.body) {
        throw new Error('响应体为空')
      }
      const reader = response.body.getReader()
      const decoder = new TextDecoder('utf-8')
      let buffer = ''
      while (true) {
        const { done, value } = await reader.read()
        if (done) {
          if (buffer.trim()) {
            emitLine(buffer, handlers)
          }
          handlers.onComplete?.()
          break
        }
        buffer += decoder.decode(value, { stream: true })
        const lines = buffer.split('\n')
        buffer = lines.pop() ?? ''
        for (const line of lines) {
          emitLine(line, handlers)
        }
      }
    })
    .catch((error: unknown) => {
      if (error instanceof Error && error.name === 'AbortError') {
        return
      }
      handlers.onError?.(error instanceof Error ? error : new Error(String(error)))
    })

  return () => controller.abort()
}

/** 解析单行 NDJSON。 */
function emitLine(line: string, handlers: RoleplayStreamHandlers): void {
  const text = line.trim()
  if (!text) return
  try {
    handlers.onEvent?.(JSON.parse(text) as ChatStreamEvent)
  } catch {
    // 非 JSON 行忽略，避免半包脏数据中断整轮
  }
}

/** 从 4xx/5xx 响应体提取可读错误。 */
function parseError(raw: string, status: number): string {
  try {
    const body = JSON.parse(raw) as { message?: string }
    if (body?.message) return body.message
  } catch {
    // 非 JSON
  }
  return raw || `请求失败（${status}）`
}
