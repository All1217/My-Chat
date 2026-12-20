<template>
  <div class="rp-creation">
    <div class="rp-creation-head">
      <div>
        <el-button text @click="backToLibrary">← 角色库</el-button>
        <h2>从资料创建角色</h2>
        <p>上传角色/世界设定资料，AI 抽取角色卡与世界书草稿；你可以在保存前逐项修改。</p>
      </div>
    </div>

    <el-steps :active="stepIndex" finish-status="success" align-center class="rp-steps">
      <el-step title="上传资料" description="1–5 份，支持文本类资料" />
      <el-step title="抽取草稿" description="异步解析 + 模型抽取" />
      <el-step title="编辑保存" description="校对角色卡与世界书" />
    </el-steps>

    <!-- 步骤 1：上传 -->
    <section v-if="step === 'upload'" class="rp-panel">
      <div
        class="rp-dropzone"
        :class="{ dragging: dragging }"
        @click="pickFiles"
        @dragover.prevent="dragging = true"
        @dragleave.prevent="dragging = false"
        @drop.prevent="onDrop"
      >
        <input
          ref="fileInputRef"
          type="file"
          multiple
          hidden
          accept=".pdf,.docx,.xlsx,.html,.htm,.txt,.md"
          @change="onFilesPicked"
        />
        <div class="rp-dropzone-icon">＋</div>
        <div class="rp-dropzone-title">点击选择或拖拽资料到此处</div>
        <div class="rp-dropzone-hint">
          支持 pdf / docx / xlsx / html / htm / txt / md；1–5 份；单文件 ≤ 50MB，总计 ≤ 30MB
        </div>
        <div class="rp-dropzone-hint">资料越聚焦（角色设定、世界观、人物关系），抽取质量越高；扫描 PDF 可能提取不全。</div>
      </div>

      <div v-if="selectedFiles.length" class="rp-file-list">
        <div v-for="(file, index) in selectedFiles" :key="file.name + file.size + index" class="rp-file-row">
          <div class="rp-file-main">
            <span class="rp-file-name">{{ file.name }}</span>
            <span class="rp-file-size">{{ formatSize(file.size) }}</span>
          </div>
          <el-button text type="danger" size="small" :disabled="extracting" @click.stop="removeFile(index)">
            移除
          </el-button>
        </div>
      </div>

      <div class="rp-creation-actions">
        <el-button type="primary" :loading="extracting" :disabled="selectedFiles.length === 0" @click="startExtract">
          开始抽取
        </el-button>
      </div>
    </section>

    <!-- 步骤 2：轮询 -->
    <section v-else-if="step === 'polling'" class="rp-panel rp-polling">
      <el-icon class="is-loading rp-polling-icon"><Loading /></el-icon>
      <h3>正在抽取角色草稿…</h3>
      <p class="rp-polling-text">
        已提交 {{ draft?.sourceFiles?.length || selectedFiles.length }} 份资料，正在解析并调用模型；通常 10–40 秒。
      </p>
      <p class="rp-polling-meta">已等待 {{ pollSeconds }} 秒 / 最长 120 秒</p>
      <div class="rp-creation-actions">
        <el-button @click="resetAll">取消并重新上传</el-button>
      </div>
    </section>

    <!-- 步骤 3：失败 -->
    <section v-else-if="step === 'failed'" class="rp-panel rp-failed">
      <el-alert
        type="error"
        :closable="false"
        title="抽取未完成"
        :description="errorText || draft?.errorMessage || '模型抽取失败，请重试'"
        show-icon
      />
      <p class="rp-failed-hint">
        常见原因：资料未解析出文本、模型输出缺字段、Key/配额异常。可以换一份文本资料重试；超长资料建议改用“知识库”绑定。
      </p>
      <div class="rp-creation-actions">
        <el-button @click="backToLibrary">返回角色库</el-button>
        <el-button type="primary" @click="resetAll">重新上传</el-button>
      </div>
    </section>

    <!-- 步骤 4：编辑保存 -->
    <section v-else class="rp-edit-step">
      <div class="rp-source-tags">
        <span>来源资料：</span>
        <el-tag v-for="name in draft?.sourceFiles || []" :key="name" size="small" effect="plain">{{ name }}</el-tag>
      </div>

      <RoleplayCardForm v-model="form" />

      <section class="rp-lore-edit">
        <div class="rp-lore-edit-head">
          <div>
            <h3>世界书条目草稿 <span class="rp-lore-count">{{ entries.length }}</span></h3>
            <p>保存时会和角色一起落库；关键词命中才注入。可修改、删除或新增。</p>
          </div>
          <el-button size="small" type="primary" plain @click="addEntry">新增条目</el-button>
        </div>
        <el-empty v-if="entries.length === 0" description="模型未抽取到世界书条目；可手动新增，或直接保存角色" />
        <div v-else class="rp-entry-list">
          <article v-for="(entry, index) in entries" :key="index" class="rp-entry">
            <div class="rp-entry-head">
              <span class="rp-entry-index">#{{ index + 1 }}</span>
              <div class="rp-entry-controls">
                <el-switch v-model="entry.enabled" active-text="启用" />
                <el-button text type="danger" size="small" @click="removeEntry(index)">删除</el-button>
              </div>
            </div>
            <el-form label-position="top">
              <el-form-item label="关键词 *（逗号分隔）">
                <el-input v-model="entry.keysText" placeholder="例如：月刃, 银月" />
              </el-form-item>
              <el-form-item label="内容 *（1–2000 字）">
                <el-input
                  v-model="entry.content"
                  type="textarea"
                  :rows="3"
                  maxlength="2000"
                  show-word-limit
                  placeholder="命中关键词时注入的世界设定。"
                />
              </el-form-item>
              <div class="rp-entry-row">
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
          </article>
        </div>
      </section>

      <div class="rp-creation-actions rp-sticky-actions">
        <el-button :disabled="saving" @click="resetAll">重新上传</el-button>
        <el-button type="primary" :loading="saving" @click="saveDraft">保存为角色</el-button>
      </div>
    </section>
  </div>
</template>

<script setup lang="ts">
import { computed, onUnmounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Loading } from '@element-plus/icons-vue'
import { roleplayApi } from '@/apps/roleplay/api'
import RoleplayCardForm from '@/apps/roleplay/components/RoleplayCardForm.vue'
import type {
  RoleplayCardRequest,
  RoleplayCreationDraft,
  RoleplayLorebookEntryRequest,
} from '@/apps/roleplay/types'

interface EntryDraft {
  keysText: string
  content: string
  priority: number
  position: string
  enabled: boolean
}

const router = useRouter()
const fileInputRef = ref<HTMLInputElement | null>(null)
const step = ref<'upload' | 'polling' | 'edit' | 'failed'>('upload')
const selectedFiles = ref<File[]>([])
const dragging = ref(false)
const extracting = ref(false)
const saving = ref(false)
const draft = ref<RoleplayCreationDraft | null>(null)
const pollSeconds = ref(0)
const errorText = ref('')
const entries = ref<EntryDraft[]>([])
let timer: number | null = null

const ALLOWED_EXT = ['pdf', 'docx', 'xlsx', 'html', 'htm', 'txt', 'md']
const MAX_FILES = 5
const MAX_TOTAL_BYTES = 30 * 1024 * 1024
const MAX_SINGLE_BYTES = 50 * 1024 * 1024

const form = reactive<RoleplayCardRequest>(emptyCard())
const stepIndex = computed(() => {
  if (step.value === 'upload') return 0
  if (step.value === 'edit') return 2
  return 1
})

/** 空角色卡。 */
function emptyCard(): RoleplayCardRequest {
  return {
    name: '',
    tagline: '',
    description: '',
    personality: '',
    scenario: '',
    firstMessage: '',
    exampleDialogue: '',
    systemPrompt: '',
    tags: [],
    avatarUrl: null,
  }
}

/** 回到角色库。 */
function backToLibrary() {
  stopTimer()
  router.push({ name: 'app-roleplay-library' })
}

/** 打开文件选择器。 */
function pickFiles() {
  fileInputRef.value?.click()
}

/** 文件选择回调。 */
function onFilesPicked(event: Event) {
  const input = event.target as HTMLInputElement
  addFiles(Array.from(input.files || []))
  input.value = ''
}

/** 拖拽回调。 */
function onDrop(event: DragEvent) {
  dragging.value = false
  if (step.value !== 'upload') return
  addFiles(Array.from(event.dataTransfer?.files || []))
}

/** 追加文件并客户端预校验；不通过保持原列表。 */
function addFiles(incoming: File[]) {
  if (incoming.length === 0) return
  const next = [...selectedFiles.value]
  for (const file of incoming) {
    if (next.some(item => item.name === file.name && item.size === file.size)) continue
    next.push(file)
  }
  if (next.length > MAX_FILES) {
    ElMessage.warning(`一次最多上传 ${MAX_FILES} 份资料`)
    return
  }
  for (const file of next) {
    const ext = file.name.split('.').pop()?.toLowerCase() || ''
    if (!ALLOWED_EXT.includes(ext)) {
      ElMessage.warning(`不支持的文件类型：${file.name}；支持 ${ALLOWED_EXT.join('/')}`)
      return
    }
    if (file.size > MAX_SINGLE_BYTES) {
      ElMessage.warning(`单个文件不能超过 50MB：${file.name}`)
      return
    }
  }
  const total = next.reduce((sum, file) => sum + file.size, 0)
  if (total > MAX_TOTAL_BYTES) {
    ElMessage.warning('资料总大小不能超过 30MB')
    return
  }
  selectedFiles.value = next
}

/** 移除待上传文件。 */
function removeFile(index: number) {
  selectedFiles.value = selectedFiles.value.filter((_, i) => i !== index)
}

/** 开始抽取：提交后进入轮询。 */
async function startExtract() {
  if (selectedFiles.value.length === 0) {
    ElMessage.warning('请先选择资料')
    return
  }
  extracting.value = true
  errorText.value = ''
  try {
    draft.value = await roleplayApi.extractCreation(selectedFiles.value)
    step.value = 'polling'
    pollSeconds.value = 0
    startPolling()
  } catch (error) {
    errorText.value = (error as Error).message
    ElMessage.error(errorText.value)
  } finally {
    extracting.value = false
  }
}

/** 每 2 秒轮询草稿；成功进入编辑，失败进入错误页；最长 120 秒。 */
function startPolling() {
  stopTimer()
  const tick = async () => {
    if (!draft.value) return
    try {
      const current = await roleplayApi.getCreation(draft.value.id)
      draft.value = current
      if (current.status === 'SUCCEEDED') {
        stopTimer()
        applyDraft(current)
        return
      }
      if (current.status === 'FAILED') {
        stopTimer()
        errorText.value = current.errorMessage || '模型抽取失败，请重试'
        step.value = 'failed'
        return
      }
    } catch {
      // 轮询偶发失败继续重试，超时后统一提示
    }
    pollSeconds.value += 2
    if (pollSeconds.value >= 120) {
      stopTimer()
      errorText.value = '抽取超时（120 秒），请重试或换用更小的资料'
      step.value = 'failed'
      return
    }
    timer = window.setTimeout(tick, 2000)
  }
  pollSeconds.value = 0
  timer = window.setTimeout(tick, 1000)
}

/** 停止轮询定时器。 */
function stopTimer() {
  if (timer != null) {
    window.clearTimeout(timer)
    timer = null
  }
}

/** 把草稿载荷回填到编辑表单。 */
function applyDraft(current: RoleplayCreationDraft) {
  const payload = current.draft
  if (!payload || !payload.card) {
    errorText.value = '模型返回的草稿为空，请重新上传'
    step.value = 'failed'
    return
  }
  const card = payload.card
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
  entries.value = (payload.lorebookEntries || []).map(item => ({
    keysText: (item.keys || []).join(', '),
    content: item.content || '',
    priority: item.priority ?? 100,
    position: item.position || 'AFTER_ROLE',
    enabled: item.enabled !== false,
  }))
  step.value = 'edit'
}

/** 新增空世界书条目。 */
function addEntry() {
  entries.value.push({
    keysText: '',
    content: '',
    priority: 100,
    position: 'AFTER_ROLE',
    enabled: true,
  })
}

/** 删除世界书条目。 */
function removeEntry(index: number) {
  entries.value.splice(index, 1)
}

/** 解析关键词文本。 */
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

/** 保存草稿为角色：先校验必填与条目，再提交；成功后跳角色详情。 */
async function saveDraft() {
  if (!draft.value) return
  if (!form.name.trim() || !form.description.trim() || !form.firstMessage.trim()) {
    ElMessage.warning('角色名、人设、开场白为必填')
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
      return
    }
    if (!content) {
      ElMessage.warning(`世界书条目 #${i + 1} 缺少内容`)
      return
    }
    lorebookEntries.push({
      keys,
      content,
      priority: entry.priority,
      position: entry.position,
      enabled: entry.enabled,
    })
  }
  saving.value = true
  try {
    const saved = await roleplayApi.saveCreation(draft.value.id, {
      card: { ...form, tags: [...(form.tags || [])] },
      lorebookEntries,
    })
    ElMessage.success('角色已保存')
    router.replace({ name: 'app-roleplay-character', params: { characterId: saved.id } })
  } catch (error) {
    ElMessage.error((error as Error).message)
  } finally {
    saving.value = false
  }
}

/** 重置整个流程。 */
function resetAll() {
  stopTimer()
  step.value = 'upload'
  selectedFiles.value = []
  draft.value = null
  errorText.value = ''
  pollSeconds.value = 0
  entries.value = []
  Object.assign(form, emptyCard())
}

/** 文件大小展示。 */
function formatSize(size: number): string {
  if (size < 1024) return `${size} B`
  if (size < 1024 * 1024) return `${(size / 1024).toFixed(1)} KB`
  return `${(size / 1024 / 1024).toFixed(1)} MB`
}

onUnmounted(stopTimer)
</script>

<style scoped lang="less">
.rp-creation {
  max-width: 980px;
  margin: 0 auto;
  padding: 24px;
}

.rp-creation-head {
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

.rp-steps {
  margin-bottom: 16px;
}

.rp-panel {
  background: #fff;
  border: 1px solid #e8e4f1;
  border-radius: 12px;
  padding: 18px;
}

.rp-dropzone {
  border: 1.5px dashed #c9b8e8;
  border-radius: 12px;
  background: #faf8ff;
  padding: 34px 18px;
  text-align: center;
  cursor: pointer;
  transition: border-color 0.2s, background 0.2s;

  &:hover,
  &.dragging {
    border-color: #9d48ff;
    background: #f5efff;
  }
}

.rp-dropzone-icon {
  width: 42px;
  height: 42px;
  line-height: 40px;
  margin: 0 auto 8px;
  border-radius: 50%;
  background: #efe6ff;
  color: #7a3fd4;
  font-size: 24px;
  font-weight: 300;
}

.rp-dropzone-title {
  font-size: 14px;
  font-weight: 600;
  color: #3d3550;
}

.rp-dropzone-hint {
  margin-top: 6px;
  color: #8a8498;
  font-size: 12px;
}

.rp-file-list {
  margin-top: 12px;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.rp-file-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 7px 10px;
  border: 1px solid #eeeaf6;
  border-radius: 8px;
}

.rp-file-main {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.rp-file-name {
  font-size: 13px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.rp-file-size {
  flex-shrink: 0;
  color: #8a8498;
  font-size: 11px;
}

.rp-creation-actions {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
  margin-top: 16px;
}

.rp-polling {
  text-align: center;
  padding: 40px 18px;
}

.rp-polling-icon {
  font-size: 34px;
  color: #9d48ff;
}

.rp-polling h3 {
  margin: 10px 0 6px;
  font-size: 16px;
}

.rp-polling-text {
  margin: 0;
  color: #4d475a;
  font-size: 13px;
}

.rp-polling-meta {
  margin: 6px 0 0;
  color: #8a8498;
  font-size: 12px;
}

.rp-failed {
  padding: 22px;
}

.rp-failed-hint {
  margin: 12px 0 0;
  color: #8a8498;
  font-size: 12px;
  line-height: 1.6;
}

.rp-edit-step .rp-source-tags {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  margin-bottom: 10px;
  color: #8a8498;
  font-size: 12px;
}

.rp-lore-edit {
  margin-top: 14px;
  background: #fff;
  border: 1px solid #e8e4f1;
  border-radius: 12px;
  padding: 16px 18px;
}

.rp-lore-edit-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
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
  display: inline-block;
  margin-left: 4px;
  padding: 0 7px;
  border-radius: 999px;
  background: #f3ecff;
  color: #6d3bd4;
  font-size: 11px;
  font-weight: 600;
}

.rp-entry-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.rp-entry {
  border: 1px solid #eeeaf6;
  border-radius: 10px;
  padding: 12px;
  background: #fcfbff;
}

.rp-entry-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 6px;
}

.rp-entry-index {
  color: #6d3bd4;
  font-size: 12px;
  font-weight: 700;
}

.rp-entry-controls {
  display: flex;
  align-items: center;
  gap: 8px;
}

.rp-entry-row {
  display: flex;
  gap: 14px;
  flex-wrap: wrap;
}

.rp-sticky-actions {
  position: sticky;
  bottom: 0;
  padding: 10px 0 2px;
  background: linear-gradient(180deg, rgba(255, 255, 255, 0) 0%, #fff 40%);
}

@media (max-width: 720px) {
  .rp-creation {
    padding: 14px;
  }
}
</style>
