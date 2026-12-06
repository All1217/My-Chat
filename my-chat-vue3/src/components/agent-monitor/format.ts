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
