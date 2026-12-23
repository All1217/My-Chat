<template>
  <div class="replay">
    <div class="replay-head">
      <div>
        <h1>策略回放</h1>
        <p>独立沙箱：均线交叉 + 次日开盘执行，复用滑点/价差/整手/费用/T+1；不影响实时账户</p>
      </div>
      <el-button size="small" :loading="loading" @click="refreshAll">刷新</el-button>
    </div>

    <section class="panel">
      <div class="panel-head">
        <h2>新建回放</h2>
        <span class="meta">仅 A 股/ETF · 前复权日 K · 最多 10 个标的、4 组参数、3 年区间</span>
      </div>
      <div class="base-form">
        <el-input v-model="form.name" size="small" placeholder="名称（可选）" style="width: 160px" />
        <el-input
          v-model="form.symbolsText"
          size="small"
          placeholder="代码，逗号分隔，如 600519,510300"
          style="width: 260px"
        />
        <el-date-picker
          v-model="form.startDate"
          size="small"
          type="date"
          value-format="YYYY-MM-DD"
          placeholder="开始日期"
          style="width: 150px"
        />
        <el-date-picker
          v-model="form.endDate"
          size="small"
          type="date"
          value-format="YYYY-MM-DD"
          placeholder="结束日期"
          style="width: 150px"
        />
        <el-input-number
          v-model="form.initialCash"
          size="small"
          :min="1000"
          :step="1000"
          controls-position="right"
          placeholder="初始资金"
          style="width: 140px"
        />
      </div>

      <el-table :data="form.variants" size="small" stripe class="variant-table">
        <el-table-column label="标签" width="86">
          <template #default="{ row }">
            <el-input v-model="row.label" size="small" />
          </template>
        </el-table-column>
        <el-table-column label="短均线" width="82">
          <template #default="{ row }">
            <el-input-number v-model="row.shortMa" size="small" :min="2" :step="1" controls-position="right" style="width: 70px" />
          </template>
        </el-table-column>
        <el-table-column label="长均线" width="82">
          <template #default="{ row }">
            <el-input-number v-model="row.longMa" size="small" :min="3" :step="1" controls-position="right" style="width: 70px" />
          </template>
        </el-table-column>
        <el-table-column label="最多持仓" width="86">
          <template #default="{ row }">
            <el-input-number v-model="row.maxPositions" size="small" :min="1" :max="5" :step="1" controls-position="right" style="width: 74px" />
          </template>
        </el-table-column>
        <el-table-column label="单票仓位%" width="96">
          <template #default="{ row }">
            <el-input-number v-model="row.positionPct" size="small" :min="1" :max="100" :step="5" controls-position="right" style="width: 84px" />
          </template>
        </el-table-column>
        <el-table-column label="止盈%" width="86">
          <template #default="{ row }">
            <el-input-number v-model="row.takeProfitPct" size="small" :min="0.1" :max="99" :step="0.5" :precision="2" controls-position="right" style="width: 76px" />
          </template>
        </el-table-column>
        <el-table-column label="止损%" width="86">
          <template #default="{ row }">
            <el-input-number v-model="row.stopLossPct" size="small" :min="0.1" :max="99" :step="0.5" :precision="2" controls-position="right" style="width: 76px" />
          </template>
        </el-table-column>
        <el-table-column label="最长持有" width="92">
          <template #default="{ row }">
            <el-input-number v-model="row.maxHoldBars" size="small" :min="1" :max="250" :step="1" controls-position="right" style="width: 80px" />
          </template>
        </el-table-column>
        <el-table-column label="冷却" width="82">
          <template #default="{ row }">
            <el-input-number v-model="row.cooldownBars" size="small" :min="0" :max="60" :step="1" controls-position="right" style="width: 70px" />
          </template>
        </el-table-column>
        <el-table-column label="操作" width="70">
          <template #default="{ $index }">
            <el-button link type="danger" :disabled="form.variants.length <= 1" @click="removeVariant($index)">
              删除
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="form-actions">
        <el-button size="small" :disabled="form.variants.length >= 4" @click="addVariant">
          添加对比组
        </el-button>
        <el-button size="small" type="primary" :loading="submitting" @click="onSubmit">
          开始回放
        </el-button>
        <span class="hint">
          持有/冷却按交易日；止盈/止损按收盘价触发、次日开盘成交；基准与样本切线取“业绩设置”。
        </span>
      </div>
    </section>

    <section class="panel">
      <div class="panel-head">
        <h2>运行历史</h2>
        <span class="meta">{{ runs.length }} 条</span>
      </div>
      <el-table :data="runs" size="small" stripe max-height="240" empty-text="暂无回放">
        <el-table-column prop="name" label="名称" min-width="150" show-overflow-tooltip />
        <el-table-column label="状态" width="90">
          <template #default="{ row }">
            <el-tag size="small" :type="statusType(row.status)" effect="plain">
              {{ statusLabel(row.status) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="区间" width="200">
          <template #default="{ row }">{{ row.startDate }} ~ {{ row.endDate }}</template>
        </el-table-column>
        <el-table-column label="标的" min-width="140" show-overflow-tooltip>
          <template #default="{ row }">{{ (row.symbols || []).join(', ') }}</template>
        </el-table-column>
        <el-table-column prop="createdAt" label="创建" width="150" />
        <el-table-column label="操作" width="130" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openRun(row)">查看</el-button>
            <el-button link type="danger" :disabled="row.status === 'RUNNING' || row.status === 'PENDING'" @click="onDelete(row)">
              删除
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </section>

    <section v-if="selectedRun" class="panel">
      <div class="panel-head">
        <h2>{{ selectedRun.name }}</h2>
        <span class="meta">
          {{ selectedRun.startDate }} ~ {{ selectedRun.endDate }} · 初始 {{ formatMoney(selectedRun.initialCash) }}
          · 基准 {{ selectedRun.benchmarkSymbol }}
        </span>
      </div>
      <el-alert
        v-if="selectedRun.status === 'FAILED'"
        type="error"
        :closable="false"
        show-icon
        :title="selectedRun.errorMessage || '回放失败'"
        class="run-error"
      />
      <el-table :data="selectedRun.variants" size="small" stripe empty-text="等待结果">
        <el-table-column prop="label" label="参数组" width="90" />
        <el-table-column label="参数" min-width="230" show-overflow-tooltip>
          <template #default="{ row }">{{ paramText(row.params) }}</template>
        </el-table-column>
        <el-table-column label="最终权益" width="110">
          <template #default="{ row }">{{ formatMoney(row.finalEquity) }}</template>
        </el-table-column>
        <el-table-column label="TWR" width="90">
          <template #default="{ row }">{{ pct(row.metrics?.twr) }}</template>
        </el-table-column>
        <el-table-column label="基准" width="90">
          <template #default="{ row }">{{ pct(row.metrics?.benchmarkReturn) }}</template>
        </el-table-column>
        <el-table-column label="超额" width="90">
          <template #default="{ row }">{{ pct(row.metrics?.excessReturn) }}</template>
        </el-table-column>
        <el-table-column label="夏普" width="82">
          <template #default="{ row }">{{ num(row.metrics?.sharpe, 3) }}</template>
        </el-table-column>
        <el-table-column label="最大回撤" width="90">
          <template #default="{ row }">{{ pct(row.metrics?.maxDrawdown) }}</template>
        </el-table-column>
        <el-table-column label="换手" width="90">
          <template #default="{ row }">{{ pct(row.metrics?.turnoverRate) }}</template>
        </el-table-column>
        <el-table-column label="成本占比" width="90">
          <template #default="{ row }">{{ pct(row.metrics?.costRatio) }}</template>
        </el-table-column>
        <el-table-column label="回合" width="70">
          <template #default="{ row }">{{ row.roundTripCount ?? '—' }}</template>
        </el-table-column>
        <el-table-column label="胜率" width="82">
          <template #default="{ row }">{{ pct(row.winRate) }}</template>
        </el-table-column>
        <el-table-column label="盈亏比" width="82">
          <template #default="{ row }">{{ num(row.payoffRatio, 2) }}</template>
        </el-table-column>
        <el-table-column label="平均持有" width="86">
          <template #default="{ row }">{{ row.avgHoldDays == null ? '—' : Number(row.avgHoldDays).toFixed(1) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="90" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" :loading="variantLoadingId === row.id" @click="openVariant(row)">
              曲线
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <template v-if="variantDetail">
        <div class="detail-head">
          <h3>参数组 {{ variantDetail.variant.label }} · 净值曲线</h3>
          <span class="meta">
            {{ paramText(variantDetail.variant.params) }} · 起点 = 100
            · 样本切线 {{ selectedRun.sampleCutoffDate || '未设置（全部样本内）' }}
          </span>
        </div>
        <div v-if="variantDetail.series?.length" ref="chartEl" class="chart" />
        <div v-else class="chart-empty">暂无曲线</div>

        <div class="sample-grid">
          <div class="sample-card">
            <h3>样本内</h3>
            <div v-for="item in blockRows(variantDetail.variant.inSample)" :key="item.label" class="sample-row">
              <span>{{ item.label }}</span><strong>{{ item.value }}</strong>
            </div>
          </div>
          <div class="sample-card">
            <h3>样本外</h3>
            <template v-if="selectedRun.sampleCutoffDate">
              <div v-for="item in blockRows(variantDetail.variant.outSample)" :key="item.label" class="sample-row">
                <span>{{ item.label }}</span><strong>{{ item.value }}</strong>
              </div>
            </template>
            <p v-else class="sample-empty">未设置样本切线（全部计入样本内）</p>
          </div>
        </div>

        <div class="detail-head">
          <h3>成交明细（{{ variantDetail.fills.length }} 笔）</h3>
        </div>
        <el-table :data="variantDetail.fills" size="small" stripe max-height="300" empty-text="无成交">
          <el-table-column prop="tradeDate" label="日期" width="100" />
          <el-table-column label="方向" width="70">
            <template #default="{ row }">{{ row.side === 'BUY' ? '买入' : row.side === 'SELL' ? '卖出' : row.side }}</template>
          </el-table-column>
          <el-table-column prop="symbol" label="代码" width="85" />
          <el-table-column prop="qty" label="数量" width="70" />
          <el-table-column label="开盘价" width="85">
            <template #default="{ row }">{{ num(row.openPrice, 3) }}</template>
          </el-table-column>
          <el-table-column label="成交价" width="85">
            <template #default="{ row }">{{ num(row.fillPrice, 3) }}</template>
          </el-table-column>
          <el-table-column label="总费用" width="85">
            <template #default="{ row }">{{ formatMoney(row.totalFee) }}</template>
          </el-table-column>
          <el-table-column label="已实现盈亏" width="100">
            <template #default="{ row }">{{ formatMoney(row.realizedPnl) }}</template>
          </el-table-column>
          <el-table-column prop="exitReason" label="出场原因" min-width="120" />
        </el-table>
      </template>
    </section>
  </div>
</template>

<script setup lang="ts">
import { nextTick, onMounted, onUnmounted, reactive, ref } from 'vue'
import * as echarts from 'echarts'
import { ElMessage, ElMessageBox } from 'element-plus'
import { paperTradeApi } from '@/apps/paper-trade/api'
import type {
  PaperReplayParams,
  PaperReplayRun,
  PaperReplayVariant,
  PaperReplayVariantDetail,
  PerformanceMetrics,
} from '@/apps/paper-trade/types'
import { formatMoney, formatPct } from '@/apps/paper-trade/utils/format'

interface VariantForm {
  label: string
  shortMa: number
  longMa: number
  maxPositions: number
  positionPct: number
  takeProfitPct: number
  stopLossPct: number
  maxHoldBars: number
  cooldownBars: number
}

function todayStr(offsetDays = 0) {
  const d = new Date()
  d.setDate(d.getDate() + offsetDays)
  const y = d.getFullYear()
  const m = String(d.getMonth() + 1).padStart(2, '0')
  const day = String(d.getDate()).padStart(2, '0')
  return `${y}-${m}-${day}`
}

/** 参数摘要，便于历史运行复核/复现。 */
function paramText(p?: PaperReplayParams | null) {
  if (!p) return '—'
  return `MA${p.shortMa}/${p.longMa} · 最多${p.maxPositions}只 · 仓位${(Number(p.positionPct) * 100).toFixed(0)}%`
    + ` · 止盈${(Number(p.takeProfitPct) * 100).toFixed(0)}% · 止损${(Number(p.stopLossPct) * 100).toFixed(0)}%`
    + ` · 最长${p.maxHoldBars}日 · 冷却${p.cooldownBars}日`
}

function defaultVariant(label: string, shortMa: number, longMa: number): VariantForm {
  return {
    label, shortMa, longMa, maxPositions: 2, positionPct: 50,
    takeProfitPct: 8, stopLossPct: 5, maxHoldBars: 20, cooldownBars: 3,
  }
}

const loading = ref(false)
const submitting = ref(false)
const variantLoadingId = ref('')
const runs = ref<PaperReplayRun[]>([])
const selectedRun = ref<PaperReplayRun | null>(null)
const variantDetail = ref<PaperReplayVariantDetail | null>(null)
const chartEl = ref<HTMLElement | null>(null)
let chart: echarts.ECharts | null = null
let pollTimer: ReturnType<typeof setTimeout> | null = null
let pollFailures = 0

const form = reactive({
  name: '',
  symbolsText: '600519,510300',
  startDate: todayStr(-365),
  endDate: todayStr(-1),
  initialCash: 100000,
  variants: [defaultVariant('A', 5, 20), defaultVariant('B', 10, 60)] as VariantForm[],
})

function addVariant() {
  if (form.variants.length >= 4) return
  const idx = form.variants.length
  form.variants.push(defaultVariant(String.fromCharCode(65 + idx), 5 + idx * 5, 20 + idx * 20))
}

function removeVariant(index: number) {
  if (form.variants.length > 1) form.variants.splice(index, 1)
}

async function loadRuns() {
  runs.value = (await paperTradeApi.replays(20)) ?? []
}

async function refreshAll() {
  loading.value = true
  try {
    const [, account] = await Promise.all([loadRuns(), paperTradeApi.account()])
    if (account?.initialCash) form.initialCash = Number(account.initialCash)
    if (selectedRun.value) {
      const fresh = await paperTradeApi.replayDetail(selectedRun.value.id)
      selectedRun.value = fresh
    }
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : '加载回放失败')
  } finally {
    loading.value = false
  }
}

async function onSubmit() {
  const symbols = form.symbolsText.split(/[,，\s]+/).map((s) => s.trim()).filter(Boolean)
  if (!symbols.length || !form.startDate || !form.endDate) {
    ElMessage.warning('请填写标的与回放区间')
    return
  }
  submitting.value = true
  try {
    const submit = await paperTradeApi.createReplay({
      name: form.name.trim() || undefined,
      symbols,
      startDate: form.startDate,
      endDate: form.endDate,
      initialCash: form.initialCash,
      variants: form.variants.map((v) => ({
        label: v.label,
        shortMa: v.shortMa,
        longMa: v.longMa,
        maxPositions: v.maxPositions,
        positionPct: v.positionPct / 100,
        takeProfitPct: v.takeProfitPct / 100,
        stopLossPct: v.stopLossPct / 100,
        maxHoldBars: v.maxHoldBars,
        cooldownBars: v.cooldownBars,
      })),
    })
    ElMessage.success('回放已提交，正在计算')
    await loadRuns()
    if (submit?.runId) {
      pollRun(submit.runId)
    }
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : '提交回放失败')
  } finally {
    submitting.value = false
  }
}

function pollRun(id: string) {
  stopPoll()
  pollFailures = 0
  const tick = async () => {
    try {
      const run = await paperTradeApi.replayDetail(id)
      pollFailures = 0
      selectedRun.value = run
      if (run.status === 'PENDING' || run.status === 'RUNNING') {
        pollTimer = setTimeout(tick, 2000)
      } else {
        await loadRuns()
        if (run.status === 'FAILED') {
          ElMessage.error(run.errorMessage || '回放失败')
        } else {
          ElMessage.success('回放完成')
        }
      }
    } catch {
      pollFailures++
      if (pollFailures >= 5) {
        ElMessage.error('回放状态查询失败，请刷新页面重试')
        return
      }
      pollTimer = setTimeout(tick, 3000)
    }
  }
  tick()
}

function stopPoll() {
  if (pollTimer) {
    clearTimeout(pollTimer)
    pollTimer = null
  }
}

async function openRun(run: PaperReplayRun) {
  stopPoll()
  selectedRun.value = await paperTradeApi.replayDetail(run.id)
  variantDetail.value = null
  if (selectedRun.value.status === 'PENDING' || selectedRun.value.status === 'RUNNING') {
    pollRun(run.id)
  }
}

async function openVariant(row: PaperReplayVariant) {
  if (!selectedRun.value) return
  variantLoadingId.value = row.id
  try {
    variantDetail.value = await paperTradeApi.replayVariant(selectedRun.value.id, row.id)
    await nextTick()
    renderChart()
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : '加载曲线失败')
  } finally {
    variantLoadingId.value = ''
  }
}

async function onDelete(run: PaperReplayRun) {
  try {
    await ElMessageBox.confirm(`确认删除回放「${run.name || run.id}」？`, '删除回放', { type: 'warning' })
  } catch {
    return
  }
  try {
    await paperTradeApi.deleteReplay(run.id)
    ElMessage.success('已删除')
    if (selectedRun.value?.id === run.id) {
      stopPoll()
      selectedRun.value = null
      variantDetail.value = null
    }
    await loadRuns()
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : '删除失败')
  }
}

function renderChart() {
  if (!variantDetail.value?.series?.length) {
    chart?.dispose()
    chart = null
    return
  }
  if (!chartEl.value) return
  if (chart && chart.getDom() !== chartEl.value) {
    chart.dispose()
    chart = null
  }
  if (!chart) chart = echarts.init(chartEl.value)
  const points = variantDetail.value.series
  chart.setOption(
    {
      backgroundColor: 'transparent',
      color: ['#16a34a', '#2563eb'],
      tooltip: { trigger: 'axis' },
      legend: { data: ['账户', '基准'], top: 0, right: 8 },
      grid: { left: 48, right: 18, top: 34, bottom: 28 },
      xAxis: {
        type: 'category',
        data: points.map((p) => p.date),
        boundaryGap: false,
        axisLabel: { color: '#94a3b8', hideOverlap: true, fontSize: 11 },
      },
      yAxis: {
        type: 'value', scale: true,
        splitLine: { lineStyle: { color: '#f1f5f9' } },
        axisLabel: { color: '#94a3b8', fontSize: 11 },
      },
      series: [
        {
          name: '账户', type: 'line', data: points.map((p) => p.equityIndex),
          showSymbol: false, smooth: 0.15,
          itemStyle: { color: '#16a34a' },
          lineStyle: { width: 2.2, color: '#16a34a' },
        },
        {
          name: '基准', type: 'line', data: points.map((p) => p.benchmarkIndex),
          showSymbol: false, smooth: 0.15, connectNulls: false,
          itemStyle: { color: '#2563eb' },
          lineStyle: { width: 1.8, color: '#2563eb' },
        },
      ],
    },
    true,
  )
}

function pct(v: number | null | undefined) {
  return v == null ? '—' : formatPct(v)
}

function num(v: number | null | undefined, digits = 2) {
  return v == null ? '—' : Number(v).toFixed(digits)
}

function blockRows(m: PerformanceMetrics | null | undefined) {
  if (!m) return [{ label: '暂无数据', value: '—' }]
  return [
    { label: 'TWR', value: pct(m.twr) },
    { label: '基准收益', value: pct(m.benchmarkReturn) },
    { label: '超额收益', value: pct(m.excessReturn) },
    { label: '夏普', value: num(m.sharpe, 3) },
    { label: '最大回撤', value: pct(m.maxDrawdown) },
  ]
}

function statusLabel(s: string) {
  return ({ PENDING: '排队中', RUNNING: '运行中', SUCCEEDED: '已完成', FAILED: '失败' } as Record<string, string>)[s] || s
}

function statusType(s: string) {
  return s === 'SUCCEEDED' ? 'success' : s === 'FAILED' ? 'danger' : s === 'RUNNING' ? 'warning' : 'info'
}

function onResize() {
  chart?.resize()
}

onMounted(() => {
  window.addEventListener('resize', onResize)
  refreshAll()
})

onUnmounted(() => {
  stopPoll()
  window.removeEventListener('resize', onResize)
  chart?.dispose()
  chart = null
})
</script>

<style scoped lang="less">
.replay {
  width: 100%;
  overflow: auto;
  padding: 4px 2px 20px;
}

.replay-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 12px;
  margin-bottom: 12px;
  h1 { margin: 0; font-size: 22px; font-weight: 800; color: #166534; }
  p { margin: 4px 0 0; font-size: 12px; color: #64748b; }
}

.panel {
  background: #fff;
  border: 1px solid #dcfce7;
  border-radius: 12px;
  padding: 12px 14px;
  margin-bottom: 12px;
}

.panel-head {
  display: flex;
  justify-content: space-between;
  align-items: baseline;
  gap: 8px;
  margin-bottom: 8px;
  h2 { margin: 0; font-size: 15px; color: #14532d; }
  .meta { font-size: 11px; color: #94a3b8; }
}

.base-form {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
  margin-bottom: 10px;
}

.variant-table {
  margin-bottom: 8px;
}

.form-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  .hint { font-size: 11px; color: #94a3b8; }
}

.run-error {
  margin-bottom: 8px;
}

.detail-head {
  display: flex;
  align-items: baseline;
  gap: 8px;
  margin: 14px 0 8px;
  h3 { margin: 0; font-size: 14px; color: #14532d; }
  .meta { font-size: 11px; color: #94a3b8; }
}

.chart { height: 280px; width: 100%; }

.chart-empty {
  height: 100px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: #94a3b8;
  font-size: 12px;
}

.sample-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px;
  margin-top: 8px;
}

.sample-card {
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  padding: 10px 12px;
  h3 { margin: 0 0 6px; font-size: 13px; color: #14532d; }
}

.sample-row {
  display: flex;
  justify-content: space-between;
  padding: 3px 0;
  font-size: 12px;
  color: #475569;
  strong { color: #0f172a; }
}

.sample-empty {
  margin: 8px 0;
  font-size: 12px;
  color: #94a3b8;
}
</style>
