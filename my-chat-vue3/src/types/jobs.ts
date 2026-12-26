/** 与后端 AsyncJobVO 对齐 */
export type JobStatus = 'PENDING' | 'RUNNING' | 'SUCCEEDED' | 'FAILED'

export interface AsyncJob {
  id: string
  jobType: string
  status: JobStatus
  title: string
  refId?: string | null
  errorMessage?: string | null
  /** 缺省 true：成功弹窗+音效；false 时成功静默，失败仍提醒 */
  notifyOnSuccess?: boolean
  /** 通用任务进度 0–100（可空；旧任务/未接入任务为空） */
  progress?: number | null
  /** 当前步骤/阶段 */
  currentStep?: string | null
  /** 进度详情/警告摘要 */
  progressText?: string | null
  createdAt?: string | null
  updatedAt?: string | null
  finishedAt?: string | null
}

export function isTerminalStatus(status: string | undefined): boolean {
  return status === 'SUCCEEDED' || status === 'FAILED'
}

/** 后台任务历史分页结果。 */
export interface AsyncJobHistoryPage {
  records: AsyncJob[]
  total: number
  page: number
  size: number
  jobTypes: string[]
}

/** 服务端文本文件导出结果。 */
export interface TextExportFile {
  filename: string
  contentType: string
  content: string
}
