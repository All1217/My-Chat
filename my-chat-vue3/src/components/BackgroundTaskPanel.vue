<template>
  <div class="bg-task-root">
    <el-badge :value="activeCount" :hidden="activeCount === 0" :max="99" class="bg-task-badge">
      <el-button class="bg-task-trigger" type="primary" plain size="small" @click="openDrawer">
        后台任务
      </el-button>
    </el-badge>

    <el-drawer v-model="visible" title="后台任务" size="430px" append-to-body>
      <div class="bg-task-body">
        <div class="bg-task-section-title">
          进行中
          <el-tag size="small" type="primary" effect="plain">{{ activeJobs.length }}</el-tag>
        </div>
        <el-empty v-if="activeJobs.length === 0" description="暂无进行中的后台任务" :image-size="56" />
        <div v-else class="bg-task-list">
          <article v-for="job in activeJobs" :key="job.id" class="bg-task-card">
            <div class="bg-task-head">
              <span class="bg-task-title">{{ job.title }}</span>
              <el-tag size="small" :type="statusTagType(job.status)">{{ statusText(job.status) }}</el-tag>
            </div>
            <div class="bg-task-meta">
              <span>{{ jobTypeText(job.jobType) }}</span>
              <span v-if="job.createdAt">开始：{{ job.createdAt }}</span>
            </div>
            <el-progress
              :percentage="progressPercent(job)"
              :indeterminate="isRunningWithUnknownProgress(job)"
              :stroke-width="8"
              :status="job.status === 'FAILED' ? 'exception' : undefined"
            />
            <div v-if="job.currentStep" class="bg-task-step">{{ job.currentStep }}</div>
            <div v-if="job.progressText" class="bg-task-text">{{ job.progressText }}</div>
            <div v-if="job.errorMessage" class="bg-task-error">{{ job.errorMessage }}</div>
          </article>
        </div>

        <div class="bg-task-section-title bg-task-recent-title">
          最近结束
          <el-tag size="small" type="info" effect="plain">{{ recentJobs.length }}</el-tag>
          <el-button text size="small" :loading="recentLoading" @click="refreshRecent">刷新</el-button>
        </div>
        <el-empty v-if="recentJobs.length === 0" description="暂无最近任务" :image-size="56" />
        <div v-else class="bg-task-list">
          <article
            v-for="job in recentJobs"
            :key="job.id"
            class="bg-task-card"
            :class="{ clickable: canOpen(job) }"
            @click="openJob(job)"
          >
            <div class="bg-task-head">
              <span class="bg-task-title">{{ job.title }}</span>
              <el-tag size="small" :type="statusTagType(job.status)">{{ statusText(job.status) }}</el-tag>
            </div>
            <div class="bg-task-meta">
              <span>{{ jobTypeText(job.jobType) }}</span>
              <span v-if="job.finishedAt">结束：{{ job.finishedAt }}</span>
            </div>
            <div v-if="job.errorMessage" class="bg-task-error">{{ job.errorMessage }}</div>
            <div v-if="canOpen(job)" class="bg-task-open">点击打开该任务的预览/结果</div>
          </article>
        </div>
      </div>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRouter } from 'vue-router'
import { useNotifyStore } from '@/stores/notify'
import { isTerminalStatus, type AsyncJob } from '@/types/jobs'

const ROLEPLAY_WORKSPACE_JOB = 'roleplay_workspace_generate'

const router = useRouter()
const notifyStore = useNotifyStore()
const visible = ref(false)
const recentLoading = ref(false)

const activeJobs = computed(() => notifyStore.activeJobs || [])
const activeCount = computed(() => activeJobs.value.length)
const recentJobs = computed(() => {
  const activeIds = new Set(activeJobs.value.map(j => j.id))
  return (notifyStore.recentJobs || [])
    .filter(j => isTerminalStatus(j.status) && !activeIds.has(j.id))
    .slice(0, 12)
})

/** 打开面板并刷新最近任务。 */
function openDrawer() {
  visible.value = true
  void refreshRecent()
}

/** 拉取最近任务。 */
async function refreshRecent() {
  recentLoading.value = true
  try {
    await notifyStore.loadRecent()
  } finally {
    recentLoading.value = false
  }
}

/** 是否支持从任务面板打开对应业务页面。 */
function canOpen(job: AsyncJob): boolean {
  return job.jobType === ROLEPLAY_WORKSPACE_JOB && !!job.refId
}

/** 打开任务对应页面；角色目录导入按 importId 恢复预览/进度。 */
function openJob(job: AsyncJob) {
  if (!canOpen(job)) {
    return
  }
  visible.value = false
  router.push({ name: 'app-roleplay-workspace', query: { importId: String(job.refId) } })
}

/** 进度百分比：优先通用 progress 字段，终态按状态兜底。 */
function progressPercent(job: AsyncJob): number {
  if (job.progress != null) return Math.max(0, Math.min(100, job.progress))
  if (job.status === 'SUCCEEDED') return 100
  return 0
}

/** 运行中但尚未上报进度时使用不确定进度条。 */
function isRunningWithUnknownProgress(job: AsyncJob): boolean {
  return (job.status === 'RUNNING' || job.status === 'PENDING') && job.progress == null
}

/** 状态中文。 */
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

/** 任务类型中文。 */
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
</script>

<style scoped lang="less">
.bg-task-root {
  position: fixed;
  right: 18px;
  bottom: 18px;
  z-index: 1800;
}

.bg-task-trigger {
  background: #fff !important;
  box-shadow: 0 4px 16px rgba(61, 42, 108, 0.16);
  border-color: #d9c9f2;
  color: #5b3b8c;
}

.bg-task-body {
  padding-bottom: 16px;
}

.bg-task-section-title {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 14px;
  font-weight: 600;
  color: #3d2a6c;
  margin-bottom: 10px;
}

.bg-task-recent-title {
  margin-top: 20px;
}

.bg-task-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.bg-task-card {
  border: 1px solid #ece6f5;
  border-radius: 10px;
  padding: 10px 12px;
  background: #fff;

  &.clickable {
    cursor: pointer;

    &:hover {
      border-color: #9d48ff;
      background: #faf8ff;
    }
  }
}

.bg-task-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 4px;
}

.bg-task-title {
  font-size: 13px;
  font-weight: 600;
  line-height: 1.4;
  color: #2f2740;
  word-break: break-all;
}

.bg-task-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  font-size: 12px;
  color: #8a8498;
  margin-bottom: 8px;
}

.bg-task-step {
  margin-top: 6px;
  font-size: 12px;
  color: #5b5568;
  line-height: 1.5;
}

.bg-task-text {
  margin-top: 4px;
  font-size: 12px;
  color: #8a8498;
  line-height: 1.5;
  word-break: break-all;
}

.bg-task-error {
  margin-top: 6px;
  font-size: 12px;
  color: #cf1322;
  line-height: 1.5;
  word-break: break-all;
}

.bg-task-open {
  margin-top: 6px;
  font-size: 12px;
  color: #7b3fd4;
}
</style>
