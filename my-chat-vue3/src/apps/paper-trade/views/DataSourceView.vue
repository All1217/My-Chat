<template>
  <div class="ds-page">
    <div class="page-head">
      <div>
        <h1>数据源管理</h1>
        <p>全平台行情共用一套配置 · 影响股市分析、模拟炒股、研究与交易员</p>
      </div>
      <el-button type="primary" :loading="saving" :disabled="loading" @click="save">
        保存配置
      </el-button>
    </div>

    <el-alert v-if="error" type="error" :title="error" :closable="false" class="alert" />
    <div v-loading="loading" class="loading-box" :class="{ ready: !loading }">
      <template v-if="!loading">
        <div class="notice">
          <b>全平台生效：</b>保存后下一次行情请求使用新配置；行情源会自动回退，停用某个源不会中断所有行情。
        </div>

        <section class="panel">
          <header class="panel-head">
            <div>
              <h2>行情 K 线源</h2>
              <p>至少启用 1 个 · 东财/腾讯可互换 · 新浪固定最后</p>
            </div>
            <span class="panel-hint">A 股/美股 K 线</span>
          </header>

          <div class="source-list">
            <div v-for="(item, index) in quoteSources" :key="item.sourceKey" class="source-row">
              <div class="order">{{ index + 1 }}</div>
              <el-switch v-model="item.enabled" :disabled="saving" />
              <div class="source-meta">
                <div class="source-title">{{ item.label }}</div>
                <div class="source-desc">{{ item.description }}</div>
              </div>
              <el-tag size="small" :type="index === 0 ? 'success' : 'info'" effect="light">
                {{ roleOf(item, index) }}
              </el-tag>
              <div class="test-state">
                <span v-if="testState(item).loading" class="muted">测试中…</span>
                <template v-else-if="testState(item).result">
                  <el-tag size="small" :type="testState(item).result!.ok ? 'success' : 'danger'" effect="light">
                    {{ testState(item).result!.ok ? `成功 · ${testState(item).result!.latencyMs}ms` : '测试失败' }}
                  </el-tag>
                  <span v-if="!testState(item).result!.ok" class="test-error">
                    {{ testState(item).result!.message }}
                  </span>
                </template>
                <span v-else class="muted">未测试</span>
              </div>
              <div class="row-actions">
                <el-button link :disabled="!canMove(index, -1)" @click="move(index, -1)">↑</el-button>
                <el-button link :disabled="!canMove(index, 1)" @click="move(index, 1)">↓</el-button>
                <el-button link type="primary" :loading="testState(item).loading" @click="test(item)">
                  测试
                </el-button>
              </div>
            </div>
          </div>
        </section>

        <section class="panel">
          <header class="panel-head">
            <div>
              <h2>ETF 溢价源</h2>
              <p>当前只有东财 · 停用后需要溢价的 ETF 买入会 fail-closed</p>
            </div>
            <span class="panel-hint">IOPV / 净值</span>
          </header>
          <div v-if="premiumSource" class="source-row premium-row">
            <div class="order">1</div>
            <el-switch v-model="premiumSource.enabled" :disabled="saving" />
            <div class="source-meta">
              <div class="source-title">{{ premiumSource.label }}</div>
              <div class="source-desc">{{ premiumSource.description }}</div>
            </div>
            <el-tag size="small" type="info" effect="light">唯一源</el-tag>
            <div class="test-state">
              <span v-if="testState(premiumSource).loading" class="muted">测试中…</span>
              <template v-else-if="testState(premiumSource).result">
                <el-tag size="small" :type="testState(premiumSource).result!.ok ? 'success' : 'danger'" effect="light">
                  {{ testState(premiumSource).result!.ok ? `成功 · ${testState(premiumSource).result!.latencyMs}ms` : '测试失败' }}
                </el-tag>
                <span v-if="!testState(premiumSource).result!.ok" class="test-error">
                  {{ testState(premiumSource).result!.message }}
                </span>
              </template>
              <span v-else class="muted">未测试</span>
            </div>
            <div class="row-actions">
              <el-button link type="primary" :loading="testState(premiumSource).loading" @click="test(premiumSource)">
                测试
              </el-button>
            </div>
          </div>
        </section>

        <div class="warning-box">
          <b>保存前请确认：</b><br />
          · 停用东财/腾讯后，行情会自动使用下一个启用源；全部停用行情源无法保存。<br />
          · 新浪固定最后，不能移到东财/腾讯前面；美股仍只走东财。<br />
          · 停用 ETF 溢价源不会导致乱买，但需要溢价的 ETF 会被现有闸门拒绝。
        </div>
      </template>
    </div>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { paperTradeApi } from '@/apps/paper-trade/api'
import type {
  PaperDataSourceItem,
  PaperDataSourceTestResult,
  PaperDataSourceUpdate,
} from '@/apps/paper-trade/types'

const loading = ref(false)
const saving = ref(false)
const error = ref('')
const quoteSources = ref<PaperDataSourceItem[]>([])
const premiumSource = ref<PaperDataSourceItem | null>(null)
const tests = reactive<Record<string, { loading: boolean; result?: PaperDataSourceTestResult }>>({})

/** 当前行的测试状态。 */
function testState(item: PaperDataSourceItem) {
  if (!tests[item.sourceKey]) {
    tests[item.sourceKey] = { loading: false }
  }
  return tests[item.sourceKey]
}

/** 显示角色；新浪固定兜底。 */
function roleOf(item: PaperDataSourceItem, index: number) {
  if (item.sourceKey === 'SINA') return '最后兜底'
  return index === 0 ? '主源' : '备源'
}

/** 是否可移动；新浪固定最后，不允许越过它。 */
function canMove(index: number, delta: number) {
  const target = index + delta
  const sina = quoteSources.value.findIndex((source) => source.sourceKey === 'SINA')
  return target >= 0 && target < quoteSources.value.length && target < sina
}

/** 东财/腾讯互换顺序。 */
function move(index: number, delta: number) {
  if (!canMove(index, delta)) return
  const target = index + delta
  const rows = quoteSources.value
  const current = rows[index]
  rows[index] = rows[target]
  rows[target] = current
  rows.forEach((row, idx) => {
    row.sortOrder = idx + 1
  })
}

/** 读取配置。 */
async function load() {
  loading.value = true
  error.value = ''
  try {
    const rows = await paperTradeApi.dataSources()
    applyRows(rows)
  } catch (e) {
    error.value = e instanceof Error ? e.message : '数据源配置加载失败'
  } finally {
    loading.value = false
  }
}

/** 按类型拆分并排序。 */
function applyRows(rows: PaperDataSourceItem[]) {
  quoteSources.value = rows
    .filter((row) => row.kind === 'QUOTE')
    .sort((a, b) => a.sortOrder - b.sortOrder)
  premiumSource.value = rows.find((row) => row.kind === 'ETF_PREMIUM') ?? null
}

/** 测试单个源；结果只留在当前页面，不落库。 */
async function test(item: PaperDataSourceItem) {
  const state = testState(item)
  state.loading = true
  try {
    state.result = await paperTradeApi.testDataSource(item.sourceKey)
  } catch (e) {
    state.result = {
      sourceKey: item.sourceKey,
      ok: false,
      latencyMs: 0,
      message: e instanceof Error ? e.message : '测试失败',
      testedAt: '',
    }
  } finally {
    state.loading = false
  }
}

/** 保存配置；保存后后端会清空行情缓存。 */
async function save() {
  if (!quoteSources.value.some((item) => item.enabled)) {
    error.value = '至少启用一个行情源，否则行情无法加载'
    return
  }
  const sources: PaperDataSourceUpdate[] = quoteSources.value
    .map((item, index) => ({
      sourceKey: item.sourceKey,
      enabled: item.enabled,
      sortOrder: index + 1,
    }))
  if (premiumSource.value) {
    sources.push({
      sourceKey: premiumSource.value.sourceKey,
      enabled: premiumSource.value.enabled,
      sortOrder: 1,
    })
  }
  saving.value = true
  error.value = ''
  try {
    const rows = await paperTradeApi.saveDataSources(sources)
    applyRows(rows)
    ElMessage.success('配置已保存，下一次行情请求生效')
  } catch (e) {
    error.value = e instanceof Error ? e.message : '数据源配置保存失败'
  } finally {
    saving.value = false
  }
}

onMounted(load)
</script>

<style scoped lang="less">
.ds-page {
  height: 100%;
  overflow: auto;
  padding: 12px 16px 20px;
  background: linear-gradient(160deg, #f0fdf4 0%, #f8fafc 42%, #fff 100%);
}
.page-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 16px; margin-bottom: 12px; }
.page-head h1 { margin: 0; font-size: 22px; color: #166534; }
.page-head p { margin: 3px 0 0; color: #64748b; font-size: 12px; }
.alert { margin-bottom: 12px; }
.loading-box { min-height: 200px; }
.notice {
  border-left: 4px solid #16a34a;
  background: #f0fdf4;
  color: #14532d;
  padding: 9px 12px;
  border-radius: 0 6px 6px 0;
  font-size: 12px;
  margin-bottom: 12px;
}
.panel { background: #fff; border: 1px solid #e2e8f0; border-radius: 8px; overflow: hidden; margin-bottom: 12px; }
.panel-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 12px; padding: 11px 13px; border-bottom: 1px solid #f1f5f9; }
.panel-head h2 { margin: 0; color: #166534; font-size: 14px; }
.panel-head p { margin: 2px 0 0; color: #94a3b8; font-size: 10px; }
.panel-hint { color: #94a3b8; font-size: 10px; white-space: nowrap; }
.source-list { display: flex; flex-direction: column; }
.source-row {
  display: grid;
  grid-template-columns: 32px 54px minmax(180px, 1fr) 92px minmax(180px, 1fr) 148px;
  gap: 10px;
  align-items: center;
  padding: 11px 13px;
  border-bottom: 1px solid #f1f5f9;
  font-size: 12px;
}
.source-row:last-child { border-bottom: 0; }
.premium-row { border-bottom: 0; }
.order {
  width: 24px; height: 24px; border-radius: 6px; background: #f0fdf4; color: #15803d;
  display: inline-flex; align-items: center; justify-content: center; font-weight: 700;
}
.source-title { font-weight: 600; color: #1f2937; }
.source-desc { color: #94a3b8; font-size: 10px; margin-top: 2px; }
.test-state { min-width: 0; display: flex; align-items: center; gap: 5px; flex-wrap: wrap; }
.test-error { color: #b91c1c; font-size: 10px; max-width: 140px; overflow: hidden; text-overflow: ellipsis; }
.muted { color: #94a3b8; font-size: 11px; }
.row-actions { display: flex; gap: 2px; justify-content: flex-end; }
.warning-box {
  border: 1px solid #fde68a; background: #fffbeb; color: #92400e;
  border-radius: 8px; padding: 10px 12px; font-size: 11px; line-height: 1.8;
}
.warning-box b { color: #78350f; }
@media (max-width: 1050px) {
  .source-row { grid-template-columns: 28px 46px minmax(140px, 1fr) 80px 1fr 130px; }
}
</style>
