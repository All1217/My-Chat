import { defineStore } from 'pinia'
import { ref } from 'vue'
import { ElNotification } from 'element-plus'
import { jobsApi } from '@/api/jobs'
import type { AsyncJob } from '@/types/jobs'
import { isTerminalStatus } from '@/types/jobs'
import { playNotifySound, unlockNotifySound } from '@/utils/notifySound'

const KB_INGEST = 'kb_ingest'
const INGEST_COALESCE_MS = 1500

/**
 * 全局任务通知：挂在 App.vue，路由切换不断线。
 * 后端 Job 是事实源；本 store 只订阅 SSE 并弹出 ElNotification。
 */
export const useNotifyStore = defineStore('notify', () => {
  const activeJobs = ref<AsyncJob[]>([])
  const recentJobs = ref<AsyncJob[]>([])
  const connected = ref(false)

  let eventSource: EventSource | null = null
  let gestureBound = false
  const terminalCallbacks: Array<(job: AsyncJob) => void> = []

  let ingestBuffer: AsyncJob[] = []
  let ingestTimer: ReturnType<typeof setTimeout> | undefined

  function bindUnlockGesture() {
    if (gestureBound || typeof document === 'undefined') return
    gestureBound = true
    document.addEventListener('pointerdown', unlockNotifySound, { once: true })
  }

  function upsertActive(job: AsyncJob) {
    const idx = activeJobs.value.findIndex(j => j.id === job.id)
    if (isTerminalStatus(job.status)) {
      if (idx >= 0) activeJobs.value.splice(idx, 1)
      return
    }
    if (idx >= 0) {
      activeJobs.value[idx] = job
    } else {
      activeJobs.value.push(job)
    }
  }

  function showSingleNotify(job: AsyncJob) {
    const ok = job.status === 'SUCCEEDED'
    ElNotification({
      title: ok ? '任务完成' : '任务失败',
      message: ok ? job.title : (job.errorMessage || job.title),
      type: ok ? 'success' : 'error',
      duration: 5000,
    })
  }

  function flushIngestNotify() {
    const jobs = ingestBuffer
    ingestBuffer = []
    ingestTimer = undefined
    if (jobs.length === 0) return
    if (jobs.length === 1) {
      showSingleNotify(jobs[0])
    } else {
      const ok = jobs.filter(j => j.status === 'SUCCEEDED').length
      const fail = jobs.length - ok
      ElNotification({
        title: fail === 0 ? '入库完成' : '入库结束',
        message: `已完成 ${ok} 个` + (fail ? ` / 失败 ${fail} 个` : ''),
        type: fail === 0 ? 'success' : 'warning',
        duration: 5000,
      })
    }
    playNotifySound()
  }

  function notifyTerminal(job: AsyncJob) {
    for (const cb of terminalCallbacks) {
      try {
        cb(job)
      } catch {
        /* 业务回调失败不影响通知 */
      }
    }

    if (job.status === 'SUCCEEDED' && job.notifyOnSuccess === false) {
      return
    }

    if (job.jobType === KB_INGEST) {
      ingestBuffer.push(job)
      if (ingestTimer) clearTimeout(ingestTimer)
      ingestTimer = setTimeout(flushIngestNotify, INGEST_COALESCE_MS)
      return
    }

    showSingleNotify(job)
    playNotifySound()
  }

  function onJobEvent(job: AsyncJob) {
    upsertActive(job)
    if (isTerminalStatus(job.status)) {
      pushRecent(job)
      notifyTerminal(job)
    }
  }

  /** 把终态任务写入最近列表（按 id 去重，保留最新 20 条）。 */
  function pushRecent(job: AsyncJob) {
    const idx = recentJobs.value.findIndex(j => j.id === job.id)
    if (idx >= 0) {
      recentJobs.value[idx] = job
    } else {
      recentJobs.value.unshift(job)
    }
    recentJobs.value = recentJobs.value
      .sort((a, b) => String(b.createdAt || '').localeCompare(String(a.createdAt || '')))
      .slice(0, 20)
  }

  /** 拉取最近任务（含历史终态），用于面板首次打开/刷新补洞。 */
  async function loadRecent(limit = 20) {
    try {
      recentJobs.value = (await jobsApi.listRecent(limit)) ?? []
    } catch {
      // 保留现有列表
    }
  }

  /** 重新拉取进行中任务：SSE 断线重连/后端重启后用于清掉已失效的本地任务。 */
  async function refreshActive() {
    try {
      activeJobs.value = (await jobsApi.listActive()) ?? []
    } catch {
      // 拉取失败保留现有列表，等待下次重试
    }
  }

  async function connect() {
    bindUnlockGesture()
    if (eventSource) return

    eventSource = jobsApi.openJobStream()
    eventSource.addEventListener('job', (ev: MessageEvent) => {
      try {
        const job = JSON.parse(ev.data) as AsyncJob
        onJobEvent(job)
      } catch {
        /* 忽略非 JSON */
      }
    })
    eventSource.onopen = () => {
      connected.value = true
      // SSE 不重放历史；重连后必须重新拉 active/recent，否则后端重启前的任务会永远挂在本地
      void refreshActive()
      void loadRecent()
    }
    eventSource.onerror = () => {
      connected.value = false
    }

    await refreshActive()
    void loadRecent()
  }

  function disconnect() {
    eventSource?.close()
    eventSource = null
    connected.value = false
  }

  function onJobTerminal(cb: (job: AsyncJob) => void) {
    terminalCallbacks.push(cb)
    return () => {
      const i = terminalCallbacks.indexOf(cb)
      if (i >= 0) terminalCallbacks.splice(i, 1)
    }
  }

  return {
    activeJobs,
    recentJobs,
    connected,
    connect,
    disconnect,
    loadRecent,
    refreshActive,
    unlockSound: unlockNotifySound,
    onJobTerminal,
  }
})
