/** 金额展示。 */
export function formatMoney(v: number | null | undefined) {
  if (v === null || v === undefined || Number.isNaN(Number(v))) return '—'
  return Number(v).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 4 })
}

/** 比例展示。 */
export function formatPct(v: number | null | undefined) {
  if (v === null || v === undefined) return '—'
  return `${(Number(v) * 100).toFixed(1)}%`
}

/** 时间展示为 yyyy-MM-dd HH:mm:ss（兼容 ISO / 已格式化字符串）。 */
export function formatDateTime(v: unknown): string {
  if (v === null || v === undefined || v === '') return '—'
  const raw = String(v).trim()
  if (/^\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}$/.test(raw)) return raw
  const d = new Date(raw.includes('T') ? raw : raw.replace(' ', 'T'))
  if (Number.isNaN(d.getTime())) return raw
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`
}

const ACTION_LABELS: Record<string, string> = {
  BUY: '买入',
  SELL: '卖出',
  HOLD: '持有',
  FLAT: '空仓观望',
  // 历史数据里可能残留模型输出的同义词，展示层统一按「不操作」解释
  SKIP: '空仓观望',
  PASS: '空仓观望',
  WAIT: '空仓观望',
  NONE: '空仓观望',
}

const EXEC_STATUS_LABELS: Record<string, string> = {
  PENDING: '待确认',
  ORDERED: '已下单待成交',
  EXECUTED: '已成交',
  SKIPPED: '未成交',
  REJECTED: '已拒绝',
  DISMISSED: '已忽略',
}

const RUN_STATUS_LABELS: Record<string, string> = {
  PENDING: '排队中',
  RUNNING: '运行中',
  SUCCEEDED: '成功',
  FAILED: '失败',
}

const ORDER_STATUS_LABELS: Record<string, string> = {
  PENDING: '待成交',
  FILLED: '已成交',
  REJECTED: '已拒绝',
  CANCELLED: '已取消',
}

/** 跳过原因：让「已跳过」说得清为什么没成交。 */
const SKIP_REASON_LABELS: Record<string, string> = {
  NO_ORDER: '不产生委托（hold/flat）',
  LOT_BELOW_MIN: '按风险预算缩量后不足 1 手',
  UNSUPPORTED_ACTION: '模型给的动作不在允许范围（已按不操作处理）',
  MAX_POSITIONS: '持仓数量已满',
  SAME_TYPE_ETF: '同类 ETF 已持有',
  ADD_ON_FORBIDDEN: '已持有，禁止加仓',
  MISSING_STOP: '缺少止损',
  MISSING_PRICE: '缺少参考价',
  MISSING_SYMBOL: '缺少代码',
  MISSING_TAKE_PROFIT: '缺少止盈',
  NO_POSITION: '无持仓',
  IN_COOLDOWN: '冷却期内',
  BUY_PAUSED: '连亏暂停买入',
  DRAWDOWN_ETF_ONLY: '回撤期仅允许 ETF',
  COMMISSION_RATIO: '佣金占比过高',
  LIQUIDITY: '流动性不足',
  LIQUIDITY_UNKNOWN: '流动性未知',
  SUSPENDED: '停牌',
  LIMIT_UP: '涨停无法买入',
  LIMIT_DOWN: '跌停无法卖出',
  MAX_HOLD: '持有超期',
  STOP_LOSS: '触发止损',
  TAKE_PROFIT: '触发止盈',
  VALUE_TIER_NOT_BUY: '未达买入价值等级',
  LISTED_TOO_SHORT: '上市时间过短',
  PREMIUM_TOO_HIGH: '溢价过高',
  PREMIUM_UNAVAILABLE: '溢价未知',
  INVALID_QTY: '数量不合法',
  PRICE_COLLAR: '参考价偏离超过价格笼子',
  OUTSIDE_TRADING_WINDOW: '当前不在盘后交易时段',
  MARKET_CLOSED: '非交易日或行情未更新',
  QUOTE_UNAVAILABLE: '行情不可用',
  USER_CANCELLED: '用户已取消',
  VOLUME_LIMIT: '成交量占比不足一手',
  INSUFFICIENT_CASH: '现金不足',
  T1_LOCKED: 'T+1 锁定可卖不足',
}

/** 跳过原因文案；未知原因回退原始码，便于排查。 */
export function formatSkipReason(v: unknown): string {
  if (v === null || v === undefined || v === '') return '—'
  const raw = String(v).trim()
  const parts = raw.split(/[:：]/)
  const code = parts[0]?.trim().toUpperCase()
  const detail = parts.slice(1).join('：').trim()
  if (code && SKIP_REASON_LABELS[code]) {
    return detail || SKIP_REASON_LABELS[code]
  }
  return labelOf(SKIP_REASON_LABELS, raw)
}

function labelOf(map: Record<string, string>, v: unknown): string {
  if (v === null || v === undefined || v === '') return '—'
  const key = String(v).trim().toUpperCase()
  return map[key] ?? String(v)
}

/** 决策动作：BUY/SELL/HOLD/FLAT。 */
export function formatAction(v: unknown): string {
  return labelOf(ACTION_LABELS, v)
}

/** 决策执行状态。 */
export function formatExecStatus(v: unknown): string {
  return labelOf(EXEC_STATUS_LABELS, v)
}

/** 搜集/交易等轮次状态。 */
export function formatRunStatus(v: unknown): string {
  return labelOf(RUN_STATUS_LABELS, v)
}

/** 订单状态。 */
export function formatOrderStatus(v: unknown): string {
  return labelOf(ORDER_STATUS_LABELS, v)
}

/** Element Plus Tag 的 type。 */
export type ElTagType = 'primary' | 'success' | 'warning' | 'info' | 'danger'

export type EnumTagKind = 'action' | 'execStatus' | 'runStatus' | 'orderStatus'

const ACTION_TAG_TYPES: Record<string, ElTagType> = {
  BUY: 'danger',
  SELL: 'success',
  HOLD: 'warning',
  FLAT: 'info',
}

const EXEC_STATUS_TAG_TYPES: Record<string, ElTagType> = {
  PENDING: 'warning',
  ORDERED: 'primary',
  EXECUTED: 'success',
  SKIPPED: 'info',
  REJECTED: 'danger',
  DISMISSED: 'info',
}

const RUN_STATUS_TAG_TYPES: Record<string, ElTagType> = {
  PENDING: 'info',
  RUNNING: 'warning',
  SUCCEEDED: 'success',
  FAILED: 'danger',
}

const ORDER_STATUS_TAG_TYPES: Record<string, ElTagType> = {
  PENDING: 'warning',
  FILLED: 'success',
  REJECTED: 'danger',
  CANCELLED: 'info',
}

function typeOf(map: Record<string, ElTagType>, v: unknown): ElTagType {
  if (v === null || v === undefined || v === '') return 'info'
  const key = String(v).trim().toUpperCase()
  return map[key] ?? 'info'
}

/** 枚举值对应的 Tag 颜色。 */
export function tagTypeFor(kind: EnumTagKind, v: unknown): ElTagType {
  switch (kind) {
    case 'action':
      return typeOf(ACTION_TAG_TYPES, v)
    case 'execStatus':
      return typeOf(EXEC_STATUS_TAG_TYPES, v)
    case 'runStatus':
      return typeOf(RUN_STATUS_TAG_TYPES, v)
    case 'orderStatus':
      return typeOf(ORDER_STATUS_TAG_TYPES, v)
    default:
      return 'info'
  }
}

/** 枚举值中文标签。 */
export function formatEnumLabel(kind: EnumTagKind, v: unknown): string {
  switch (kind) {
    case 'action':
      return formatAction(v)
    case 'execStatus':
      return formatExecStatus(v)
    case 'runStatus':
      return formatRunStatus(v)
    case 'orderStatus':
      return formatOrderStatus(v)
    default:
      return v == null || v === '' ? '—' : String(v)
  }
}

/** 解析研究卡片 signalTags（JSON 数组或逗号分隔）。 */
export function parseSignalTags(v: unknown): string[] {
  if (v == null || v === '') return []
  const raw = String(v).trim()
  if (!raw) return []
  if (raw.startsWith('[')) {
    try {
      const parsed = JSON.parse(raw) as unknown
      if (Array.isArray(parsed)) {
        return parsed
          .map((item) => String(item ?? '').trim())
          .filter(Boolean)
      }
    } catch {
      /* fall through */
    }
  }
  return raw
    .split(/[,，;；|/]/)
    .map((part) => part.trim().replace(/^["']|["']$/g, ''))
    .filter(Boolean)
}
