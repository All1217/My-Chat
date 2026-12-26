import type { AgentMonitorRun, AgentMonitorSummary } from '@/types/agentMonitor'
import type {
  AgentEvalAssessment,
  AgentEvalDefinition,
  AgentEvalIncident,
} from '@/types/agentEval'

/** Agent 运行与评估页导出格式。 */
export type AgentMonitorExportFormat = 'html' | 'json' | 'csv'

/** 导出所需的当前页面数据快照。 */
export interface AgentMonitorExportSnapshot {
  days: number
  scenario: string
  filters: {
    status?: string
    rootCause?: string
    quality?: string
    review?: string
  }
  summary: AgentMonitorSummary | null
  runs: AgentMonitorRun[]
  incidents: AgentEvalIncident[]
  reviewQueue: AgentEvalAssessment[]
  definitions: AgentEvalDefinition[]
}

/** 生成后的导出文件。 */
export interface AgentMonitorExportFile {
  filename: string
  content: string
  mime: string
}

const HTML_ESCAPE: Record<string, string> = {
  '&': '&amp;',
  '<': '&lt;',
  '>': '&gt;',
  '"': '&quot;',
  "'": '&#39;',
}

function esc(value: unknown): string {
  return String(value ?? '').replace(/[&<>"']/g, (ch) => HTML_ESCAPE[ch] ?? ch)
}

function csvEscape(value: unknown): string {
  if (value == null) return ''
  const text = typeof value === 'object' ? JSON.stringify(value) : String(value)
  return /[",\r\n]/.test(text) ? `"${text.replace(/"/g, '""')}"` : text
}

function pct(value: number | null | undefined): string {
  return value == null ? '—' : `${(value * 100).toFixed(1)}%`
}

function num(value: number | null | undefined, digits = 0): string {
  return value == null ? '—' : Number(value).toFixed(digits)
}

function fmtDuration(ms: number | null | undefined): string {
  if (ms == null) return '—'
  if (ms < 1000) return `${Math.round(ms)} ms`
  if (ms < 60_000) return `${(ms / 1000).toFixed(1)} s`
  return `${(ms / 60_000).toFixed(1)} min`
}

function fmtTokens(n: number | null | undefined): string {
  if (n == null) return '—'
  if (n >= 1_000_000) return `${(n / 1_000_000).toFixed(2)}M`
  if (n >= 1000) return `${(n / 1000).toFixed(1)}k`
  return String(n)
}

function stamp(date = new Date()): string {
  const p = (n: number) => String(n).padStart(2, '0')
  return `${date.getFullYear()}${p(date.getMonth() + 1)}${p(date.getDate())}_${p(date.getHours())}${p(date.getMinutes())}${p(date.getSeconds())}`
}

function isoTime(date = new Date()): string {
  const p = (n: number) => String(n).padStart(2, '0')
  return `${date.getFullYear()}-${p(date.getMonth() + 1)}-${p(date.getDate())} ${p(date.getHours())}:${p(date.getMinutes())}:${p(date.getSeconds())}`
}

function boolText(value: boolean | null | undefined): string {
  return value ? '是' : '否'
}

function statusTone(status: string | null | undefined): string {
  if (status === 'SUCCEEDED') return 'ok'
  if (status === 'FAILED' || status === 'FAIL') return 'bad'
  if (status === 'PAUSED' || status === 'WAITING_APPROVAL' || status === 'WARN') return 'warn'
  return 'muted'
}

function safeJson(value: unknown): string {
  return JSON.stringify(value, null, 2)
}

/** 生成运行明细 CSV（带 BOM，方便 Excel 直接打开）。 */
function buildCsv(snapshot: AgentMonitorExportSnapshot): string {
  const columns: Array<[string, (row: AgentMonitorRun) => unknown]> = [
    ['id', (r) => r.id],
    ['scenario', (r) => r.scenario],
    ['status', (r) => r.status],
    ['createdAt', (r) => r.createdAt],
    ['completedAt', (r) => r.completedAt],
    ['durationMs', (r) => r.durationMs],
    ['totalTokens', (r) => r.totalTokens],
    ['stepCount', (r) => r.stepCount],
    ['toolCount', (r) => r.toolCount],
    ['actionSteps', (r) => r.actionSteps],
    ['modelCalls', (r) => r.modelCalls],
    ['spanCount', (r) => r.spanCount],
    ['errorMessage', (r) => r.errorMessage],
    ['rootCauseCode', (r) => r.rootCauseCode],
    ['rootCauseTitle', (r) => r.rootCauseTitle],
    ['qualityVerdict', (r) => r.qualityVerdict],
    ['qualityScore', (r) => r.qualityScore],
    ['reviewStatus', (r) => r.reviewStatus],
    ['businessLabel', (r) => r.businessLabel],
    ['businessRef', (r) => r.businessRef],
    ['attemptNo', (r) => r.attemptNo],
    ['incidentId', (r) => r.incidentId],
    ['incidentStatus', (r) => r.incidentStatus],
  ]
  const lines = [columns.map(([name]) => name).join(',')]
  for (const run of snapshot.runs) {
    lines.push(columns.map(([, get]) => csvEscape(get(run))).join(','))
  }
  return `\uFEFF${lines.join('\r\n')}\r\n`
}

/** 生成 HTML 看板。 */
function buildHtml(snapshot: AgentMonitorExportSnapshot): string {
  const s = snapshot.summary
  const now = isoTime()
  const scope = snapshot.scenario || '全场景'
  const ev = s?.evaluation ?? null
  const runs = snapshot.runs
  const runLimitReached = runs.length >= 200
  const evalWindow = s ? `${esc(s.window.from)} ~ ${esc(s.window.to)} (${esc(s.window.zone)})` : ''
  const filtersText = [
    `天数：${snapshot.days}`,
    `场景：${scope}`,
    snapshot.filters.status ? `状态：${snapshot.filters.status}` : '',
    snapshot.filters.rootCause ? `根因：${snapshot.filters.rootCause}` : '',
    snapshot.filters.quality ? `质量：${snapshot.filters.quality}` : '',
    snapshot.filters.review ? `复核：${snapshot.filters.review}` : '',
  ].filter(Boolean).join(' · ')

  if (!s) {
    return `<!doctype html><html lang="zh-CN"><head><meta charset="utf-8"><title>Agent 运行与评估看板</title><style>${baseCss()}</style></head><body><main class="page"><header><h1>Agent 运行与评估</h1><p>${esc(now)} · ${esc(filtersText)}</p></header><section class="panel empty">暂无汇总数据，无法生成看板。请等待页面数据加载完成后重试。</section></main></body></html>`
  }

  const kpis = [
    ['运行数', String(s.totals.runs), `${s.windowDays} 天 · ${s.scenarios.length} 个场景`],
    ['成功率（终态口径）', pct(s.metrics.successRate), `n=${s.metrics.successRateN} · 95% CI ${pct(s.metrics.successRateCiLow)} ~ ${pct(s.metrics.successRateCiHigh)}`],
    ['动作步 / 工具', `${s.metrics.actionSteps} / ${s.metrics.tools}`, `模型调用 ${s.metrics.modelCalls} · Span ${s.metrics.spanCount}`],
    ['平均耗时', fmtDuration(s.metrics.avgDurationMs), `P50 ${fmtDuration(s.metrics.p50DurationMs)} · MAX ${fmtDuration(s.metrics.maxDurationMs)}`],
    ['Token（生成 / 评估）', fmtTokens(s.metrics.totalTokens), `平均 ${fmtTokens(s.metrics.avgTokens)}`],
    ['失败 · 待处理', String(s.totals.failed), `预算耗尽 ${s.totals.budgetExhausted} · 暂停 ${s.totals.paused} · 取消 ${s.totals.cancelled}`],
  ].map(([label, value, sub]) => `<div class="kpi"><div class="kpi-label">${esc(label)}</div><div class="kpi-value">${esc(value)}</div><div class="kpi-sub">${esc(sub)}</div></div>`).join('')

  const evalCards = ev ? `
    <div class="grid two">
      <section class="panel">
        <h2>质量评估</h2>
        <div class="stat-row"><span>已评 / 应评</span><b>${num(ev.quality.evaluated)} / ${num(ev.quality.eligible)}</b></div>
        <div class="stat-row"><span>PASS / WARN / FAIL</span><b><i class="dot ok"></i>${num(ev.quality.pass)} <i class="dot warn"></i>${num(ev.quality.warn)} <i class="dot bad"></i>${num(ev.quality.fail)}</b></div>
        <div class="stat-row"><span>已跳过 / 缺评估 / 评估失败</span><b>${num(ev.quality.skipped)} / ${num(ev.quality.missing)} / ${num(ev.quality.evalFailed)}</b></div>
        <div class="stat-row"><span>通过率</span><b>${pct(ev.quality.passRate)}（n=${num(ev.quality.passRateN)}）</b></div>
      </section>
      <section class="panel">
        <h2>事故与人工复核</h2>
        <div class="stat-row"><span>未关事故（OPEN / TRIAGED / …）</span><b>${num(ev.incidents.open)} / ${num(ev.incidents.triaged)} / ${num(ev.incidents.reproduced)} / ${num(ev.incidents.fixed)} / ${num(ev.incidents.verified)}</b></div>
        <div class="stat-row"><span>窗口内关闭</span><b>${num(ev.incidents.closedInWindow)}</b></div>
        <div class="stat-row"><span>待复核</span><b>${num(ev.reviews.pending)}（最久 ${num(ev.reviews.oldestPendingHours, 1)} 小时）</b></div>
        <div class="stat-row"><span>已复核 / 改判率</span><b>${num(ev.reviews.reviewed)} / ${pct(ev.reviews.overrideRate)}</b></div>
        <div class="stat-row"><span>评估 Token / 周预算</span><b>${fmtTokens(ev.cost.evalTokens)} / ${fmtTokens(ev.cost.weeklyEvalTokens)}（预算 ${fmtTokens(ev.cost.weeklyTokenBudget)}）</b></div>
      </section>
    </div>` : '<section class="panel empty">评估概览为空或评估功能未启用。</section>'

  const alerts = ev && ev.alerts.length ? `<section class="panel"><h2>评估告警</h2><ul class="plain">${ev.alerts.map((a) => `<li><span class="badge ${esc(statusTone(a.severity))}">${esc(a.severity)}</span> <b>${esc(a.label)}</b>：${esc(a.message)} <span class="muted">(${num(a.count)})</span></li>`).join('')}</ul></section>` : ''
  const todos = ev && ev.todo.length ? `<section class="panel"><h2>待办</h2><ul class="plain">${ev.todo.map((t) => `<li><b>${esc(t.label)}</b>：${num(t.count)} 项${t.oldestHours != null ? `，最久 ${num(t.oldestHours, 1)} 小时` : ''}</li>`).join('')}</ul></section>` : ''

  const maxTrend = Math.max(1, ...s.trend.map((p) => p.succeeded + p.failed + p.paused + p.other))
  const trendRows = s.trend.length ? s.trend.map((p) => {
    const w = (n: number) => Math.max(0, (n / maxTrend) * 360)
    return `<tr><td>${esc(p.date)}</td><td class="num">${p.succeeded}</td><td class="num">${p.failed}</td><td class="num">${p.paused}</td><td class="num">${p.other}</td><td><div class="bar"><i class="ok" style="width:${w(p.succeeded)}px"></i><i class="bad" style="width:${w(p.failed)}px"></i><i class="warn" style="width:${w(p.paused)}px"></i><i class="other" style="width:${w(p.other)}px"></i></div></td></tr>`
  }).join('') : '<tr><td colspan="6" class="muted">暂无趋势数据</td></tr>'

  const scenarioRows = s.scenarios.length ? s.scenarios.map((item) => `<tr><td>${esc(item.scenario)}</td><td class="num">${num(item.runs)}</td><td class="num">${pct(item.successRate)}</td><td class="num">${fmtDuration(item.avgDurationMs)}</td><td class="num">${fmtTokens(item.tokens)}</td></tr>`).join('') : '<tr><td colspan="5" class="muted">暂无场景数据</td></tr>'
  const failureRows = s.failures.length ? s.failures.map((f) => `<tr><td><code>${esc(f.rootCauseCode || f.code)}</code></td><td>${esc(f.reason)}</td><td class="num">${num(f.count)}</td><td>${esc(f.scenarios.join('、'))}</td><td>${esc(f.suggestion)}</td></tr>`).join('') : '<tr><td colspan="5" class="muted">暂无失败根因</td></tr>'

  const runRows = runs.length ? runs.map((r) => `<tr>
    <td><code>${esc(r.id)}</code></td><td>${esc(r.scenario)}</td><td><span class="badge ${esc(statusTone(r.status))}">${esc(r.status)}</span></td>
    <td>${esc(r.createdAt || '—')}</td><td>${esc(r.completedAt || '—')}</td><td class="num">${fmtDuration(r.durationMs)}</td><td class="num">${fmtTokens(r.totalTokens)}</td>
    <td class="num">${num(r.actionSteps)} / ${num(r.toolCount)}</td><td>${esc(r.rootCauseTitle || r.rootCauseCode || '')}</td><td>${esc(r.errorMessage || '')}</td>
  </tr>`).join('') : '<tr><td colspan="10" class="muted">暂无运行明细</td></tr>'

  const incidentRows = snapshot.incidents.length ? snapshot.incidents.map((i) => `<tr><td><code>${esc(i.id)}</code></td><td>${esc(i.scenario)}</td><td>${esc(i.rootCauseTitle || i.rootCauseCode)}</td><td><span class="badge ${esc(statusTone(i.status))}">${esc(i.status)}</span></td><td class="num">${num(i.occurrenceCount)}</td><td>${esc(i.lastSeenAt || i.createdAt || '')}</td></tr>`).join('') : '<tr><td colspan="6" class="muted">暂无事故</td></tr>'
  const reviewRows = snapshot.reviewQueue.length ? snapshot.reviewQueue.map((a) => `<tr><td><code>${esc(a.id)}</code></td><td>${esc(a.scenario)}</td><td>${esc(a.verdict)}</td><td>${esc(a.reviewStatus)}</td><td class="num">${a.score == null ? '—' : num(a.score, 2)}</td><td>${esc(a.createdAt || a.occurredAt || '')}</td></tr>`).join('') : '<tr><td colspan="6" class="muted">暂无待复核记录</td></tr>'
  const definitionRows = snapshot.definitions.length ? snapshot.definitions.map((d) => `<tr><td><code>${esc(d.id)}</code></td><td>${esc(d.family)}</td><td>${esc(d.definitionKey)}</td><td>${esc(d.status)}</td><td>${boolText(d.active)}</td><td>${esc(d.scenarioScope.join('、'))}</td></tr>`).join('') : '<tr><td colspan="6" class="muted">暂无评估定义</td></tr>'

  return `<!doctype html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>Agent 运行与评估看板 · ${esc(scope)}</title>
<style>${baseCss()}</style>
</head>
<body>
<main class="page">
  <header class="head">
    <div>
      <h1>Agent 运行与评估</h1>
      <p>通用基础设施 · 运行健康 / 质量 / 闭环 / 成本 · 只读导出 · ${esc(now)}</p>
    </div>
    <div class="meta">
      <span class="pill">${esc(scope)}</span><span class="pill">${snapshot.days} 天</span>
      ${runLimitReached ? '<span class="pill warn">运行明细受 200 条上限限制</span>' : ''}
    </div>
  </header>
  <section class="panel filters">
    <b>当前窗口</b>：${esc(evalWindow || '—')}<br>
    <b>筛选</b>：${esc(filtersText)}<br>
    <b>数据说明</b>：运行明细导出 ${num(runs.length)} 条${runLimitReached ? '（已达页面 200 条上限，实际运行总数见汇总）' : ''}；汇总运行数 ${num(s.totals.runs)}。
  </section>
  <section class="kpis">${kpis}</section>
  ${evalCards}
  ${alerts}
  ${todos}
  <div class="grid two">
    <section class="panel"><h2>每日运行趋势</h2><table><thead><tr><th>日期</th><th>成功</th><th>失败</th><th>暂停</th><th>其他</th><th>分布</th></tr></thead><tbody>${trendRows}</tbody></table></section>
    <section class="panel"><h2>场景运行对比</h2><table><thead><tr><th>场景</th><th>运行数</th><th>成功率</th><th>平均耗时</th><th>Token</th></tr></thead><tbody>${scenarioRows}</tbody></table></section>
  </div>
  <section class="panel"><h2>失败根因 Top</h2><div class="scroll"><table><thead><tr><th>根因</th><th>原因</th><th>次数</th><th>场景</th><th>建议</th></tr></thead><tbody>${failureRows}</tbody></table></div></section>
  <section class="panel"><h2>运行明细 <span class="muted">（${num(runs.length)} 条${runLimitReached ? '，上限 200' : ''}）</span></h2><div class="scroll"><table><thead><tr><th>Run ID</th><th>场景</th><th>状态</th><th>创建</th><th>完成</th><th>耗时</th><th>Token</th><th>动作/工具</th><th>根因</th><th>错误</th></tr></thead><tbody>${runRows}</tbody></table></div></section>
  <div class="grid two">
    <section class="panel"><h2>事故台账 <span class="muted">（${snapshot.incidents.length}）</span></h2><div class="scroll"><table><thead><tr><th>ID</th><th>场景</th><th>根因</th><th>状态</th><th>出现次数</th><th>最近发生</th></tr></thead><tbody>${incidentRows}</tbody></table></div></section>
    <section class="panel"><h2>人工复核队列 <span class="muted">（${snapshot.reviewQueue.length}）</span></h2><div class="scroll"><table><thead><tr><th>ID</th><th>场景</th><th>结论</th><th>复核状态</th><th>分数</th><th>时间</th></tr></thead><tbody>${reviewRows}</tbody></table></div></section>
  </div>
  <section class="panel"><h2>评估定义目录 <span class="muted">（${snapshot.definitions.length}）</span></h2><div class="scroll"><table><thead><tr><th>ID</th><th>family</th><th>key</th><th>状态</th><th>启用</th><th>场景范围</th></tr></thead><tbody>${definitionRows}</tbody></table></div></section>
  <footer>本文件由 My-Chat「Agent 运行与评估」页面导出，为当前页面已加载数据的只读快照，不包含之后的实时变化。</footer>
</main>
</body>
</html>`
}

function baseCss(): string {
  return `
*{box-sizing:border-box}
body{margin:0;background:#f1f5f9;color:#0f172a;font-family:"Segoe UI","PingFang SC","Microsoft YaHei",system-ui,sans-serif;font-size:13px;line-height:1.55}
.page{max-width:1240px;margin:0 auto;padding:28px 22px 48px}
.head{display:flex;justify-content:space-between;align-items:flex-start;gap:16px;flex-wrap:wrap;margin-bottom:14px}
h1{margin:0;color:#1e3a8a;font-size:26px;letter-spacing:-.3px}
h2{margin:0 0 12px;color:#14532d;font-size:15px}
.head p{margin:5px 0 0;color:#64748b}
.meta{display:flex;gap:8px;flex-wrap:wrap}
.pill{padding:4px 10px;border-radius:999px;background:#e0f2fe;color:#075985;font-weight:600}
.pill.warn{background:#fef3c7;color:#92400e}
.panel{background:#fff;border:1px solid #e2e8f0;border-radius:12px;padding:16px 18px;margin-bottom:14px;box-shadow:0 1px 2px rgba(15,23,42,.04);min-width:0}
.filters{color:#475569}
.kpis{display:grid;grid-template-columns:repeat(auto-fit,minmax(170px,1fr));gap:12px;margin-bottom:14px}
.kpi{background:#fff;border:1px solid #e2e8f0;border-radius:12px;padding:14px 16px}
.kpi-label{color:#64748b;font-size:12px}.kpi-value{font-size:24px;font-weight:800;color:#0f172a;margin:3px 0}.kpi-sub{color:#94a3b8;font-size:11px;white-space:normal;word-break:break-word}
.grid{display:grid;gap:14px}.grid.two{grid-template-columns:repeat(auto-fit,minmax(360px,1fr))}
.stat-row{display:flex;justify-content:space-between;gap:12px;padding:7px 0;border-bottom:1px dashed #e2e8f0}.stat-row:last-child{border-bottom:0}.stat-row span{color:#64748b}.stat-row b{text-align:right}
table{width:100%;border-collapse:collapse;font-size:12px}th{text-align:left;background:#f8fafc;color:#475569;font-weight:600;padding:8px 9px;border-bottom:1px solid #e2e8f0;white-space:nowrap}td{padding:7px 9px;border-bottom:1px solid #f1f5f9;vertical-align:top;word-break:break-word}tr:last-child td{border-bottom:0}.num{text-align:right;font-variant-numeric:tabular-nums;white-space:nowrap}
.scroll{overflow-x:auto}
code{font-family:ui-monospace,SFMono-Regular,Consolas,monospace;font-size:11px;color:#475569;word-break:break-all}
.badge{display:inline-block;padding:1px 7px;border-radius:999px;font-size:11px;font-weight:600;background:#e2e8f0;color:#475569;white-space:nowrap}.badge.ok{background:#dcfce7;color:#166534}.badge.bad{background:#fee2e2;color:#991b1b}.badge.warn{background:#fef3c7;color:#92400e}.badge.muted{background:#f1f5f9;color:#64748b}
.dot{display:inline-block;width:8px;height:8px;border-radius:50%;margin:0 4px 0 8px}.dot.ok,.bar i.ok{background:#22c55e}.dot.warn,.bar i.warn{background:#f59e0b}.dot.bad,.bar i.bad{background:#ef4444}.bar i.other{background:#94a3b8}
.bar{display:flex;height:9px;border-radius:999px;overflow:hidden;background:#f1f5f9;max-width:360px}.bar i{display:block;height:100%}
.plain{margin:0;padding-left:18px}.plain li{margin:5px 0}.empty{color:#64748b;text-align:center;padding:34px 18px}
.muted{color:#94a3b8;font-weight:400}
footer{color:#94a3b8;font-size:11px;text-align:center;margin-top:18px}
@media(max-width:700px){.page{padding:16px 10px 30px}.grid.two{grid-template-columns:1fr}}`
}

/** 生成 Agent 运行与评估导出文件。 */
export function buildAgentMonitorExport(
  snapshot: AgentMonitorExportSnapshot,
  format: AgentMonitorExportFormat,
): AgentMonitorExportFile {
  const scope = snapshot.scenario || 'all'
  const base = `agent-monitor_${scope}_${snapshot.days}d_${stamp()}`
  if (format === 'json') {
    return {
      filename: `${base}.json`,
      content: safeJson({
        exportedAt: isoTime(),
        filters: {
          days: snapshot.days,
          scenario: snapshot.scenario || null,
          runFilters: snapshot.filters,
        },
        summary: snapshot.summary,
        runs: snapshot.runs,
        incidents: snapshot.incidents,
        reviewQueue: snapshot.reviewQueue,
        definitions: snapshot.definitions,
        meta: {
          runsReturned: snapshot.runs.length,
          runsTotal: snapshot.summary?.totals.runs ?? null,
          runsLimit: 200,
          limitReached: snapshot.runs.length >= 200,
        },
      }),
      mime: 'application/json;charset=utf-8',
    }
  }
  if (format === 'csv') {
    return {
      filename: `${base}.csv`,
      content: buildCsv(snapshot),
      mime: 'text/csv;charset=utf-8',
    }
  }
  return {
    filename: `${base}.html`,
    content: buildHtml(snapshot),
    mime: 'text/html;charset=utf-8',
  }
}

/** 触发浏览器下载。 */
export function downloadAgentMonitorExport(file: AgentMonitorExportFile) {
  const blob = new Blob([file.content], { type: file.mime })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = file.filename
  document.body.appendChild(link)
  link.click()
  link.remove()
  URL.revokeObjectURL(url)
}
