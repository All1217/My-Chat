/**
 * DSH Host plugin: ask the user before the mcp-server-database write tools run.
 *
 * The plugin matches exact model-facing tool names `mcp__<serverName>__<tool>`
 * and returns `{ kind: 'ask' }` from `tools/pre-execute`. Under the `ask`
 * approval policy DSH routes the request to its approval UI; under `never`
 * every ask is rejected automatically, so writes fail closed.
 */

export const name = 'mcp-db-write-approval'
export const inject = ['tools']

const DEFAULT_SERVER_NAMES = ['crmdb']
const DEFAULT_TOOLS = ['insert_row', 'update_row', 'delete_row', 'execute_ddl']

function nonEmptyStringList(value, fallback) {
  if (!Array.isArray(value)) return fallback
  const items = value.filter(item => typeof item === 'string' && item.trim() !== '').map(item => item.trim())
  return items.length > 0 ? items : fallback
}

export function apply(ctx, config = {}) {
  const serverNames = nonEmptyStringList(config.serverNames, DEFAULT_SERVER_NAMES)
  const tools = nonEmptyStringList(config.tools, DEFAULT_TOOLS)
  const targets = new Set(serverNames.flatMap(serverName => tools.map(tool => `mcp__${serverName}__${tool}`)))

  ctx.effect(function* () {
    yield ctx.on('tools/pre-execute', async (exec, next) => {
      if (!targets.has(exec.name)) return next()
      const zh = `确认执行数据库写工具 ${exec.name}？`
      const en = `Approve database write tool ${exec.name}?`
      return {
        kind: 'ask',
        reason: `写数据库工具 ${exec.name} 需要用户确认`,
        displayReason: { zh, en },
      }
    })
  }, 'mcp-db-write-approval lifecycle')
}
