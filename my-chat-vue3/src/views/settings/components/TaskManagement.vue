<template>
  <div class="task-page">
    <div class="task-head">
      <div>
        <h3>后台任务</h3>
        <p>查看所有进行中任务与最近结束任务；点击角色目录生成任务可回到对应预览/进度页。</p>
      </div>
      <el-button size="small" :loading="recentLoading" @click="refreshRecent">刷新</el-button>
    </div>

    <section class="task-section">
      <div class="task-section-title">
        进行中
        <el-tag size="small" type="primary" effect="plain">{{ activeJobs.length }}</el-tag>
      </div>
      <el-empty v-if="activeJobs.length === 0" description="暂无进行中的后台任务" :image-size="56" />
      <div v-else class="task-list">
        <article v-for="job in activeJobs" :key="job.id" class="task-card">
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
        </article>
      </div>
    </section>

    <section class="task-section">
      <div class="task-section-title">
        最近结束
        <el-tag size="small" type="info" effect="plain">{{ recentJobs.length }}</el-tag>
      </div>
      <el-empty v-if="recentJobs.length === 0" description="暂无最近任务" :image-size="56" />
      <div v-else class="task-list">
        <article
          v-for="job in recentJobs"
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
            <span v-if="job.finishedAt">结束：{{ job.finishedAt }}</span>
          </div>
          <div v-if="job.errorMessage" class="task-error">{{ job.errorMessage }}</div>
          <div v-if="canOpen(job)" class="task-open">点击打开该任务的预览/结果</div>
        </article>
      </div>
    </section>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { useNotifyStore } from '@/stores/notify'
import { isTerminalStatus, type AsyncJob } from '@/types/jobs'

const ROLEPLAY_WORKSPACE_JOB = 'roleplay_workspace_generate'

const router = useRouter()
const notifyStore = useNotifyStore()
const recentLoading = ref(false)

const activeJobs = computed(() => notifyStore.activeJobs || [])
const recentJobs = computed(() => {
  const activeIds = new Set(activeJobs.value.map(j => j.id))
  return (notifyStore.recentJobs || [])
    .filter(j => isTerminalStatus(j.status) && !activeIds.has(j.id))
    .slice(0, 20)
})

/** 刷新最近任务。 */
async function refreshRecent() {
  recentLoading.value = true
  try {
    await Promise.all([notifyStore.refreshActive(), notifyStore.loadRecent()])
  } finally {
    recentLoading.value = false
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
  }
  return map[jobType] || jobType
}

onMounted(() => {
  void refreshRecent()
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
  margin-bottom: 16px;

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

.task-section {
  margin-bottom: 22px;
}

.task-section-title {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 10px;
  font-size: 14px;
  font-weight: 600;
  color: #3d2a6c;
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
  margin-top: 6px;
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
</style>
