<template>
  <div class="perf">
    <div class="perf-head">
      <div>
        <h1>业绩分析</h1>
        <p>每日净值、基准对比、风险收益与样本内/外验证（阶段内假设无出入金）</p>
      </div>
      <div class="perf-actions">
        <el-button size="small" @click="goSettings">业绩设置</el-button>
        <el-button size="small" type="primary" :loading="refreshing" @click="onRefresh">
          刷新今日净值
        </el-button>
      </div>
    </div>

    <el-alert
      v-if="report && !report.snapshotCount"
      type="info"
      :closable="false"
      show-icon
      title="当前阶段还没有净值快照"
      description="点击“刷新今日净值”生成最新已完成交易日快照；之后每个工作日 15:10 自动更新。"
      class="perf-empty"
    />

    <div class="kpi-grid">
      <div v-for="item in kpis" :key="item.label" class="kpi-card">
        <span class="kpi-label">{{ item.label }}</span>
        <strong :class="['kpi-value', item.tone]">{{ item.value }}</strong>
      </div>
    </div>

    <section class="panel chart-panel">
      <div class="panel-head">
        <h2>净值曲线（起点 = 100）</h2>
        <span class="meta">
          基准 {{ report?.benchmarkSymbol || '—' }} · 起始 {{ report?.startedAt || '—' }}
        </span>
      </div>
      <div v-if="report?.series?.length" ref="chartEl" class="chart" />
      <div v-else class="chart-empty">暂无净值曲线，先生成快照</div>
    </section>

    <section class="panel sample-panel">
      <div class="panel-head">
        <h2>样本内 / 样本外</h2>
        <span class="meta">
          {{ report?.sampleCutoffDate ? `样本切线 ${report.sampleCutoffDate}` : '未设置样本切线，全部计入样本内' }}
        </span>
      </div>
      <div class="sample-grid">
        <div class="sample-card">
          <h3>样本内 <small>≤ 切线</small></h3>
          <div v-if="report?.inSample" class="sample-rows">
            <div v-for="item in blockRows(report.inSample)" :key="item.label">
              <span>{{ item.label }}</span>
              <strong>{{ item.value }}</strong>
            </div>
          </div>
          <p v-else class="sample-empty">暂无样本内数据</p>
        </div>
        <div class="sample-card">
          <h3>样本外 <small>&gt; 切线</small></h3>
          <div v-if="report?.outSample" class="sample-rows">
            <div v-for="item in blockRows(report.outSample)" :key="item.label">
              <span>{{ item.label }}</span>
              <strong>{{ item.value }}</strong>
            </div>
          </div>
          <p v-else class="sample-empty">
            {{ report?.sampleCutoffDate ? '暂无样本外数据' : '设置样本切线后显示' }}
          </p>
        </div>
      </div>
    </section>

    <section class="panel">
      <div class="panel-head">
        <h2>每日快照</h2>
        <span class="meta">{{ report?.snapshotCount ?? 0 }} 条 · 最近 {{ report?.lastSnapshotDate || '—' }}</span>
      </div>
      <el-table :data="report?.series ?? []" size="small" stripe max-height="360" empty-text="暂无快照">
        <el-table-column prop="date" label="日期" width="104" />
        <el-table-column label="现金" width="100">
          <template #default="{ row }">{{ formatMoney(row.cash) }}</template>
        </el-table-column>
        <el-table-column label="持仓市值" width="110">
          <template #default="{ row }">{{ formatMoney(row.marketValue) }}</template>
        </el-table-column>
        <el-table-column label="权益" width="110">
          <template #default="{ row }">{{ formatMoney(row.equity) }}</template>
        </el-table-column>
        <el-table-column label="基准收盘" width="100">
          <template #default="{ row }">{{ row.benchmarkClose == null ? '—' : Number(row.benchmarkClose).toFixed(2) }}</template>
        </el-table-column>
        <el-table-column label="账户指数" width="100">
          <template #default="{ row }">{{ row.equityIndex == null ? '—' : Number(row.equityIndex).toFixed(2) }}</template>
        </el-table-column>
        <el-table-column label="基准指数" width="100">
          <template #default="{ row }">{{ row.benchmarkIndex == null ? '—' : Number(row.benchmarkIndex).toFixed(2) }}</template>
        </el-table-column>
        <el-table-column label="回撤" width="90">
          <template #default="{ row }">{{ formatPct(row.drawdown) }}</template>
        </el-table-column>
        <el-table-column label="样本" width="80">
          <template #default="{ row }">
            <el-tag size="small" :type="row.inSample ? 'success' : 'warning'" effect="plain">
              {{ row.inSample ? '样本内' : '样本外' }}
            </el-tag>
          </template>
        </el-table-column>
      </el-table>
    </section>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import * as echarts from 'echarts'
import { ElMessage } from 'element-plus'
import { paperTradeApi } from '@/apps/paper-trade/api'
import type { PaperPerformanceReport, PerformanceMetrics } from '@/apps/paper-trade/types'
import { formatMoney, formatPct } from '@/apps/paper-trade/utils/format'

const router = useRouter()
const report = ref<PaperPerformanceReport | null>(null)
const loading = ref(false)
const refreshing = ref(false)
const chartEl = ref<HTMLElement | null>(null)
let chart: echarts.ECharts | null = null

const kpis = computed(() => {
  const m = report.value?.metrics
  return [
    { label: '期末权益', value: formatMoney(report.value?.endEquity), tone: '' },
    { label: '时间加权收益', value: pct(m?.twr), tone: tone(m?.twr) },
    { label: '基准收益', value: pct(m?.benchmarkReturn), tone: tone(m?.benchmarkReturn) },
    { label: '超额收益', value: pct(m?.excessReturn), tone: tone(m?.excessReturn) },
    { label: '夏普', value: num(m?.sharpe, 3), tone: '' },
    { label: '最大回撤', value: pct(m?.maxDrawdown), tone: 'down' },
    { label: '年化波动', value: pct(m?.volatility), tone: '' },
    { label: '换手率', value: pct(m?.turnoverRate), tone: '' },
    { label: '成本占比', value: pct(m?.costRatio), tone: '' },
  ]
})

function pct(v: number | null | undefined) {
  return v == null ? '—' : formatPct(v)
}

function num(v: number | null | undefined, digits = 2) {
  return v == null ? '—' : Number(v).toFixed(digits)
}

function tone(v: number | null | undefined) {
  if (v == null) return ''
  return v > 0 ? 'up' : v < 0 ? 'down' : ''
}

function blockRows(m: PerformanceMetrics) {
  return [
    { label: '时间加权收益', value: pct(m.twr) },
    { label: '基准收益', value: pct(m.benchmarkReturn) },
    { label: '超额收益', value: pct(m.excessReturn) },
    { label: '夏普', value: num(m.sharpe, 3) },
    { label: '最大回撤', value: pct(m.maxDrawdown) },
    { label: '换手率', value: pct(m.turnoverRate) },
    { label: '成本占比', value: pct(m.costRatio) },
  ]
}

/** 加载报告并重绘曲线。 */
async function load() {
  loading.value = true
  try {
    report.value = await paperTradeApi.performance()
    await nextTick()
    renderChart()
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : '加载业绩失败')
  } finally {
    loading.value = false
  }
}

/** 刷新最新已完成交易日快照。 */
async function onRefresh() {
  refreshing.value = true
  try {
    const snap = await paperTradeApi.refreshPerformanceSnapshot()
    ElMessage.success(`净值快照已更新：${snap.snapshotDate}，权益 ${formatMoney(snap.equity)}`)
    await load()
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : '刷新失败')
  } finally {
    refreshing.value = false
  }
}

/** 绘制账户/基准净值指数折线。 */
function renderChart() {
  if (!report.value?.series?.length) {
    chart?.dispose()
    chart = null
    return
  }
  if (!chartEl.value) return
  if (chart && chart.getDom() !== chartEl.value) {
    chart.dispose()
    chart = null
  }
  if (!chart) {
    chart = echarts.init(chartEl.value)
  }
  const points = report.value.series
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
        type: 'value',
        scale: true,
        splitLine: { lineStyle: { color: '#f1f5f9' } },
        axisLabel: { color: '#94a3b8', fontSize: 11 },
      },
      series: [
        {
          name: '账户',
          type: 'line',
          data: points.map((p) => p.equityIndex),
          showSymbol: false,
          smooth: 0.15,
          itemStyle: { color: '#16a34a' },
          lineStyle: { width: 2.2, color: '#16a34a' },
        },
        {
          name: '基准',
          type: 'line',
          data: points.map((p) => p.benchmarkIndex),
          showSymbol: false,
          smooth: 0.15,
          connectNulls: false,
          itemStyle: { color: '#2563eb' },
          lineStyle: { width: 1.8, color: '#2563eb' },
        },
      ],
    },
    true,
  )
}

function goSettings() {
  router.push({ name: 'app-paper-trade-settings' })
}

function onResize() {
  chart?.resize()
}

onMounted(() => {
  window.addEventListener('resize', onResize)
  load()
})

onUnmounted(() => {
  window.removeEventListener('resize', onResize)
  chart?.dispose()
  chart = null
})
</script>

<style scoped lang="less">
.perf {
  width: 100%;
  overflow: auto;
  padding: 4px 2px 20px;
}

.perf-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 12px;
  margin-bottom: 12px;

  h1 {
    margin: 0;
    font-size: 22px;
    font-weight: 800;
    color: #166534;
  }

  p {
    margin: 4px 0 0;
    font-size: 12px;
    color: #64748b;
  }
}

.perf-actions {
  display: flex;
  gap: 8px;
  flex-shrink: 0;
}

.perf-empty {
  margin-bottom: 12px;
}

.kpi-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(130px, 1fr));
  gap: 8px;
  margin-bottom: 12px;
}

.kpi-card {
  background: #fff;
  border: 1px solid #dcfce7;
  border-radius: 10px;
  padding: 10px 12px;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.kpi-label {
  font-size: 11px;
  color: #64748b;
}

.kpi-value {
  font-size: 18px;
  color: #0f172a;

  &.up {
    color: #dc2626;
  }

  &.down {
    color: #16a34a;
  }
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

  h2 {
    margin: 0;
    font-size: 15px;
    color: #14532d;
  }

  .meta {
    font-size: 11px;
    color: #94a3b8;
  }
}

.chart {
  height: 280px;
  width: 100%;
}

.chart-empty {
  height: 120px;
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
}

.sample-card {
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  padding: 10px 12px;

  h3 {
    margin: 0 0 8px;
    font-size: 13px;
    color: #14532d;

    small {
      color: #94a3b8;
      font-weight: 400;
    }
  }
}

.sample-rows > div {
  display: flex;
  justify-content: space-between;
  padding: 3px 0;
  font-size: 12px;
  color: #475569;

  strong {
    color: #0f172a;
  }
}

.sample-empty {
  margin: 12px 0;
  font-size: 12px;
  color: #94a3b8;
}
</style>
