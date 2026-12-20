<template>
  <div class="rp-workspace">
    <div class="rp-workspace-head">
      <div>
        <el-button text @click="backToLibrary">← 角色库</el-button>
        <h2>整本 / 目录一键生成</h2>
        <p>选择服务端本地目录，自动识别正文、抽取角色卡/世界书/知识库与初始篇章，一键开始聊天；旧「从资料创建」仍保留。</p>
      </div>
      <el-button size="small" @click="goTaskCenter">后台任务</el-button>
    </div>

    <!-- 步骤 1：选择目录 + 识别报告 -->
    <section v-if="step === 'select'" class="rp-panel">
      <div class="rp-path-row">
        <el-input v-model="path" placeholder="服务端本地目录绝对路径，例如 E:\文档\re0-web-master" clearable @keyup.enter="runScan" />
        <el-button @click="pickerVisible = true">选择目录</el-button>
        <el-button type="primary" plain :loading="scanning" :disabled="!path.trim()" @click="runScan">扫描目录</el-button>
      </div>
      <el-alert v-if="scanError" type="error" :closable="false" :title="scanError" show-icon class="rp-mt" />

      <template v-if="scanResult">
        <div class="rp-stats">
          <div class="rp-stat"><span>选中文件</span><b>{{ scanResult.stats.selectedFiles }}</b></div>
          <div class="rp-stat"><span>章节</span><b>{{ scanResult.stats.chapterCount }}</b></div>
          <div class="rp-stat"><span>字符数</span><b>{{ formatNumber(scanResult.stats.selectedChars) }}</b></div>
          <div class="rp-stat"><span>已忽略</span><b>{{ scanResult.stats.ignoredFiles }}</b></div>
          <div class="rp-stat"><span>目录总文件</span><b>{{ scanResult.stats.totalFiles }}</b></div>
        </div>

        <div class="rp-option-grid">
          <div class="rp-option">
            <label>正文集合</label>
            <el-select v-model="collectionId" style="width: 100%" @change="runScan">
              <el-option
                v-for="item in scanResult.collections"
                :key="item.id"
                :label="`${item.id}（${item.language}，${item.fileCount} 文件 / ${formatNumber(item.charCount)} 字）`"
                :value="item.id"
              />
            </el-select>
          </div>
          <div class="rp-option">
            <label>生成深度</label>
            <el-select v-model="depth" style="width: 100%">
              <el-option label="自动（推荐：大作品先快速）" value="auto" />
              <el-option label="快速（均匀采样，先开聊）" value="quick" />
              <el-option label="标准（更大采样）" value="standard" />
              <el-option label="深度（全文分块，较慢）" value="deep" />
            </el-select>
          </div>
          <div class="rp-option">
            <label>目标角色（可选）</label>
            <el-input v-model="targetCharacter" clearable placeholder="不填则自动识别主角色" />
          </div>
          <div class="rp-option">
            <label>角色别名（可选）</label>
            <el-input v-model="targetAliasesText" clearable placeholder="如：爱蜜莉雅, 艾米莉娅（逗号分隔）" />
          </div>
          <div class="rp-option rp-switches">
            <div><el-switch v-model="includeExtras" active-text="纳入 IF/外传" @change="runScan" /></div>
            <div><el-switch v-model="autoKb" active-text="自动建知识库（单库多篇章）" /></div>
          </div>
        </div>

        <div class="rp-chapters">
          <div class="rp-sub-title">
            章节目录 <el-tag size="small" type="info">{{ scanResult.chapters.length }}</el-tag>
            <span class="rp-hint">默认排除 IF/外传（如 chapter999）</span>
          </div>
          <div class="rp-tags">
            <el-tag v-for="chapter in previewChapters" :key="chapter.id" size="small" effect="plain">
              {{ chapter.label }} · {{ formatNumber(chapter.charCount) }} 字
            </el-tag>
            <span v-if="scanResult.chapters.length > previewChapters.length" class="rp-hint">
              …等共 {{ scanResult.chapters.length }} 章
            </span>
          </div>
        </div>

        <div v-if="scanResult.ignored.length" class="rp-ignored">
          <div class="rp-sub-title">已自动忽略 / 排除（合计 {{ scanResult.stats.ignoredFiles }} 个文件）</div>
          <div class="rp-ignored-list">
            <div v-for="item in scanResult.ignored.slice(0, 12)" :key="item.reason + item.path" class="rp-ignored-row">
              <span>{{ item.reason }}</span>
              <span>{{ item.path }}</span>
              <span>{{ item.fileCount }} 个 / {{ formatSize(item.bytes) }}</span>
            </div>
            <div v-if="scanResult.ignored.length > 12" class="rp-hint">
              …等 {{ scanResult.ignored.length }} 组
            </div>
          </div>
        </div>

        <div v-if="scanResult.warnings.length" class="rp-warnings">
          <el-alert v-for="(w, i) in scanResult.warnings" :key="i" type="warning" :closable="false" :title="w" show-icon />
        </div>

        <div class="rp-actions">
          <el-button type="primary" :loading="starting" :disabled="scanning" @click="startGenerate(true)">
            一键生成并开聊
          </el-button>
          <el-button :loading="starting" :disabled="scanning" @click="startGenerate(false)">
            先生成预览
          </el-button>
          <span class="rp-hint">生成时只读取源目录，不修改原文件；可离开页面，稍后凭地址返回查看</span>
        </div>
      </template>
    </section>

    <!-- 步骤 2：生成中 -->
    <section v-else-if="step === 'running'" class="rp-panel">
      <div class="rp-running-head">
        <h3>正在理解资料并生成角色…</h3>
        <p>已提交「{{ importTask?.sourcePath }}」；生成会在后台继续，离开页面不会中断。</p>
      </div>
      <el-progress :percentage="progressPercent" :stroke-width="10" :status="undefined" />
      <div class="rp-progress-meta">
        <span>章节 {{ importTask?.progress?.chaptersDone || 0 }}/{{ importTask?.progress?.chaptersTotal || 0 }}</span>
        <span>块 {{ importTask?.progress?.mapDone || 0 }}/{{ importTask?.progress?.mapTotal || 0 }}</span>
        <span>{{ importTask?.progress?.coverageNote }}</span>
        <span>已等待 {{ elapsedSeconds }} 秒</span>
      </div>
      <div class="rp-step-list">
        <div v-for="item in importTask?.progress?.steps || []" :key="item.key" class="rp-step-row">
          <span class="rp-step-dot" :class="String(item.status).toLowerCase()"></span>
          <span class="rp-step-label">{{ item.label }}</span>
          <span class="rp-step-status">{{ statusText(item.status) }}</span>
          <span class="rp-step-detail">{{ item.detail }}</span>
        </div>
      </div>
      <div v-if="taskWarnings.length" class="rp-warnings">
        <el-alert v-for="(w, i) in taskWarnings" :key="i" type="warning" :closable="false" :title="w" show-icon />
      </div>
      <div class="rp-actions">
        <el-button @click="backToLibrary">返回角色库（后台继续）</el-button>
      </div>
    </section>

    <!-- 步骤 3：失败 -->
    <section v-else-if="step === 'failed'" class="rp-panel">
      <el-alert type="error" :closable="false" title="生成未完成" :description="errorText || '生成失败，请重试'" show-icon />
      <p class="rp-hint rp-mt">已成功的章节/块会保留；重试时会复用，不会从头再来。</p>
      <div class="rp-actions">
        <el-button @click="backToLibrary">返回角色库</el-button>
        <el-button type="primary" :loading="retrying" @click="retryTask">重试生成</el-button>
        <el-button @click="resetToSelect">重新选择目录</el-button>
      </div>
    </section>

    <!-- 步骤 4：预览编辑 + 开聊 -->
    <section v-else-if="step === 'preview'" class="rp-preview">
      <div class="rp-source-tags">
        <span>来源：{{ scanResult?.sourcePath || importTask?.sourcePath }}</span>
        <span v-if="importTask?.result?.targetCharacter">目标角色：{{ importTask.result.targetCharacter }}</span>
        <span v-if="selfCheck">
          覆盖率 {{ selfCheck.coveragePercent }}%（{{ formatNumber(selfCheck.sampledChars) }}/{{ formatNumber(selfCheck.totalChars) }} 字）
        </span>
      </div>

      <el-alert v-if="selfCheck?.failedChapters?.length" type="warning" :closable="false"
        :title="`以下章节抽取失败：${selfCheck.failedChapters.join('、')}；已成功的部分仍可使用，可稍后重试`"
        show-icon class="rp-mb" />

      <div class="rp-arc-box">
        <div class="rp-sub-title">初始篇章（默认最早可玩阶段，防剧透）</div>
        <el-select v-model="initialArc" style="width: 360px">
          <el-option v-for="arc in arcs" :key="arc.id" :label="`${arc.label}（${arc.id}）`" :value="arc.id" />
        </el-select>
        <div v-if="arcs.length" class="rp-arc-summary">
          <div v-for="arc in arcs" :key="arc.id" class="rp-arc-row">
            <el-tag size="small" :type="arc.id === initialArc ? 'primary' : 'info'" effect="plain">{{ arc.id }}</el-tag>
            <span class="rp-arc-label">{{ arc.label }}</span>
            <span class="rp-arc-text">{{ arc.summary || '（本篇章摘要待补充）' }}</span>
          </div>
        </div>
      </div>

      <RoleplayCardForm v-model="form" />

      <section class="rp-lore-edit">
        <div class="rp-lore-edit-head">
          <div>
            <h3>世界书草稿 <span class="rp-lore-count">{{ entries.length }}</span></h3>
            <p>按篇章（arc）区分；早期/通用条目不会包含后续剧情。可修改、删除或新增。</p>
          </div>
          <el-button size="small" type="primary" plain @click="addEntry">新增条目</el-button>
        </div>
        <el-empty v-if="entries.length === 0" description="模型未生成世界书条目；可手动新增，或直接保存角色" />
        <div v-else class="rp-entry-list">
          <article v-for="(entry, index) in entries" :key="index" class="rp-entry">
            <div class="rp-entry-head">
              <span class="rp-entry-index">#{{ index + 1 }}</span>
              <div class="rp-entry-controls">
                <el-tag size="small" effect="plain">arc={{ entry.arc || 'ALL' }}</el-tag>
                <el-switch v-model="entry.enabled" active-text="启用" />
                <el-button text type="danger" size="small" @click="removeEntry(index)">删除</el-button>
              </div>
            </div>
            <el-form label-position="top">
              <el-form-item label="关键词 *（逗号分隔）">
                <el-input v-model="entry.keysText" placeholder="例如：徽章, 赃物库" />
              </el-form-item>
              <el-form-item label="内容 *（1–2000 字）">
                <el-input v-model="entry.content" type="textarea" :rows="3" maxlength="2000" show-word-limit />
              </el-form-item>
              <div class="rp-entry-row">
                <el-form-item label="篇章">
                  <el-select v-model="entry.arc" style="width: 160px">
                    <el-option label="通用（ALL）" value="ALL" />
                    <el-option v-for="arc in arcs" :key="arc.id" :label="arc.id" :value="arc.id" />
                  </el-select>
                </el-form-item>
                <el-form-item label="优先级（越大越先）">
                  <el-input-number v-model="entry.priority" :min="0" :max="1000" :step="10" />
                </el-form-item>
                <el-form-item label="注入位置">
                  <el-select v-model="entry.position" style="width: 140px">
                    <el-option label="角色前" value="BEFORE_ROLE" />
                    <el-option label="角色后" value="AFTER_ROLE" />
                  </el-select>
                </el-form-item>
              </div>
            </el-form>
            <div v-if="entry.sourceRefs?.length" class="rp-entry-refs">
              来源：{{ entry.sourceRefs.join('、') }}
            </div>
          </article>
        </div>
      </section>

      <section v-if="selfCheck" class="rp-selfcheck">
        <div class="rp-sub-title">自检报告</div>
        <div class="rp-check-grid">
          <span>模式：{{ selfCheck.mode }}</span>
          <span>采样：{{ formatNumber(selfCheck.sampledChars) }} / {{ formatNumber(selfCheck.totalChars) }} 字（{{ selfCheck.coveragePercent }}%）</span>
          <span>失败章节：{{ selfCheck.failedChapters.length }}</span>
          <span>问题提醒：{{ selfCheck.issues.length }}</span>
        </div>
        <div v-if="selfCheck.warnings.length" class="rp-warnings">
          <div v-for="(w, i) in selfCheck.warnings.slice(0, 10)" :key="i" class="rp-warning-line">· {{ w }}</div>
        </div>
        <div v-if="selfCheck.issues.length" class="rp-issues">
          <div v-for="(issue, i) in selfCheck.issues" :key="i" class="rp-issue" :class="String(issue.severity).toLowerCase()">
            <b>[{{ issue.severity }}]</b> {{ issue.message }}
            <span v-if="issue.suggestion" class="rp-hint">（建议：{{ issue.suggestion }}）</span>
          </div>
        </div>
        <div class="rp-hint">生成结果基于抽样/抽取，建议核对；知识库会自动建为 1 个库（内含各篇章文档），检索时按当前篇章过滤。</div>
      </section>

      <div class="rp-arc-box rp-start-settings">
        <div class="rp-sub-title">开聊设置</div>
        <div class="rp-mode-cards">
          <button
            type="button"
            class="rp-mode-card"
            :class="{ active: conversationMode === 'STORY' }"
            @click="conversationMode = 'STORY'"
          >
            <b>剧情演绎</b>
            <span>按初始场景与开场白开场；你需要填写自己的身份（必填称呼和身份）。</span>
          </button>
          <button
            type="button"
            class="rp-mode-card"
            :class="{ active: conversationMode === 'COMPANION' }"
            @click="conversationMode = 'COMPANION'"
          >
            <b>自由陪伴</b>
            <span>无开场白，由你先开口；也可选填你的人设；角色按人设自然回应，可少量动作描写。</span>
          </button>
        </div>
        <div class="rp-hint rp-mt">
          {{ conversationMode === 'STORY'
            ? '剧情演绎需要指定你的身份（称呼、身份必填）；一键生成未填身份时会默认使用自由陪伴。'
            : '自由陪伴无需强制身份、无开场白；可在此选填你的人设（只填部分或留空都可以），留空按默认“你”处理。' }}
        </div>
        <div class="rp-option-grid rp-mt">
          <div class="rp-option">
            <label>{{ conversationMode === 'STORY' ? '你的称呼 *' : '你的称呼（可选）' }}</label>
            <el-input v-model="personaForm.name" maxlength="40" show-word-limit placeholder="例如：小林" />
          </div>
          <div class="rp-option">
            <label>{{ conversationMode === 'STORY' ? '你的身份/定位 *' : '你的身份/定位（可选）' }}</label>
            <el-input v-model="personaForm.identity" maxlength="120" show-word-limit placeholder="例如：巷中被救的异世界少年" />
          </div>
          <div class="rp-option">
            <label>与角色关系</label>
            <el-input v-model="personaForm.relationship" maxlength="120" show-word-limit placeholder="例如：刚被救下的陌生人" />
          </div>
          <div class="rp-option">
            <label>外貌/补充</label>
            <el-input v-model="personaForm.appearance" maxlength="300" show-word-limit placeholder="可选" />
          </div>
          <div class="rp-option rp-option-wide">
            <label>身份背景</label>
            <el-input v-model="personaForm.background" type="textarea" :rows="2" maxlength="600" show-word-limit placeholder="补充你在这场戏里的来历、处境等" />
          </div>
        </div>
      </div>

      <div v-if="saveWarnings.length" class="rp-warnings rp-mt">
        <el-alert v-for="(w, i) in saveWarnings" :key="i" type="warning" :closable="false" :title="w" show-icon />
      </div>

      <div class="rp-actions rp-sticky-actions">
        <el-button @click="resetToSelect">重新选择目录</el-button>
        <el-button :disabled="saving" @click="saveDraft(false)">仅保存角色</el-button>
        <el-button type="primary" :loading="saving" @click="saveDraft(true)">开始聊天</el-button>
      </div>
    </section>

    <DirectoryPicker v-model="pickerVisible" @selected="onDirSelected" />
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import DirectoryPicker from '@/components/DirectoryPicker.vue'
import RoleplayCardForm from '@/apps/roleplay/components/RoleplayCardForm.vue'
import { roleplayApi } from '@/apps/roleplay/api'
import type {
  RoleplayCardRequest,
  RoleplayConversationMode,
  RoleplayLorebookEntryRequest,
  RoleplayWorkspaceArc,
  RoleplayWorkspaceImport,
  RoleplayWorkspacePayload,
  RoleplayWorkspaceScan,
} from '@/apps/roleplay/types'

interface EntryDraft {
  keysText: string
  content: string
  priority: number
  position: string
  enabled: boolean
  arc: string
  sourceRefs: string[]
}

const router = useRouter()
const route = useRoute()
const pickerVisible = ref(false)
const path = ref('')
const scanning = ref(false)
const scanResult = ref<RoleplayWorkspaceScan | null>(null)
const scanError = ref('')
const collectionId = ref('')
const includeExtras = ref(false)
const depth = ref<'auto' | 'quick' | 'standard' | 'deep'>('auto')
const targetCharacter = ref('')
const targetAliasesText = ref('')
const autoKb = ref(true)
const starting = ref(false)
const retrying = ref(false)
const saving = ref(false)
const step = ref<'select' | 'running' | 'preview' | 'failed'>('select')
const importTask = ref<RoleplayWorkspaceImport | null>(null)
const errorText = ref('')
const autoStart = ref(false)
const elapsedSeconds = ref(0)
const startedAt = ref(0)
const saveWarnings = ref<string[]>([])

const form = reactive<RoleplayCardRequest>(emptyCard())
const entries = ref<EntryDraft[]>([])
const arcs = ref<RoleplayWorkspaceArc[]>([])
const initialArc = ref('')
const conversationMode = ref<RoleplayConversationMode>('COMPANION')
const personaForm = reactive({
  name: '',
  identity: '',
  relationship: '',
  background: '',
  appearance: '',
})
const selfCheck = ref<RoleplayWorkspacePayload['selfCheck'] | null>(null)
let timer: number | null = null
let elapsedTimer: number | null = null
let autoSaving = false

const previewChapters = computed(() => (scanResult.value?.chapters || []).slice(0, 18))
const taskWarnings = computed(() => {
  const progress = importTask.value?.progress
  return progress?.warnings || []
})
const progressPercent = computed(() => {
  const task = importTask.value
  if (!task) return 0
  if (task.status === 'SUCCEEDED') return 100
  const p = task.progress
  if (!p) return 5
  if (p.mapTotal > 0) return Math.min(99, Math.round((p.mapDone / p.mapTotal) * 100))
  if (p.chaptersTotal > 0) return Math.min(99, Math.round((p.chaptersDone / p.chaptersTotal) * 100))
  return 5
})

/** 空角色卡。 */
function emptyCard(): RoleplayCardRequest {
  return {
    name: '', tagline: '', description: '', personality: '', scenario: '',
    firstMessage: '', exampleDialogue: '', systemPrompt: '', tags: [], avatarUrl: null,
  }
}

/** 选择目录回调：写入路径并自动扫描。 */
function onDirSelected(value: string) {
  path.value = value
  runScan()
}

/** 扫描目录：返回识别报告并同步当前集合/IF 选项。 */
async function runScan() {
  if (!path.value.trim() || scanning.value) return
  scanning.value = true
  scanError.value = ''
  try {
    const result = await roleplayApi.scanWorkspace({
      path: path.value.trim(),
      collectionId: collectionId.value || undefined,
      includeExtras: includeExtras.value,
    })
    scanResult.value = result
    collectionId.value = result.selectedCollectionId
  } catch (error) {
    scanError.value = (error as Error).message
    scanResult.value = null
  } finally {
    scanning.value = false
  }
}

/** 启动生成：autoStart 为 true 时成功后自动保存并进入会话。 */
async function startGenerate(openChat: boolean) {
  if (!scanResult.value || scanResult.value.chapters.length === 0) {
    ElMessage.warning('请先扫描并确认目录资料')
    return
  }
  starting.value = true
  errorText.value = ''
  autoStart.value = openChat
  autoSaving = false
  try {
    const task = await roleplayApi.startWorkspace({
      path: scanResult.value.sourcePath,
      collectionId: collectionId.value || undefined,
      includeExtras: includeExtras.value,
      targetCharacter: targetCharacter.value.trim() || undefined,
      targetAliases: parseAliases(),
      depth: depth.value,
      autoKb: autoKb.value,
      autoStart: openChat,
    })
    importTask.value = task
    applyTask(task)
  } catch (error) {
    errorText.value = (error as Error).message
    ElMessage.error(errorText.value)
  } finally {
    starting.value = false
  }
}

/** 处理轮询/启动返回的任务状态。 */
function applyTask(task: RoleplayWorkspaceImport) {
  importTask.value = task
  if (task.status === 'SUCCEEDED') {
    stopTimers()
    openPreview(task.result)
    if (autoStart.value && task.result && !task.savedCharacterId) {
      if (!autoSaving) {
        autoSaving = true
        saveDraft(true)
      }
    }
    return
  }
  if (task.status === 'FAILED') {
    stopTimers()
    errorText.value = task.errorMessage || '生成失败，请重试'
    step.value = 'failed'
    return
  }
  step.value = 'running'
  startedAt.value = startedAt.value || Date.now()
  startPolling(task.id)
}

/** 每 2 秒轮询任务直到终态；不设固定短超时（长作品耗时更久）。 */
function startPolling(id: string) {
  stopTimers(false)
  elapsedSeconds.value = startedAt.value ? Math.floor((Date.now() - startedAt.value) / 1000) : 0
  elapsedTimer = window.setInterval(() => {
    elapsedSeconds.value = startedAt.value ? Math.floor((Date.now() - startedAt.value) / 1000) : 0
  }, 1000)
  const tick = async () => {
    try {
      const task = await roleplayApi.getWorkspace(id)
      applyTask(task)
      if (task.status === 'PENDING' || task.status === 'RUNNING') {
        timer = window.setTimeout(tick, 2000)
      }
    } catch (error) {
      // 轮询偶发失败继续重试
      errorText.value = (error as Error).message
      timer = window.setTimeout(tick, 3000)
    }
  }
  timer = window.setTimeout(tick, 1500)
}

/** 停止轮询/计时器；keepElapsed=true 时保留等待时间显示。 */
function stopTimers(keepElapsed = false) {
  if (timer != null) {
    window.clearTimeout(timer)
    timer = null
  }
  if (elapsedTimer != null) {
    window.clearInterval(elapsedTimer)
    elapsedTimer = null
  }
  if (!keepElapsed) return
}

/** 进入预览编辑：回填角色卡、世界书、篇章与自检。 */
function openPreview(result?: RoleplayWorkspacePayload | null) {
  if (!result || !result.card) {
    errorText.value = '生成结果为空，请重试'
    step.value = 'failed'
    return
  }
  const card = result.card
  form.name = card.name || ''
  form.tagline = card.tagline || ''
  form.description = card.description || ''
  form.personality = card.personality || ''
  form.scenario = card.scenario || ''
  form.firstMessage = card.firstMessage || ''
  form.exampleDialogue = card.exampleDialogue || ''
  form.systemPrompt = card.systemPrompt || ''
  form.tags = Array.isArray(card.tags) ? [...card.tags] : []
  form.avatarUrl = card.avatarUrl || null
  entries.value = (result.lorebookEntries || []).map(item => ({
    keysText: (item.keys || []).join(', '),
    content: item.content || '',
    priority: item.priority ?? 100,
    position: item.position || 'AFTER_ROLE',
    enabled: item.enabled !== false,
    arc: item.arc || 'ALL',
    sourceRefs: item.sourceRefs || [],
  }))
  arcs.value = result.arcs || []
  initialArc.value = result.initialArc || arcs.value[0]?.id || 'ALL'
  selfCheck.value = result.selfCheck || null
  saveWarnings.value = []
  step.value = 'preview'
}

/** 失败重试。 */
async function retryTask() {
  if (!importTask.value) return
  retrying.value = true
  errorText.value = ''
  try {
    const task = await roleplayApi.retryWorkspace(importTask.value.id)
    startedAt.value = Date.now()
    applyTask(task)
  } catch (error) {
    ElMessage.error((error as Error).message)
  } finally {
    retrying.value = false
  }
}

/** 保存角色并可选开聊；成功后跳会话或角色详情。 */
async function saveDraft(startSession: boolean) {
  if (!importTask.value) return
  if (!form.name.trim() || !form.description.trim() || !form.firstMessage.trim()) {
    ElMessage.warning('角色名、人设、开场白为必填')
    if (startSession) autoSaving = false
    return
  }
  if (startSession && conversationMode.value === 'STORY'
      && (!personaForm.name.trim() || !personaForm.identity.trim())) {
    ElMessage.warning('剧情演绎模式需要填写你的称呼和身份')
    if (startSession) autoSaving = false
    return
  }
  const lorebookEntries: RoleplayLorebookEntryRequest[] = []
  for (let i = 0; i < entries.value.length; i++) {
    const entry = entries.value[i]
    const keys = parseKeys(entry.keysText)
    const content = entry.content.trim()
    if (keys.length === 0 && content.length === 0) continue
    if (keys.length === 0) {
      ElMessage.warning(`世界书条目 #${i + 1} 缺少关键词`)
      if (startSession) autoSaving = false
      return
    }
    if (!content) {
      ElMessage.warning(`世界书条目 #${i + 1} 缺少内容`)
      if (startSession) autoSaving = false
      return
    }
    lorebookEntries.push({
      keys,
      content,
      priority: entry.priority,
      position: entry.position,
      enabled: entry.enabled,
      arc: entry.arc || 'ALL',
    })
  }
  saving.value = true
  try {
    const hasPersonaInput = [
      personaForm.name, personaForm.identity, personaForm.relationship,
      personaForm.background, personaForm.appearance,
    ].some(item => item.trim())
    const saved = await roleplayApi.saveWorkspace(importTask.value.id, {
      card: { ...form, tags: [...(form.tags || [])] },
      lorebookEntries,
      initialArc: initialArc.value,
      startSession,
      autoKb: autoKb.value,
      conversationMode: conversationMode.value,
      userPersona: startSession
        && (conversationMode.value === 'STORY' || hasPersonaInput)
        ? {
            name: personaForm.name.trim(),
            identity: personaForm.identity.trim(),
            relationship: personaForm.relationship.trim() || undefined,
            background: personaForm.background.trim() || undefined,
            appearance: personaForm.appearance.trim() || undefined,
          }
        : null,
    })
    saveWarnings.value = [...(saved.warnings || []), ...(saved.kbWarnings || [])]
    if (saved.kbWarnings?.length) {
      ElMessage.warning(`角色已保存；部分知识库未建好：${saved.kbWarnings[0]}`)
    } else {
      ElMessage.success(startSession ? '已开始聊天' : '角色已保存')
    }
    if (startSession && saved.sessionId) {
      router.replace({ name: 'app-roleplay-session', params: { sessionId: saved.sessionId } })
    } else {
      router.replace({ name: 'app-roleplay-character', params: { characterId: saved.characterId } })
    }
  } catch (error) {
    ElMessage.error((error as Error).message)
    if (startSession) autoSaving = false
  } finally {
    saving.value = false
  }
}

/** 回到目录选择步骤并重置状态。 */
function resetToSelect() {
  stopTimers()
  step.value = 'select'
  importTask.value = null
  errorText.value = ''
  autoStart.value = false
  autoSaving = false
  startedAt.value = 0
  elapsedSeconds.value = 0
  entries.value = []
  arcs.value = []
  conversationMode.value = 'COMPANION'
  personaForm.name = ''
  personaForm.identity = ''
  personaForm.relationship = ''
  personaForm.background = ''
  personaForm.appearance = ''
  selfCheck.value = null
  saveWarnings.value = []
  Object.assign(form, emptyCard())
  if (route.query.importId) {
    router.replace({ name: 'app-roleplay-workspace' })
  }
}

/** 新增空世界书条目（默认归档到当前初始篇章）。 */
function addEntry() {
  entries.value.push({
    keysText: '',
    content: '',
    priority: 100,
    position: 'AFTER_ROLE',
    enabled: true,
    arc: initialArc.value || 'ALL',
    sourceRefs: [],
  })
}

/** 删除世界书条目。 */
function removeEntry(index: number) {
  entries.value.splice(index, 1)
}

/** 关键词文本解析。 */
function parseKeys(text: string): string[] {
  const seen = new Set<string>()
  const keys: string[] = []
  for (const raw of text.split(/[,，\n]/)) {
    const key = raw.trim()
    if (key && !seen.has(key)) {
      seen.add(key)
      keys.push(key)
    }
  }
  return keys
}

/** 解析目标角色别名（逗号/换行分隔）。 */
function parseAliases(): string[] | undefined {
  const list = targetAliasesText.value
    .split(/[,，\n]/)
    .map(v => v.trim())
    .filter(Boolean)
  return list.length ? list : undefined
}

/** 返回角色库。 */
function backToLibrary() {
  stopTimers()
  router.push({ name: 'app-roleplay-library' })
}

/** 跳转全局设置 → 后台任务子页面。 */
function goTaskCenter() {
  router.push({ name: 'settings-tasks' })
}

/** 步骤状态文案。 */
function statusText(status: string): string {
  const map: Record<string, string> = {
    PENDING: '等待',
    RUNNING: '进行中',
    SUCCEEDED: '完成',
    FAILED: '失败',
    SKIPPED: '跳过',
  }
  return map[status] || status
}

/** 数字展示（带千分位）。 */
function formatNumber(value: number | null | undefined): string {
  return Number(value || 0).toLocaleString('zh-CN')
}

/** 文件大小展示。 */
function formatSize(size: number): string {
  if (size < 1024) return `${size} B`
  if (size < 1024 * 1024) return `${(size / 1024).toFixed(1)} KB`
  return `${(size / 1024 / 1024).toFixed(1)} MB`
}

onUnmounted(() => stopTimers())

/** 从后台任务面板带 importId 进入时恢复该任务（运行中继续轮询、成功进预览、失败可重试）。 */
async function resumeImport(importId: string) {
  try {
    const task = await roleplayApi.getWorkspace(importId)
    importTask.value = task
    if (task.errorMessage) {
      errorText.value = task.errorMessage
    }
    if (task.status === 'SUCCEEDED' && task.result) {
      if (task.savedSessionId) {
        router.replace({ name: 'app-roleplay-session', params: { sessionId: task.savedSessionId } })
        return
      }
      autoStart.value = false
      autoSaving = false
      openPreview(task.result)
      return
    }
    if (task.status === 'FAILED') {
      stopTimers()
      errorText.value = task.errorMessage || '生成失败，请重试'
      step.value = 'failed'
      return
    }
    autoStart.value = false
    autoSaving = false
    startedAt.value = Date.now()
    applyTask(task)
  } catch (error) {
    errorText.value = (error as Error).message
    ElMessage.error(errorText.value)
    step.value = 'select'
  }
}

onMounted(() => {
  const importId = route.query.importId
  if (typeof importId === 'string' && importId.trim()) {
    void resumeImport(importId.trim())
  }
})
</script>

<style scoped lang="less">
.rp-workspace {
  max-width: 1040px;
  margin: 0 auto;
  padding: 24px;
}

.rp-workspace-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 16px;

  h2 {
    margin: 6px 0 4px;
    font-size: 22px;
  }

  p {
    margin: 0;
    color: #8a8498;
    font-size: 13px;
  }
}

.rp-panel {
  background: #fff;
  border: 1px solid #e8e4f1;
  border-radius: 12px;
  padding: 18px;
}

.rp-path-row {
  display: flex;
  gap: 8px;
  align-items: center;
}

.rp-mt {
  margin-top: 12px;
}

.rp-mb {
  margin-bottom: 12px;
}

.rp-stats {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: 10px;
  margin-top: 14px;
}

.rp-stat {
  background: #faf8ff;
  border: 1px solid #eee8f8;
  border-radius: 10px;
  padding: 10px 12px;
  display: flex;
  flex-direction: column;
  gap: 4px;

  span {
    color: #8a8498;
    font-size: 12px;
  }

  b {
    font-size: 18px;
  }
}

.rp-option-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px 16px;
  margin-top: 14px;
}

.rp-option {
  label {
    display: block;
    font-size: 12px;
    color: #6b647b;
    margin-bottom: 5px;
  }
}

.rp-switches {
  display: flex;
  gap: 20px;
  align-items: center;
  padding-top: 16px;
}

.rp-chapters,
.rp-ignored {
  margin-top: 16px;
}

.rp-sub-title {
  font-weight: 600;
  font-size: 14px;
  margin-bottom: 8px;
  display: flex;
  align-items: center;
  gap: 8px;
}

.rp-hint {
  color: #8a8498;
  font-size: 12px;
  font-weight: 400;
}

.rp-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.rp-ignored-list {
  border: 1px solid #eee8f8;
  border-radius: 10px;
  overflow: hidden;
}

.rp-ignored-row {
  display: grid;
  grid-template-columns: 1.2fr 1.4fr 0.8fr;
  gap: 8px;
  padding: 7px 10px;
  font-size: 12px;
  color: #5b5568;

  &:nth-child(even) {
    background: #faf8ff;
  }
}

.rp-warnings {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin-top: 12px;
}

.rp-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
  margin-top: 18px;
}

.rp-sticky-actions {
  position: sticky;
  bottom: 0;
  padding: 12px 0;
  background: #fff;
  border-top: 1px solid #eee8f8;
}

.rp-running-head {
  h3 {
    margin: 0 0 4px;
  }

  p {
    margin: 0 0 16px;
    color: #8a8498;
    font-size: 13px;
  }
}

.rp-progress-meta {
  display: flex;
  gap: 18px;
  flex-wrap: wrap;
  margin-top: 10px;
  color: #6b647b;
  font-size: 12px;
}

.rp-step-list {
  margin-top: 14px;
  border: 1px solid #eee8f8;
  border-radius: 10px;
  padding: 8px 12px;
}

.rp-step-row {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 6px 0;
  font-size: 13px;
  border-bottom: 1px dashed #f0ecf7;

  &:last-child {
    border-bottom: none;
  }
}

.rp-step-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: #d8d2e5;

  &.running {
    background: #9d48ff;
  }

  &.succeeded {
    background: #52c41a;
  }

  &.failed {
    background: #ff4d4f;
  }

  &.skipped {
    background: #b7b0c4;
  }
}

.rp-step-label {
  min-width: 96px;
  font-weight: 500;
}

.rp-step-status {
  min-width: 48px;
  color: #8a8498;
  font-size: 12px;
}

.rp-step-detail {
  color: #6b647b;
  font-size: 12px;
}

.rp-source-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 14px;
  color: #6b647b;
  font-size: 12px;
  margin-bottom: 12px;
}

.rp-arc-box {
  background: #fff;
  border: 1px solid #e8e4f1;
  border-radius: 12px;
  padding: 14px 16px;
  margin-bottom: 14px;
}

.rp-arc-summary {
  margin-top: 10px;
  max-height: 180px;
  overflow: auto;
}

.rp-arc-row {
  display: flex;
  gap: 8px;
  align-items: baseline;
  padding: 4px 0;
  font-size: 12px;
}

.rp-arc-label {
  font-weight: 500;
  min-width: 120px;
}

.rp-arc-text {
  color: #6b647b;
  flex: 1;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.rp-lore-edit {
  background: #fff;
  border: 1px solid #e8e4f1;
  border-radius: 12px;
  padding: 16px;
  margin-top: 14px;
}

.rp-lore-edit-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  margin-bottom: 10px;

  h3 {
    margin: 0 0 4px;
    font-size: 15px;
  }

  p {
    margin: 0;
    color: #8a8498;
    font-size: 12px;
  }
}

.rp-lore-count {
  color: #9d48ff;
}

.rp-entry-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.rp-entry {
  border: 1px solid #eee8f8;
  border-radius: 10px;
  padding: 10px 12px;
}

.rp-entry-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 6px;
}

.rp-entry-index {
  color: #8a8498;
  font-size: 12px;
}

.rp-entry-controls {
  display: flex;
  gap: 10px;
  align-items: center;
}

.rp-entry-row {
  display: flex;
  gap: 16px;
  flex-wrap: wrap;
}

.rp-entry-refs {
  color: #8a8498;
  font-size: 12px;
  margin-top: 4px;
}

.rp-selfcheck {
  background: #fff;
  border: 1px solid #e8e4f1;
  border-radius: 12px;
  padding: 14px 16px;
  margin-top: 14px;
}

.rp-check-grid {
  display: flex;
  flex-wrap: wrap;
  gap: 16px;
  color: #5b5568;
  font-size: 12px;
  margin-bottom: 8px;
}

.rp-warning-line {
  color: #8a6d1f;
  font-size: 12px;
  padding: 2px 0;
}

.rp-issue {
  font-size: 12px;
  padding: 4px 0;

  &.warn {
    color: #8a6d1f;
  }

  &.block {
    color: #cf1322;
  }
}

@media (max-width: 760px) {
  .rp-stats {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .rp-option-grid {
    grid-template-columns: 1fr;
  }

  .rp-path-row {
    flex-wrap: wrap;
  }
}

.rp-mode-cards {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px;
}

.rp-mode-card {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 10px 12px;
  text-align: left;
  background: #faf8ff;
  border: 1px solid #e6dcf7;
  border-radius: 10px;
  cursor: pointer;

  b {
    font-size: 13px;
    color: #3d2a6c;
  }

  span {
    font-size: 12px;
    line-height: 1.5;
    color: #7d7590;
  }

  &.active {
    border-color: #8a4fff;
    background: #f3ecff;
    box-shadow: 0 0 0 2px rgba(138, 79, 255, 0.12);
  }
}

.rp-option-wide {
  grid-column: 1 / -1;
}
</style>
