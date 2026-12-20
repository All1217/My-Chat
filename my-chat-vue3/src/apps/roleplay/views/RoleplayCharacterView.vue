<template>
  <div v-loading="loading" class="rp-character">
    <div class="rp-character-head">
      <div class="rp-character-identity">
        <div class="rp-avatar-lg">
          <img v-if="card?.avatarUrl" :src="card.avatarUrl" alt="角色头像" />
          <template v-else>{{ card?.name?.slice(0, 1) || '角' }}</template>
        </div>
        <div>
          <h2>{{ card?.name || '角色' }}</h2>
          <p>{{ card?.tagline || card?.summary }}</p>
          <div class="rp-tags">
            <el-tag v-for="tag in card?.tags || []" :key="tag" size="small" effect="plain">{{ tag }}</el-tag>
          </div>
        </div>
      </div>
      <div class="rp-character-actions">
        <el-button @click="back">返回角色库</el-button>
        <el-button @click="edit">编辑</el-button>
        <el-button type="primary" :loading="starting" @click="openStartDialog">开始新会话</el-button>
      </div>
    </div>

    <div class="rp-character-body">
      <section class="rp-panel">
        <h3>角色卡</h3>
        <div class="rp-field">
          <label>当前篇章</label>
          <div class="rp-tags">
            <el-tag size="small" :type="currentArc === 'ALL' ? 'info' : 'primary'" effect="plain">
              {{ arcLabel(currentArc) }}
            </el-tag>
            <span class="rp-arc-hint">新会话将从当前篇章开始；编辑可改，已有会话不回溯</span>
          </div>
        </div>
        <div class="rp-field">
          <label>人设</label>
          <p>{{ card?.description }}</p>
        </div>
        <div v-if="card?.personality" class="rp-field">
          <label>性格</label>
          <p>{{ card.personality }}</p>
        </div>
        <div v-if="card?.scenario" class="rp-field">
          <label>初始场景</label>
          <p>{{ card.scenario }}</p>
        </div>
        <div class="rp-field">
          <label>开场白</label>
          <p class="rp-quote">{{ card?.firstMessage }}</p>
        </div>
        <div v-if="card?.exampleDialogue" class="rp-field">
          <label>示例对话</label>
          <pre class="rp-pre">{{ card.exampleDialogue }}</pre>
        </div>
        <div class="rp-field">
          <label>知识库</label>
          <div v-if="knowledge.length" class="rp-tags">
            <el-tag v-for="item in knowledge" :key="item.kbId" size="small" effect="plain">
              {{ item.kbName }} · {{ arcLabel(item.arc) }} · #{{ item.priority }}
            </el-tag>
          </div>
          <p v-else class="rp-kb-empty">未绑定知识库；角色只按角色卡对话。</p>
          <el-button text type="primary" size="small" @click="edit">去编辑绑定</el-button>
        </div>
        <div class="rp-field">
          <label>世界书</label>
          <div v-if="lorebook.length" class="rp-tags">
            <el-tag v-for="item in lorebook" :key="item.id" size="small" effect="plain">
              {{ item.keys.join(' / ') }} · {{ arcLabel(item.arc) }}
            </el-tag>
          </div>
          <p v-else class="rp-kb-empty">未配置世界书条目；关键词命中时才注入。</p>
          <el-button text type="primary" size="small" @click="edit">去编辑世界书</el-button>
        </div>
        <el-button v-if="!card?.builtinKey" text type="danger" @click="archive">归档角色</el-button>
      </section>

      <section class="rp-panel">
        <h3>历史会话</h3>
        <el-empty v-if="sessions.length === 0" description="还没有会话" />
        <div v-else class="rp-session-list">
          <article
            v-for="session in sessions"
            :key="session.id"
            class="rp-session-row"
            @click="openSession(session)"
          >
            <div>
              <div class="rp-session-title">{{ session.title }}</div>
              <div class="rp-session-meta">
                {{ session.conversationMode === 'COMPANION' ? '自由陪伴' : '剧情演绎' }} ·
                {{ session.turnCount }} 轮 · {{ session.status === 'ACTIVE' ? '进行中' : '已结束' }}
                <span v-if="session.endedBy === 'CHARACTER'"> · 角色主动结束</span>
                <span v-if="session.evaluationId"> · 已评估</span>
              </div>
            </div>
            <el-tag size="small" :type="session.status === 'ACTIVE' ? 'success' : 'info'">
              {{ session.status === 'ACTIVE' ? '继续' : (session.endedBy === 'CHARACTER' ? '历史' : '复盘') }}
            </el-tag>
          </article>
        </div>
      </section>
    </div>

    <section class="rp-panel rp-growth-panel">
      <div class="rp-growth-head">
        <div>
          <h3>复盘成长档案</h3>
          <p>最近 2 次成功复盘的改进建议会注入下次同模式会话（仅内部参考，不含评分/证据）；可手动清除。</p>
        </div>
      </div>
      <div class="rp-growth-columns">
        <div v-for="block in growthBlocks" :key="block.mode" class="rp-growth-block">
          <div class="rp-growth-block-head">
            <b>{{ block.label }}</b>
            <el-button
              v-if="block.entries.length"
              text
              type="danger"
              size="small"
              @click="clearGrowth(block.mode)"
            >
              清除
            </el-button>
          </div>
          <el-empty v-if="!block.entries.length" :image-size="42" description="暂无复盘建议" />
          <div v-else class="rp-growth-list">
            <article
              v-for="entry in block.entries"
              :key="entry.id"
              class="rp-growth-entry"
              @click="openReview(entry)"
            >
              <div class="rp-growth-meta">
                {{ entry.createdAt || '—' }}
                <span v-if="entry.overallComment"> · {{ entry.overallComment }}</span>
              </div>
              <ul v-if="entry.improvements?.length">
                <li v-for="(item, index) in entry.improvements" :key="index">{{ item }}</li>
              </ul>
              <p v-else class="rp-growth-none">本次复盘无改进建议</p>
            </article>
          </div>
        </div>
      </div>
    </section>

    <el-dialog v-model="startDialogVisible" title="开始新会话" width="580px" destroy-on-close>
      <div class="rp-start-dialog">
        <div class="rp-mode-cards">
          <button
            type="button"
            class="rp-mode-card"
            :class="{ active: startMode === 'STORY' }"
            @click="startMode = 'STORY'"
          >
            <b>剧情演绎</b>
            <span>按角色初始场景与开场白开场；你需要指定自己在这场戏里的身份。</span>
          </button>
          <button
            type="button"
            class="rp-mode-card"
            :class="{ active: startMode === 'COMPANION' }"
            @click="startMode = 'COMPANION'"
          >
            <b>自由陪伴</b>
            <span>无开场白，由你先开口；也可选填你的人设；角色按人设自然回应，可少量动作描写。</span>
          </button>
        </div>

        <div v-if="startMode === 'STORY' && card?.scenario" class="rp-story-scenario">
          <label>初始场景</label>
          <p>{{ card.scenario }}</p>
        </div>
        <el-alert
          v-if="startMode === 'COMPANION'"
          type="info"
          :closable="false"
          show-icon
          title="自由陪伴严格无开场白，由你先开口；可在此选填你的人设，只填部分或留空都可以。"
        />
        <el-form label-position="top" class="rp-persona-form">
          <div class="rp-persona-row">
            <el-form-item :label="startMode === 'STORY' ? '你的称呼 *' : '你的称呼（可选）'">
              <el-input v-model="personaForm.name" maxlength="40" show-word-limit placeholder="例如：小林" />
            </el-form-item>
            <el-form-item :label="startMode === 'STORY' ? '你的身份/定位 *' : '你的身份/定位（可选）'">
              <el-input v-model="personaForm.identity" maxlength="120" show-word-limit placeholder="例如：巷中被救的异世界少年" />
            </el-form-item>
          </div>
          <el-form-item label="与角色关系">
            <el-input v-model="personaForm.relationship" maxlength="120" show-word-limit placeholder="例如：刚被救下的陌生人" />
          </el-form-item>
          <el-form-item label="身份背景">
            <el-input v-model="personaForm.background" type="textarea" :rows="2" maxlength="600" show-word-limit placeholder="补充你在这场戏里的来历、处境等" />
          </el-form-item>
          <el-form-item label="外貌/补充">
            <el-input v-model="personaForm.appearance" maxlength="300" show-word-limit placeholder="可选：外貌、习惯等" />
          </el-form-item>
        </el-form>
      </div>
      <template #footer>
        <el-button @click="startDialogVisible = false">取消</el-button>
        <el-button type="primary" :disabled="!canSubmitStart" :loading="starting" @click="submitStart">
          {{ startMode === 'STORY' ? '开始剧情演绎' : '开始陪伴' }}
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { roleplayApi } from '@/apps/roleplay/api'
import type {
  RoleplayCard,
  RoleplayConversationMode,
  RoleplayGrowthArchive,
  RoleplayGrowthArchiveEntry,
  RoleplayKnowledgeBinding,
  RoleplayLorebookEntry,
  RoleplaySession,
  RoleplaySessionStartRequest,
} from '@/apps/roleplay/types'

const route = useRoute()
const router = useRouter()
const card = ref<RoleplayCard | null>(null)
const sessions = ref<RoleplaySession[]>([])
const knowledge = ref<RoleplayKnowledgeBinding[]>([])
const lorebook = ref<RoleplayLorebookEntry[]>([])
const growthArchive = ref<RoleplayGrowthArchive>({ story: [], companion: [] })
const currentArc = ref('ALL')
const loading = ref(false)
const starting = ref(false)
const startDialogVisible = ref(false)
const startMode = ref<RoleplayConversationMode>('STORY')
const personaForm = reactive({
  name: '',
  identity: '',
  relationship: '',
  background: '',
  appearance: '',
})
const canSubmitStart = computed(() =>
  startMode.value === 'COMPANION'
  || (!!personaForm.name.trim() && !!personaForm.identity.trim()),
)
const growthBlocks = computed(() => [
  { mode: 'STORY' as const, label: '剧情演绎', entries: growthArchive.value.story || [] },
  { mode: 'COMPANION' as const, label: '自由陪伴', entries: growthArchive.value.companion || [] },
])

const characterId = () => String(route.params.characterId || '')

/** 篇章展示文案。 */
function arcLabel(arc?: string) {
  return !arc || arc === 'ALL' ? '通用' : arc
}

/** 加载角色、会话、当前篇章、知识库绑定与世界书。 */
async function load() {
  loading.value = true
  try {
    const [detail, list, bindings, lore, arc, archive] = await Promise.all([
      roleplayApi.getCharacter(characterId()),
      roleplayApi.listSessions(characterId()),
      roleplayApi.getCharacterKnowledge(characterId()).catch(() => []),
      roleplayApi.listLorebook(characterId()).catch(() => []),
      roleplayApi.getCharacterArc(characterId()).catch(() => ({ currentArc: 'ALL' })),
      roleplayApi.getGrowthArchive(characterId()).catch(() => ({ story: [], companion: [] })),
    ])
    card.value = detail
    sessions.value = list
    knowledge.value = bindings.filter(item => item.enabled)
    lorebook.value = lore.filter(item => item.enabled)
    currentArc.value = arc?.currentArc || 'ALL'
    growthArchive.value = archive || { story: [], companion: [] }
  } catch (error) {
    ElMessage.error((error as Error).message)
  } finally {
    loading.value = false
  }
}

/** 清除某个模式下的复盘成长档案，不影响新的复盘继续写入。 */
async function clearGrowth(mode: RoleplayConversationMode) {
  try {
    await ElMessageBox.confirm(
      '清除后这些复盘建议不再展示，也不会注入后续会话；新的成功复盘会重新记录。',
      '清除复盘建议',
      { type: 'warning', confirmButtonText: '清除', cancelButtonText: '取消' },
    )
    await roleplayApi.clearGrowthArchive(characterId(), mode)
    growthArchive.value = await roleplayApi.getGrowthArchive(characterId())
      .catch(() => ({ story: [], companion: [] }))
    ElMessage.success('已清除')
  } catch (error) {
    if (error === 'cancel' || error === 'close') return
    ElMessage.error((error as Error)?.message || '清除失败')
  }
}

/** 打开该条档案对应会话的复盘页。 */
function openReview(entry: RoleplayGrowthArchiveEntry) {
  if (!entry.sessionId) return
  router.push({ name: 'app-roleplay-review', params: { sessionId: entry.sessionId } })
}

/** 打开开聊设置：剧情演绎需身份；自由陪伴无身份/无开场白。 */
function openStartDialog() {
  startMode.value = 'STORY'
  personaForm.name = ''
  personaForm.identity = ''
  personaForm.relationship = ''
  personaForm.background = ''
  personaForm.appearance = ''
  startDialogVisible.value = true
}

/** 提交开聊设置并创建会话。 */
async function submitStart() {
  if (!canSubmitStart.value) {
    ElMessage.warning('请填写你的称呼和身份')
    return
  }
  starting.value = true
  try {
    const persona = {
      name: personaForm.name.trim(),
      identity: personaForm.identity.trim(),
      relationship: personaForm.relationship.trim() || undefined,
      background: personaForm.background.trim() || undefined,
      appearance: personaForm.appearance.trim() || undefined,
    }
    const hasPersona = Object.values(persona).some(Boolean)
    const payload: RoleplaySessionStartRequest = startMode.value === 'STORY' || hasPersona
      ? { conversationMode: startMode.value, userPersona: persona }
      : { conversationMode: 'COMPANION' }
    const detail = await roleplayApi.startSession(characterId(), payload)
    startDialogVisible.value = false
    router.push({ name: 'app-roleplay-session', params: { sessionId: detail.session.id } })
  } catch (error) {
    ElMessage.error((error as Error).message)
  } finally {
    starting.value = false
  }
}

/** 打开会话；已结束且有评估直接进复盘。 */
function openSession(session: RoleplaySession) {
  if (session.status === 'ENDED') {
    // 角色主动结束的会话：进入只读历史页（可新开对话/手动生成复盘）
    if (session.endedBy === 'CHARACTER') {
      router.push({ name: 'app-roleplay-session', params: { sessionId: session.id } })
      return
    }
    router.push({ name: 'app-roleplay-review', params: { sessionId: session.id } })
    return
  }
  router.push({ name: 'app-roleplay-session', params: { sessionId: session.id } })
}

/** 编辑角色。 */
function edit() {
  router.push({ name: 'app-roleplay-edit', params: { characterId: characterId() } })
}

/** 返回角色库。 */
function back() {
  router.push({ name: 'app-roleplay-library' })
}

/** 归档角色。 */
async function archive() {
  try {
    await ElMessageBox.confirm('归档后角色不再出现在角色库，历史会话仍保留。', '归档角色', {
      type: 'warning',
      confirmButtonText: '归档',
      cancelButtonText: '取消',
    })
    await roleplayApi.deleteCharacter(characterId())
    ElMessage.success('已归档')
    back()
  } catch {
    // 用户取消
  }
}

/** 读取 query 字段（仅字符串）。 */
function queryText(key: string): string {
  const value = route.query[key]
  return typeof value === 'string' ? value : ''
}

/** 从已结束剧情会话「新开对话」进入时，预填上次身份并打开开聊设置。 */
function openStartFromQuery() {
  const mode = queryText('start')
  if (mode !== 'STORY' && mode !== 'COMPANION') return
  startMode.value = mode
  personaForm.name = queryText('name')
  personaForm.identity = queryText('identity')
  personaForm.relationship = queryText('relationship')
  personaForm.background = queryText('background')
  personaForm.appearance = queryText('appearance')
  startDialogVisible.value = true
}

onMounted(async () => {
  await load()
  openStartFromQuery()
})
</script>

<style scoped lang="less">
.rp-character {
  max-width: 1120px;
  margin: 0 auto;
  padding: 24px;
}

.rp-character-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 18px;
}

.rp-character-identity {
  display: flex;
  flex: 1;
  min-width: 0;
  gap: 14px;
  align-items: flex-start;

  h2 {
    margin: 0 0 4px;
    font-size: 22px;
  }

  p {
    margin: 0 0 8px;
    color: #6b6578;
    font-size: 13px;
  }
}

.rp-character-actions {
  display: flex;
  flex-shrink: 0;
  flex-wrap: nowrap;
  align-items: center;
  justify-content: flex-end;
  gap: 8px;
  white-space: nowrap;

  :deep(.el-button + .el-button) {
    margin-left: 0;
  }
}

.rp-avatar-lg {
  width: 64px;
  height: 64px;
  overflow: hidden;
  border-radius: 18px;
  display: grid;
  place-items: center;
  background: linear-gradient(135deg, #9d48ff, #6f8cff);
  color: #fff;
  font-size: 26px;
  font-weight: 700;

  img {
    width: 100%;
    height: 100%;
    object-fit: cover;
    display: block;
  }
}

.rp-character-body {
  display: grid;
  grid-template-columns: minmax(0, 1.4fr) minmax(0, 1fr);
  gap: 14px;
}

.rp-panel {
  background: #fff;
  border: 1px solid #e8e4f1;
  border-radius: 12px;
  padding: 16px;

  h3 {
    margin: 0 0 12px;
    font-size: 15px;
  }
}

.rp-field {
  margin-bottom: 12px;

  label {
    display: block;
    margin-bottom: 4px;
    color: #8a8498;
    font-size: 12px;
  }

  p {
    margin: 0;
    font-size: 13px;
    line-height: 1.7;
    white-space: pre-wrap;
  }
}

.rp-quote {
  padding: 8px 10px;
  background: #faf8ff;
  border-left: 3px solid #b79aee;
  border-radius: 4px;
}

.rp-kb-empty {
  margin: 0 0 4px !important;
  color: #a19aad !important;
  font-size: 12px !important;
}

.rp-pre {
  margin: 0;
  padding: 8px 10px;
  background: #faf8ff;
  border-radius: 6px;
  font-size: 12px;
  line-height: 1.6;
  white-space: pre-wrap;
  font-family: inherit;
}

.rp-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}

.rp-arc-hint {
  color: #a19aad;
  font-size: 12px;
  line-height: 1.8;
}

.rp-session-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.rp-session-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 10px 12px;
  border: 1px solid #eeeaf6;
  border-radius: 8px;
  cursor: pointer;

  &:hover {
    border-color: #b79aee;
  }
}

.rp-session-title {
  font-size: 13px;
  font-weight: 600;
}

.rp-session-meta {
  margin-top: 4px;
  color: #8a8498;
  font-size: 11px;
}

@media (max-width: 860px) {
  .rp-character-body {
    grid-template-columns: 1fr;
  }

  .rp-character-head {
    flex-wrap: wrap;
  }

  .rp-character-actions {
    width: 100%;
    flex-wrap: wrap;
  }
}

.rp-start-dialog {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.rp-mode-cards {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px;
}

.rp-mode-card {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 12px;
  text-align: left;
  background: #faf8ff;
  border: 1px solid #e6dcf7;
  border-radius: 10px;
  cursor: pointer;

  b {
    font-size: 14px;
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

.rp-story-scenario {
  padding: 10px 12px;
  background: #faf8ff;
  border: 1px solid #eee6fa;
  border-radius: 8px;

  label {
    display: block;
    margin-bottom: 4px;
    font-size: 12px;
    color: #8a8498;
  }

  p {
    margin: 0;
    max-height: 110px;
    overflow-y: auto;
    font-size: 13px;
    line-height: 1.6;
    color: #4b4458;
  }
}

.rp-persona-form {
  .rp-persona-row {
    display: grid;
    grid-template-columns: 1fr 1fr;
    gap: 12px;
  }

  :deep(.el-form-item) {
    margin-bottom: 12px;
  }
}

.rp-growth-panel {
  margin-top: 14px;

  h3 {
    margin-bottom: 4px;
  }
}

.rp-growth-head p {
  margin: 0 0 12px;
  color: #8a8498;
  font-size: 12px;
  line-height: 1.6;
}

.rp-growth-columns {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 14px;
}

.rp-growth-block {
  min-width: 0;
  padding: 10px 12px;
  background: #faf8ff;
  border: 1px solid #eee6fa;
  border-radius: 10px;
}

.rp-growth-block-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 8px;

  b {
    font-size: 13px;
    color: #3d2a6c;
  }
}

.rp-growth-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.rp-growth-entry {
  padding: 8px 10px;
  background: #fff;
  border: 1px solid #eeeaf6;
  border-radius: 8px;
  cursor: pointer;

  &:hover {
    border-color: #b79aee;
  }
}

.rp-growth-meta {
  margin-bottom: 4px;
  overflow: hidden;
  color: #a19aad;
  font-size: 11px;
  line-height: 1.5;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.rp-growth-entry ul {
  margin: 0;
  padding-left: 18px;
  color: #4b4458;
  font-size: 12px;
  line-height: 1.65;
}

.rp-growth-none {
  margin: 0;
  color: #a19aad;
  font-size: 12px;
}

@media (max-width: 860px) {
  .rp-growth-columns {
    grid-template-columns: 1fr;
  }
}
</style>
