<template>
  <div class="analysis">
    <div class="analysis-head">
      <div>
        <h1>股市分析</h1>
        <p class="banner">复用持仓看板 · 自选股低点提醒 · 确定性日 K 规则，不调用大模型</p>
      </div>
      <el-button size="small" @click="loadLatest">刷新</el-button>
    </div>

    <div class="top-grid">
      <section class="panel board-panel">
        <div class="panel-head">
          <h2>行情看板</h2>
          <div class="quote-search">
            <el-input
              v-model="symbolInput"
              size="small"
              placeholder="代码，如 600519 / 510300 / AAPL"
              clearable
              style="width: 230px"
              @keyup.enter="querySymbol"
            />
            <el-button size="small" type="primary" @click="querySymbol">查询</el-button>
          </div>
        </div>
        <StockBoardPanel :symbol="boardSymbol" />
      </section>

      <section class="panel watch-panel">
        <div class="panel-head">
          <h2>自选股（{{ watchlist.length }}/10）</h2>
        </div>
        <div class="watch-add">
          <el-input
            v-model="watchInput"
            size="small"
            placeholder="输入代码加入自选"
            clearable
            @keyup.enter="onAddWatch"
          />
          <el-button size="small" type="primary" :loading="adding" @click="onAddWatch">
            加入
          </el-button>
        </div>
        <div v-if="watchlist.length" class="watch-list">
          <div v-for="item in watchlist" :key="item.symbol" class="watch-row">
            <button class="watch-main" type="button" @click="openSymbol(item.symbol)">
              <strong>{{ item.symbol }}</strong>
              <span>{{ item.name }}</span>
            </button>
            <el-button link type="danger" size="small" @click="onRemoveWatch(item.symbol)">
              删除
            </el-button>
          </div>
        </div>
        <p v-else class="hint empty-hint">还没有自选股，先添加一只再查看低点分析。</p>
      </section>
    </div>

    <section class="panel result-panel">
      <div class="panel-head">
        <div>
          <h2>最近一次低点分析</h2>
          <p class="hint result-hint">{{ runSummary }}</p>
        </div>
        <el-button size="small" type="primary" :loading="running" @click="onRunAnalysis">
          立即分析
        </el-button>
      </div>

      <el-table
        v-if="signals.length"
        :data="signals"
        stripe
        size="small"
        empty-text="暂无分析结果"
      >
        <el-table-column label="标的" min-width="150">
          <template #default="{ row }">
            <el-button link type="primary" @click="openSymbol(row.symbol)">
              {{ row.symbol }}
            </el-button>
            <span class="name-text">{{ row.name }}</span>
          </template>
        </el-table-column>
        <el-table-column label="交易日" width="100">
          <template #default="{ row }">{{ row.tradeDate || '—' }}</template>
        </el-table-column>
        <el-table-column label="收盘价" width="95">
          <template #default="{ row }">{{ formatMoney(row.closePrice) }}</template>
        </el-table-column>
        <el-table-column label="通过" width="70">
          <template #default="{ row }">
            <strong>{{ row.score }}/4</strong>
          </template>
        </el-table-column>
        <el-table-column label="四层判定" min-width="380">
          <template #default="{ row }">
            <div class="layers">
              <el-tag
                v-for="layer in row.layers"
                :key="layer.code"
                :type="layer.passed ? 'success' : 'info'"
                effect="plain"
                size="small"
                :title="layer.description || ''"
              >
                {{ layer.label }} · {{ layerValue(layer) }}
              </el-tag>
            </div>
            <p v-if="!row.dataOk" class="data-note">{{ row.dataNote || '数据不足' }}</p>
          </template>
        </el-table-column>
        <el-table-column label="结论" width="96">
          <template #default="{ row }">
            <el-tag v-if="!row.dataOk" type="warning" effect="plain" size="small">数据不足</el-tag>
            <el-tag v-else-if="row.triggered" type="success" size="small">触发 {{ row.score }}/4</el-tag>
            <el-tag v-else-if="row.watch" type="warning" effect="plain" size="small">观察 {{ row.score }}/4</el-tag>
            <el-tag v-else type="info" effect="plain" size="small">未触发</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="邮件" width="86">
          <template #default="{ row }">{{ mailLabel(row.emailStatus) }}</template>
        </el-table-column>
      </el-table>
      <el-empty v-else description="暂无分析结果，点击“立即分析”或等待工作日 09:00 定时任务" :image-size="64" />

      <p class="disclaimer">
        规则：收盘价 &gt; MA200、RSI(2) ≤ 10、收盘价 ≤ 20 日布林下轨、放量阳线（量比 ≥ 1.2）四层等权，
        达到账户设置的触发层数（默认 3 层）发强提醒邮件；2/4 进入观察名单，可按设置发观察摘要。定时、触发层数与收件人请在「账户设置 → 定时工作流」修改。仅供观察，不构成投资建议。
      </p>
    </section>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import StockBoardPanel from '@/apps/paper-trade/components/StockBoardPanel.vue'
import { paperTradeApi } from '@/apps/paper-trade/api'
import type {
  PaperDipLayer,
  PaperWatchlistAnalysisRun,
  PaperWatchlistItem,
  PaperWatchlistSignal,
} from '@/apps/paper-trade/types'
import { formatDateTime, formatMoney } from '@/apps/paper-trade/utils/format'

const symbolInput = ref('600519')
const boardSymbol = ref('600519')
const watchInput = ref('')
const watchlist = ref<PaperWatchlistItem[]>([])
const signals = ref<PaperWatchlistSignal[]>([])
const latestRun = ref<PaperWatchlistAnalysisRun | null>(null)
const adding = ref(false)
const running = ref(false)
let initialBoardSet = false

const runSummary = computed(() => {
  const run = latestRun.value
  if (!run) return '尚无成功运行记录'
  const parts = [
    `交易日 ${run.tradeDate || '—'}`,
    `分析 ${run.analyzedCount ?? 0} 只`,
    `触发 ${run.triggeredCount ?? 0} 只`,
    `观察 ${run.watchCount ?? 0} 只`,
    `邮件 ${runMailLabel(run)}`,
    `完成于 ${formatDateTime(run.finishedAt)}`,
  ]
  if (run.errorMessage) parts.push(`部分异常：${run.errorMessage}`)
  return parts.join(' · ')
})

/** 拉取自选列表与最近一次成功分析。 */
async function loadLatest() {
  try {
    const data = await paperTradeApi.dipLatest()
    watchlist.value = data.watchlist || []
    signals.value = data.signals || []
    latestRun.value = data.latestRun || null
    if (!initialBoardSet && watchlist.value.length) {
      boardSymbol.value = watchlist.value[0].symbol
      symbolInput.value = watchlist.value[0].symbol
      initialBoardSet = true
    }
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : '加载股市分析数据失败')
  }
}

/** 查询输入框中的代码行情。 */
function querySymbol() {
  const symbol = symbolInput.value.trim()
  if (!symbol) {
    ElMessage.warning('请输入股票代码')
    return
  }
  boardSymbol.value = symbol
}

/** 点击自选或结果行时切换看板标的。 */
function openSymbol(symbol: string) {
  if (!symbol) return
  symbolInput.value = symbol
  boardSymbol.value = symbol
}

/** 新增自选并刷新列表。 */
async function onAddWatch() {
  const symbol = watchInput.value.trim()
  if (!symbol) {
    ElMessage.warning('请输入股票代码')
    return
  }
  adding.value = true
  try {
    watchlist.value = await paperTradeApi.addWatchlist(symbol)
    watchInput.value = ''
    ElMessage.success('已加入自选')
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : '加入自选失败')
  } finally {
    adding.value = false
  }
}

/** 删除自选股，需二次确认。 */
async function onRemoveWatch(symbol: string) {
  try {
    await ElMessageBox.confirm(`确认从自选中删除 ${symbol}？`, '删除自选', {
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    watchlist.value = await paperTradeApi.removeWatchlist(symbol)
    ElMessage.success('已删除')
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : '删除失败')
  }
}

/** 手动执行分析并轮询到完成。 */
async function onRunAnalysis() {
  running.value = true
  try {
    const submit = await paperTradeApi.dipRun()
    for (let i = 0; i < 60; i++) {
      const run = await paperTradeApi.dipRunDetail(submit.runId)
      if (run.status === 'SUCCEEDED') {
        await loadLatest()
        const triggered = latestRun.value?.triggeredCount ?? 0
        const watched = latestRun.value?.watchCount ?? 0
        if (triggered > 0) {
          ElMessage.success(`低点分析完成，触发 ${triggered} 只${watched > 0 ? `，观察 ${watched} 只` : ''}`)
        } else if (watched > 0) {
          ElMessage.info(`分析完成：无强触发，观察 ${watched} 只`)
        } else {
          ElMessage.info('分析完成：本轮没有标的进入触发或观察名单，未发送邮件')
        }
        return
      }
      if (run.status === 'FAILED') {
        throw new Error(run.errorMessage || '低点分析失败')
      }
      await new Promise((resolve) => window.setTimeout(resolve, 1500))
    }
    throw new Error('分析仍在运行，请稍后刷新')
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : '分析失败')
  } finally {
    running.value = false
  }
}

/** 展示单层指标实际值，缺失时用横线。 */
function layerValue(layer: PaperDipLayer) {
  if (layer.value == null || Number.isNaN(Number(layer.value))) return '—'
  const value = Number(layer.value).toLocaleString('zh-CN', { maximumFractionDigits: 2 })
  return `${value}${layer.unit || ''}`
}

/** 邮件状态中文。 */
function mailLabel(status?: string | null) {
  if (status === 'SENT') return '已发送'
  if (status === 'FAILED') return '失败'
  if (status === 'SKIPPED') return '未发送'
  return '—'
}

/** 轮次邮件状态：无触发时明确显示“不发信”，避免误以为发信失败。 */
function runMailLabel(run: PaperWatchlistAnalysisRun) {
  if (run.emailStatus === 'SENT') return '已发送'
  if (run.emailStatus === 'FAILED') return '失败'
  if (run.emailStatus === 'SKIPPED') {
    if ((run.triggeredCount ?? 0) === 0 && (run.watchCount ?? 0) === 0) return '无触发不发信'
    if ((run.triggeredCount ?? 0) === 0 && (run.watchCount ?? 0) > 0) return '观察未发送'
    return '未发送'
  }
  return mailLabel(run.emailStatus)
}

onMounted(loadLatest)
</script>

<style scoped lang="less">
.analysis {
  display: flex;
  flex-direction: column;
  gap: 12px;

  .analysis-head {
    display: flex;
    justify-content: space-between;
    align-items: flex-start;
    gap: 12px;

    h1 {
      margin: 0;
      color: #14532d;
      font-size: 22px;
    }

    .banner {
      margin: 4px 0 0;
      color: #65a30d;
      font-size: 12px;
    }
  }

  .top-grid {
    display: grid;
    grid-template-columns: minmax(0, 1fr) 320px;
    gap: 12px;
  }

  .panel {
    background: #fff;
    border: 1px solid #e2e8f0;
    border-radius: 8px;
    padding: 10px 12px;
  }

  .panel-head {
    display: flex;
    justify-content: space-between;
    align-items: center;
    gap: 10px;
    margin-bottom: 8px;

    h2 {
      margin: 0;
      font-size: 15px;
      color: #166534;
    }
  }

  .quote-search,
  .watch-add {
    display: flex;
    gap: 6px;
  }

  .watch-list {
    display: flex;
    flex-direction: column;
    gap: 4px;
    max-height: 320px;
    overflow: auto;
  }

  .watch-row {
    display: flex;
    justify-content: space-between;
    align-items: center;
    padding: 5px 6px;
    border-radius: 6px;
    background: #f8fafc;

    .watch-main {
      display: flex;
      align-items: baseline;
      gap: 8px;
      border: none;
      background: transparent;
      cursor: pointer;
      padding: 0;
      color: #334155;
      min-width: 0;

      strong {
        color: #15803d;
      }

      span {
        overflow: hidden;
        text-overflow: ellipsis;
        white-space: nowrap;
        font-size: 12px;
      }
    }
  }

  .empty-hint {
    margin: 8px 0 0;
  }

  .result-hint {
    margin: 3px 0 0;
  }

  .name-text {
    margin-left: 6px;
    color: #475569;
    font-size: 12px;
  }

  .layers {
    display: flex;
    flex-wrap: wrap;
    gap: 4px;
  }

  .data-note {
    margin: 4px 0 0;
    color: #b45309;
    font-size: 12px;
  }

  .disclaimer {
    margin: 8px 0 0;
    color: #94a3b8;
    font-size: 12px;
  }

  .hint {
    color: #64748b;
    font-size: 12px;
  }
}

@media (max-width: 900px) {
  .analysis .top-grid {
    grid-template-columns: 1fr;
  }
}
</style>
