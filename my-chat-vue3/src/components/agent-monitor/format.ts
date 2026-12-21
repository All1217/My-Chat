/** 监测页共用格式化。 */
export function formatPct(value: number | null | undefined): string {
  if (value === null || value === undefined) return '—'
  return `${(Number(value) * 100).toFixed(1)}%`
}

/** 毫秒转短耗时。 */
export function formatDuration(ms: number | null | undefined): string {
  if (ms === null || ms === undefined) return '—'
  if (ms < 1000) return `${Math.round(ms)}ms`
  if (ms < 60_000) return `${(ms / 1000).toFixed(1)}s`
  return `${(ms / 60_000).toFixed(1)}m`
}

/** Token 紧凑显示。 */
export function formatTokens(value: number | null | undefined): string {
  if (value === null || value === undefined) return '—'
  if (value >= 1_000_000) return `${(value / 1_000_000).toFixed(2)}M`
  if (value >= 1000) return `${(value / 1000).toFixed(1)}k`
  return String(value)
}

/** 时间字符串兼容 ISO / 空格格式。 */
export function formatTime(value: unknown): string {
  if (value === null || value === undefined || value === '') return '—'
  const raw = String(value)
  return raw.replace('T', ' ').slice(0, 19)
}

/** 95% 置信区间显示，如 `[0.35, 0.78]`；任一端缺失显示「—」。 */
export function formatCi(low: number | null | undefined, high: number | null | undefined): string {
  if (low === null || low === undefined || high === null || high === undefined) return '—'
  return `[${Number(low).toFixed(2)}, ${Number(high).toFixed(2)}]`
}

/** 评分紧凑显示：整数不带小数，小数最多两位。 */
export function formatScore(value: number | null | undefined): string {
  if (value === null || value === undefined || Number.isNaN(Number(value))) return '—'
  const num = Number(value)
  return Number.isInteger(num) ? String(num) : num.toFixed(2).replace(/\.?0+$/, '')
}

/** 小时数显示：≥24h 转天，保留一位小数。 */
export function formatHours(hours: number | null | undefined): string {
  if (hours === null || hours === undefined || Number.isNaN(Number(hours))) return '—'
  const num = Number(hours)
  if (num >= 24) return `${(num / 24).toFixed(1)}d`
  return `${num.toFixed(1)}h`
}

/** 解析时间字符串（兼容 ISO / 空格格式）为毫秒时间戳；失败返回 null。 */
export function parseTimeMs(value: unknown): number | null {
  if (value === null || value === undefined || value === '') return null
  const raw = String(value).replace(' ', 'T')
  const ms = Date.parse(raw)
  return Number.isNaN(ms) ? null : ms
}

/** 计算两个时间字段之间的耗时（毫秒）；任一缺失或非法返回 null。 */
export function durationBetween(start: unknown, end: unknown): number | null {
  const from = parseTimeMs(start)
  const to = parseTimeMs(end)
  if (from === null || to === null) return null
  return Math.max(0, to - from)
}

/** 从路径中截取文件名（兼容 / 与 \）。 */
export function fileNameFromPath(path: string | null | undefined): string {
  if (!path) return ''
  const idx = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'))
  return idx >= 0 ? path.slice(idx + 1) : path
}
