<template>
  <div class="task-page">
    <div class="task-head">
      <div>
        <h3>后台任务</h3>
        <p>当前进行中的后台任务与历史任务日志；点击角色目录生成任务可回到对应预览/进度页。</p>
      </div>
      <el-button size="small" :loading="refreshing" @click="refreshAll">刷新</el-button>
    </div>

    <el-tabs v-model="activeTab" class="task-tabs">
      <el-tab-pane name="active">
        <template #label>
          <span class="tab-label">进行中 <el-tag size="small" type="primary" effect="plain">{{ activeJobs.length }}</el-tag></span>
        </template>
        <el-empty v-if="activeJobs.length === 0" description="暂无进行中的后台任务" :image-size="56" />
        <div v-else class="task-list">
          <article
            v-for="job in activeJobs"
            :key="job.id"
            class="task-card"
            :class="{ clickable: canOpen(job) }"
            @click="openJob(job)"
          >
            <div class="task-card-head">
              <span class="task-title">{{ job.title }}</span>
              <el-tag size="small" :type="statusTagType(job.status)">{{ statusText(job.status) }}</el-tag>
            </div>
            <div class="task-meta">
              <span>{{ jobTypeText(job.jobType) }}</span>
              <span v-if="job.createdAt">开始：{{ job.createdAt }}</span>
            </div>
            <el-progress
              :percentage="progressPercent(job)"
              :indeterminate="isRunningWithUnknownProgress(job)"
              :stroke-width="8"
              :status="job.status === 'FAILED' ? 'exception' : undefined"
            />
            <div v-if="job.currentStep" class="task-step">{{ job.currentStep }}</div>
            <div v-if="job.progressText" class="task-text">{{ job.progressText }}</div>
            <div v-if="job.errorMessage" class="task-error">{{ job.errorMessage }}</div>
            <div v-if="canOpen(job)" class="task-open">点击打开该任务的预览/结果</div>
          </article>
        </div>
      </el-tab-pane>

      <el-tab-pane name="history">
        <template #label>
          <span class="tab-label">历史任务日志 <el-tag size="small" type="info" effect="plain">{{ historyTotal }}</el-tag></span>
        </template>

        <div class="history-toolbar">
          <div class="history-filters">
            <el-select v-model="historyFilters.status" clearable placeholder="全部终态" size="small" style="width: 120px" @change="onFilterChange">
              <el-option label="已完成" value="SUCCEEDED" />
              <el-option label="失败" value="FAILED" />
            </el-select>
            <el-select v-model="historyFilters.jobType" clearable filterable placeholder="全部类型" size="small" style="width: 190px" @change="onFilterChange">
              <el-option v-for="type in historyJobTypes" :key="type" :label="jobTypeText(type)" :value="type" />
            </el-select>
            <el-input
              v-model="historyFilters.keyword"
              clearable
              size="small"
              placeholder="标题 / 任务ID / 错误"
              style="width: 220px"
              @keyup.enter="onFilterChange"
              @clear="onFilterChange"
            />
            <el-button size="small" @click="onFilterChange">查询</el-button>
          </div>
          <el-dropdown trigger="click" :disabled="historyExporting || historyLoading" @command="onExportHistory">
            <el-button size="small" :loading="historyExporting">导出</el-button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="csv">导出 CSV（.csv）</el-dropdown-item>
                <el-dropdown-item command="txt">导出 TXT（.txt）</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>

        <el-alert v-if="historyError" type="error" :title="historyError" :closable="false" class="history-alert" />
        <el-table
          v-loading="historyLoading"
          :data="historyRecords"
          size="small"
          class="history-table"
          empty-text="暂无历史任务"
          row-key="id"
        >
          <el-table-column type="expand">
            <template #default="{ row }">
              <div class="job-detail">
                <div><b>任务 ID：</b><code>{{ row.id }}</code></div>
                <div v-if="row.refId"><b>关联 ID：</b><code>{{ row.refId }}</code></div>
                <div v-if="row.currentStep"><b>当前步骤：</b>{{ row.currentStep }}</div>
                <div v-if="row.progressText"><b>进度文本：</b>{{ row.progressText }}</div>
                <div v-if="row.errorMessage" class="task-error"><b>错误信息：</b>{{ row.errorMessage }}</div>
                <div><b>进度：</b>{{ progressPercent(row) }}% · <b>更新时间：</b>{{ row.updatedAt || '—' }}</div>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="标题 / 类型" min-width="230">
            <template #default="{ row }">
              <div class="task-title">{{ row.title }}</div>
              <div class="job-type">{{ jobTypeText(row.jobType) }} · {{ row.jobType }}</div>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="92">
            <template #default="{ row }">
              <el-tag size="small" :type="statusTagType(row.status)">{{ statusText(row.status) }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="创建时间" prop="createdAt" width="170" />
          <el-table-column label="结束时间" prop="finishedAt" width="170" />
          <el-table-column label="结果 / 错误摘要" min-width="240">
            <template #default="{ row }">
              <span v-if="row.errorMessage" class="task-error">{{ row.errorMessage }}</span>
              <span v-else-if="row.progressText" class="task-text">{{ row.progressText }}</span>
              <span v-else-if="row.currentStep" class="task-step">{{ row.currentStep }}</span>
              <span v-else class="muted">—</span>
            </template>
          </el-table-column>
        </el-table>

        <div class="history-pager">
          <span class="pager-total">共 {{ historyTotal }} 条</span>
          <el-pagination
            v-model:current-page="historyPage"
            v-model:page-size="historySize"
            :total="historyTotal"
            :page-sizes="[20, 50, 100]"
            layout="sizes, prev, pager, next"
            size="small"
            @current-change="loadHistory"
            @size-change="onSizeChange"
          />
        </div>
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { useRouter } from 'vue-router'
import { useNotifyStore } from '@/stores/notify'
import { jobsApi } from '@/api/jobs'
import { downloadTextFile } from '@/utils/downloadFile'
import type { AsyncJob, TextExportFile } from '@/types/jobs'

const ROLEPLAY_WORKSPACE_JOB = 'roleplay_workspace_generate'

const router = useRouter()
const notifyStore = useNotifyStore()
const refreshing = ref(false)
const activeTab = ref<'active' | 'history'>('active')

const activeJobs = computed(() => notifyStore.activeJobs || [])

const historyRecords = ref<AsyncJob[]>([])
const historyTotal = ref(0)
const historyPage = ref(1)
const historySize = ref(20)
const historyJobTypes = ref<string[]>([])
const historyLoading = ref(false)
const historyExporting = ref(false)
const historyError = ref('')
const historyFilters = reactive({
  status: '',
  jobType: '',
  keyword: '',
})

const historyQuery = computed(() => ({
  page: historyPage.value,
  size: historySize.value,
  status: historyFilters.status || undefined,
  jobType: historyFilters.jobType || undefined,
  keyword: historyFilters.keyword.trim() || undefined,
}))

/** 刷新活跃任务与历史列表（历史列表始终重新加载以保持 Tab 数量准确）。 */
async function refreshAll() {
  refreshing.value = true
  try {
    await Promise.allSettled([notifyStore.refreshActive(), loadHistory()])
  } finally {
    refreshing.value = false
  }
}

/** 加载当前筛选条件下的历史后台任务。 */
async function loadHistory() {
  historyLoading.value = true
  historyError.value = ''
  try {
    const page = await jobsApi.history(historyQuery.value)
    historyRecords.value = page.records ?? []
    historyTotal.value = page.total ?? 0
    historyPage.value = page.page ?? historyPage.value
    historySize.value = page.size ?? historySize.value
    historyJobTypes.value = page.jobTypes ?? []
  } catch (error) {
    historyError.value = error instanceof Error ? error.message : '历史任务加载失败'
  } finally {
    historyLoading.value = false
  }
}

/** 筛选条件变化：回到第一页重新查询。 */
function onFilterChange() {
  historyPage.value = 1
  void loadHistory()
}

/** 每页大小变化：回到第一页重新查询。 */
function onSizeChange() {
  historyPage.value = 1
  void loadHistory()
}

/** 导出当前筛选条件下的全部历史任务（CSV / TXT）。 */
async function onExportHistory(format: 'csv' | 'txt') {
  historyExporting.value = true
  try {
    const file: TextExportFile = await jobsApi.exportHistory({
      ...historyQuery.value,
      format,
    })
    downloadTextFile(file.filename, file.content, file.contentType)
    ElMessage.success(`已导出 ${file.filename}`)
  } catch {
    /* 拦截器已提示 */
  } finally {
    historyExporting.value = false
  }
}

/** 是否支持从任务列表回到业务页面。 */
function canOpen(job: AsyncJob): boolean {
  return job.jobType === ROLEPLAY_WORKSPACE_JOB && !!job.refId
}

/** 打开角色目录生成任务对应的预览/进度页（带 importId 恢复）。 */
function openJob(job: AsyncJob) {
  if (!canOpen(job)) return
  router.push({ name: 'app-roleplay-workspace', query: { importId: String(job.refId) } })
}

/** 进度百分比。 */
function progressPercent(job: AsyncJob): number {
  if (job.progress != null) return Math.max(0, Math.min(100, job.progress))
  if (job.status === 'SUCCEEDED') return 100
  return 0
}

/** 尚无进度上报时使用不确定进度条。 */
function isRunningWithUnknownProgress(job: AsyncJob): boolean {
  return (job.status === 'RUNNING' || job.status === 'PENDING') && job.progress == null
}

/** 状态文案。 */
function statusText(status: string): string {
  const map: Record<string, string> = {
    PENDING: '排队中',
    RUNNING: '进行中',
    SUCCEEDED: '已完成',
    FAILED: '失败',
  }
  return map[status] || status
}

/** 状态标签类型。 */
function statusTagType(status: string): 'primary' | 'success' | 'danger' | 'info' | 'warning' {
  if (status === 'SUCCEEDED') return 'success'
  if (status === 'FAILED') return 'danger'
  if (status === 'RUNNING') return 'primary'
  return 'info'
}

/** 任务类型文案。 */
function jobTypeText(jobType: string): string {
  const map: Record<string, string> = {
    roleplay_workspace_generate: '角色目录生成',
    kb_ingest: '知识库入库',
    rag_eval_run: 'RAG 评估',
    market_forecast: '行情预测',
    market_crash_risk: '崩盘风险',
    paper_trade_research: '模拟炒股搜集',
    paper_trade_ai_round: '模拟炒股交易',
    paper_trade_evaluator: '交易评估',
    paper_trade_warehouse: '票仓分析',
    paper_trade_cleanup: '票仓清理',
    paper_watchlist_dip_analysis: '自选股低点分析',
  }
  return map[jobType] || jobType
}

watch(activeTab, (tab) => {
  if (tab === 'history') void loadHistory()
})

onMounted(() => {
  void refreshAll()
})
</script>

<style scoped lang="less">
.task-page {
  height: 100%;
  overflow-y: auto;
  box-sizing: border-box;
  padding: 18px 24px 28px;
  background: #fff;
}

.task-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 12px;

  h3 {
    margin: 0 0 4px;
    font-size: 18px;
    color: #1a1a2e;
  }

  p {
    margin: 0;
    font-size: 13px;
    color: #8a8498;
  }
}

.task-tabs {
  :deep(.el-tabs__content) {
    overflow: visible;
  }
}

.tab-label {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.task-list {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(360px, 1fr));
  gap: 10px;
}

.task-card {
  border: 1px solid #ece6f5;
  border-radius: 10px;
  padding: 12px;
  background: #fff;
  min-width: 0;

  &.clickable {
    cursor: pointer;

    &:hover {
      border-color: #9d48ff;
      background: #faf8ff;
    }
  }
}

.task-card-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 4px;
}

.task-title {
  font-size: 13px;
  font-weight: 600;
  line-height: 1.4;
  color: #2f2740;
  word-break: break-all;
}

.task-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  margin-bottom: 8px;
  font-size: 12px;
  color: #8a8498;
}

.task-step {
  margin-top: 6px;
  font-size: 12px;
  color: #5b5568;
  line-height: 1.5;
}

.task-text {
  margin-top: 4px;
  font-size: 12px;
  color: #8a8498;
  line-height: 1.5;
  word-break: break-all;
}

.task-error {
  margin-top: 2px;
  font-size: 12px;
  color: #cf1322;
  line-height: 1.5;
  word-break: break-all;
}

.task-open {
  margin-top: 6px;
  font-size: 12px;
  color: #7b3fd4;
}

.history-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 10px;
}

.history-filters {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.history-alert {
  margin-bottom: 10px;
}

.history-table {
  width: 100%;

  .job-type {
    margin-top: 3px;
    font-size: 11px;
    color: #94a3b8;
    word-break: break-all;
  }

  :deep(.el-table__expanded-cell) {
    padding: 10px 16px 12px 50px;
    background: #faf8ff;
  }
}

.job-detail {
  display: flex;
  flex-direction: column;
  gap: 5px;
  font-size: 12px;
  line-height: 1.6;
  color: #5b5568;
  word-break: break-all;

  code {
    font-size: 11px;
    color: #64748b;
  }
}

.history-pager {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  margin-top: 12px;
  flex-wrap: wrap;
}

.pager-total {
  font-size: 12px;
  color: #8a8498;
}

.muted {
  color: #94a3b8;
}
</style>
