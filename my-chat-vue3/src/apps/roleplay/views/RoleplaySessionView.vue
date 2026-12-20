<template>
  <div class="rp-session">
    <header class="rp-session-head">
      <div class="rp-session-head-left">
        <button type="button" class="rp-head-avatar" title="查看角色卡片" @click="back">
          <img v-if="detail?.card.avatarUrl" :src="detail.card.avatarUrl" alt="角色头像" />
          <span v-else>{{ detail?.card.name?.slice(0, 1) || '角' }}</span>
        </button>
        <div class="rp-session-head-main">
          <div v-if="editingTitle" class="rp-title-edit">
            <el-input
              v-model="titleDraft"
              size="small"
              maxlength="100"
              show-word-limit
              placeholder="输入会话标题"
              @keyup.enter="saveTitle"
              @keyup.esc="cancelEditTitle"
            />
            <el-button size="small" type="primary" :loading="savingTitle" @click="saveTitle">
              保存
            </el-button>
            <el-button size="small" @click="cancelEditTitle">取消</el-button>
          </div>
          <template v-else>
            <div class="rp-session-title-row">
              <span
                class="rp-session-title"
                title="点击修改会话标题"
                @click="startEditTitle"
              >
                {{ detail?.session.title || '角色会话' }}
              </span>
              <el-button text size="small" class="rp-title-edit-btn" @click="startEditTitle">
                编辑
              </el-button>
            </div>
          </template>
          <div class="rp-session-sub">
            {{ detail?.session.characterName }} · {{ detail?.session.turnCount || 0 }} 轮
            <el-tag size="small" effect="plain" :type="isCompanion ? 'success' : 'primary'" class="rp-mode-tag">
              {{ isCompanion ? '自由陪伴' : '剧情演绎' }}
            </el-tag>
          </div>
        </div>
      </div>
      <div class="rp-session-head-right">
        <el-button text @click="toggleAside">{{ asideHidden ? '显示背景' : '隐藏背景' }}</el-button>
        <template v-if="!isLocked">
          <el-button
            text
            :disabled="isLocked"
            @click="openArcDialog"
          >
            篇章：{{ arcLabel(sessionArc?.storyArc) }}
          </el-button>
          <el-button text @click="openKnowledgeDialog">
            知识库{{ effectiveKbNames.length ? `（${effectiveKbNames.length}）` : '' }}
          </el-button>
          <el-button :disabled="isStreaming" @click="endSession" :loading="ending">结束并评估</el-button>
        </template>
        <el-button v-else type="primary" size="small" :loading="startingNew" @click="newConversation">
          新开对话
        </el-button>
      </div>
    </header>

    <div v-if="citations.length" class="rp-citations">
      <div class="rp-citations-head" @click="citationsExpanded = !citationsExpanded">
        <span class="rp-citations-title">参考设定（{{ citations.length }}）</span>
        <span class="rp-citations-toggle">{{ citationsExpanded ? '收起' : '展开摘录' }}</span>
      </div>
      <div v-if="citationsExpanded" class="rp-citations-body">
        <div v-for="(item, index) in citations" :key="index" class="rp-citation">
          <div class="rp-citation-meta">
            <span class="rp-citation-file">{{ item.filename || '知识片段' }}</span>
            <span v-if="item.score != null"> · {{ Number(item.score).toFixed(2) }}</span>
            <span v-if="item.rank != null"> · #{{ item.rank }}</span>
          </div>
          <div class="rp-citation-text">{{ item.text || item.summary || '（无摘录）' }}</div>
        </div>
      </div>
    </div>

    <div class="rp-session-body" :class="{ 'aside-hidden': asideHidden }">
      <aside class="rp-aside">
        <div class="rp-aside-name">{{ detail?.card.name }}</div>
        <p class="rp-aside-tagline">{{ detail?.card.tagline }}</p>
        <div class="rp-aside-block">
          <label>人设</label>
          <p>{{ detail?.card.description }}</p>
        </div>
        <div v-if="personaSummary" class="rp-aside-block">
          <label>你的人设</label>
          <p>{{ personaSummary }}</p>
        </div>
        <div v-if="isCompanion" class="rp-aside-block">
          <label>模式</label>
          <p>自由陪伴：没有固定剧情和开场白，由你先开口；角色按人设自然回应。</p>
        </div>
        <div class="rp-aside-block">
          <label>边界</label>
          <p>全年龄向；越界会以角色内方式拒绝。</p>
        </div>
      </aside>

      <section class="rp-chat">
        <div class="rp-messages">
          <div v-if="isCompanion && messages.length === 0 && !isStreaming" class="rp-companion-empty">
            <div class="rp-companion-avatar">
              <img v-if="detail?.card.avatarUrl" :src="detail.card.avatarUrl" alt="角色头像" />
              <template v-else>{{ detail?.card.name?.slice(0, 1) || '角' }}</template>
            </div>
            <h3>{{ detail?.card.name }}</h3>
            <p>{{ detail?.card.tagline || '自由陪伴模式' }}</p>
            <span>没有开场白，由你先开口。说点什么吧。</span>
          </div>
          <ChatMessageList
            v-if="!(isCompanion && messages.length === 0 && !isStreaming)"
            :messages="messages"
            :is-streaming="isStreaming"
            :streaming-content="streamingContent"
            :streaming-parts="[]"
            :actions="[]"
          >
            <template #message="{ message }">
              <RoleplayMessageBubbles
                :role="message.messageType === MessageType.USER ? 'USER' : 'ASSISTANT'"
                :text="message.text || ''"
                :avatar-url="detail?.card.avatarUrl"
                :character-name="detail?.card.name"
              />
            </template>
            <template #streaming>
              <RoleplayMessageBubbles
                role="ASSISTANT"
                :text="streamingContent"
                :avatar-url="detail?.card.avatarUrl"
                :character-name="detail?.card.name"
                streaming
              />
            </template>
          </ChatMessageList>
        </div>
        <div v-if="!isLocked" class="rp-composer">
          <textarea
            ref="composerRef"
            v-model="inputText"
            rows="2"
            :placeholder="isCompanion ? `和${detail?.card.name || '角色'}说点什么……` : '以你的身份说点什么……'"
            @keydown.enter.exact.prevent="sendCurrent"
          />
          <div class="rp-supplement">
            <div class="rp-supplement-head">
              <span class="rp-supplement-label">动作 / 背景（可选，一行一个气泡）</span>
              <el-radio-group v-model="supplementFirst" size="small">
                <el-radio-button :value="true">放在话语前</el-radio-button>
                <el-radio-button :value="false">放在话语后</el-radio-button>
              </el-radio-group>
            </div>
            <textarea
              v-model="supplementText"
              rows="1"
              placeholder="例如：我下意识退了半步，攥紧衣角"
              @keydown.enter.exact.prevent="sendCurrent"
            />
          </div>
          <div class="rp-composer-actions">
            <span class="rp-composer-hint">主输入=话语；一行一个气泡；Enter 发送，Shift+Enter 换行</span>
            <el-button v-if="isStreaming" @click="stopCurrent">停止</el-button>
            <el-button type="primary" :disabled="!canSend" @click="sendCurrent">
              发送
            </el-button>
          </div>
        </div>
        <div v-else class="rp-locked-bar">
          <div class="rp-locked-info">
            <b>{{ endTitle }}</b>
            <p>{{ endSummaryText }}</p>
          </div>
          <div class="rp-locked-actions">
            <el-button :loading="ending" @click="endSession">
              {{ detail?.session.evaluationId ? '查看复盘' : '生成复盘' }}
            </el-button>
            <el-button type="primary" :loading="startingNew" @click="newConversation">
              新开对话
            </el-button>
          </div>
        </div>
      </section>
    </div>

    <el-dialog v-model="knowledgeDialogVisible" title="本次会话的知识库" width="560px">
      <div class="rp-kb-dialog">
        <p class="rp-kb-hint">
          默认跟随角色绑定（按会话篇章 + ALL 过滤）；选择“本次会话覆盖”后仅本次会话生效，
          覆盖项同样按会话篇章 + ALL 过滤，保存为空将回退角色绑定。
        </p>
        <el-radio-group v-model="overrideMode">
          <el-radio :value="false">
            跟随角色（{{ knowledge?.character?.length || 0 }} 个；当前篇章生效 {{ effectiveKbNames.length }} 个）
          </el-radio>
          <el-radio :value="true">本次会话覆盖</el-radio>
        </el-radio-group>
        <div v-if="overrideMode" class="rp-kb-options">
          <div v-for="kb in allKnowledgeBases" :key="kb.id" class="rp-kb-option">
            <el-checkbox :model-value="isOverrideSelected(kb.id)" @change="toggleOverride(kb.id, $event)">
              {{ kb.name }}
            </el-checkbox>
            <el-tag v-if="isOverrideSelected(kb.id)" size="small">
              #{{ overrideOrder(kb.id) + 1 }}
            </el-tag>
            <template v-if="isOverrideSelected(kb.id)">
              <span class="rp-arc-label">篇章</span>
              <el-select
                :model-value="overrideArc(kb.id)"
                size="small"
                filterable
                allow-create
                default-first-option
                style="width: 150px"
                @change="setOverrideArc(kb.id, $event)"
              >
                <el-option v-for="opt in arcOptions" :key="opt" :label="arcLabel(opt)" :value="opt" />
              </el-select>
            </template>
          </div>
          <el-empty v-if="allKnowledgeBases.length === 0" description="还没有知识库" />
          <p class="rp-kb-hint">
            新增覆盖项默认取当前会话篇章（{{ arcLabel(sessionArc?.storyArc) }}）；可选 ALL 让该库在本会话任意篇章生效。
          </p>
        </div>
        <div v-else class="rp-kb-effective">
          当前生效：{{ effectiveKbNames.join('、') || '未绑定知识库' }}
        </div>
      </div>
      <template #footer>
        <el-button @click="knowledgeDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="savingKnowledge" @click="saveKnowledge">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="arcDialogVisible" title="切换会话篇章" width="500px">
      <div class="rp-kb-dialog">
        <p class="rp-kb-hint">
          当前会话篇章：<b>{{ arcLabel(sessionArc?.storyArc) }}</b>。切换只影响后续轮次，历史消息与已生成引用不重写；
          新会话默认使用角色当前篇章（{{ arcLabel(sessionArc?.characterArc) }}）。
        </p>
        <div class="rp-arc-dialog-row">
          <span class="rp-arc-label">本会话篇章</span>
          <el-select
            v-model="editingArc"
            filterable
            allow-create
            default-first-option
            placeholder="ALL 或篇章标识"
            style="width: 210px"
          >
            <el-option v-for="opt in arcOptions" :key="opt" :label="arcLabel(opt)" :value="opt" />
          </el-select>
        </div>
        <p class="rp-kb-hint">
          切换后只生效该篇章与 ALL 的知识库绑定、世界书条目；如需严格隔离历史，建议为对应篇章新开会话。
        </p>
      </div>
      <template #footer>
        <el-button @click="arcDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="savingArc" @click="saveArc">保存篇章</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { knowledgeApi } from '@/api/knowledge'
import ChatMessageList from '@/components/ChatMessageList.vue'
import { roleplayApi } from '@/apps/roleplay/api'
import RoleplayMessageBubbles from '@/apps/roleplay/components/RoleplayMessageBubbles.vue'
import { MessageType } from '@/types/AiModule/enums'
import type {
  RoleplaySessionArc,
  RoleplaySessionDetail,
  RoleplaySessionKnowledge,
} from '@/apps/roleplay/types'
import { useRoleplayStream } from '@/apps/roleplay/composables/useRoleplayStream'

const route = useRoute()
const router = useRouter()
const detail = ref<RoleplaySessionDetail | null>(null)
const composerRef = ref<HTMLTextAreaElement | null>(null)
const ending = ref(false)
const startingNew = ref(false)
const asideHidden = ref(false)
const editingTitle = ref(false)
const titleDraft = ref('')
const savingTitle = ref(false)
const citationsExpanded = ref(false)
const knowledgeDialogVisible = ref(false)
const allKnowledgeBases = ref<Array<{ id: string; name: string }>>([])
const knowledge = ref<RoleplaySessionKnowledge | null>(null)
const overrideMode = ref(false)
const overrideItems = ref<Array<{ kbId: string; arc: string }>>([])
const savingKnowledge = ref(false)
const sessionArc = ref<RoleplaySessionArc | null>(null)
const arcDialogVisible = ref(false)
const editingArc = ref('ALL')
const savingArc = ref(false)
const {
  messages, citations, inputText, supplementText, supplementFirst,
  isStreaming, streamingContent, ended, endInfo,
  load, send, stop,
} = useRoleplayStream()

const sessionId = computed(() => String(route.params.sessionId || ''))
const isCompanion = computed(() => detail.value?.session.conversationMode === 'COMPANION')
const canSend = computed(() =>
  !isStreaming.value && (!!inputText.value.trim() || !!supplementText.value.trim()),
)
const personaSummary = computed(() => {
  const persona = detail.value?.session.userPersona
  if (!persona) return ''
  const parts: string[] = []
  const head = [persona.name, persona.identity].filter(Boolean).join(' · ')
  if (head) {
    parts.push(persona.relationship ? `${head}（${persona.relationship}）` : head)
  } else if (persona.relationship) {
    parts.push(`关系：${persona.relationship}`)
  }
  if (persona.background) parts.push(persona.background)
  if (persona.appearance) parts.push(persona.appearance)
  return parts.join('\n')
})
/** 会话已结束（手动结束或角色主动结束）→ 只读历史、锁定输入 */
const isLocked = computed(() => detail.value?.session.status === 'ENDED' || ended.value)
const endedByCharacter = computed(() => detail.value?.session.endedBy === 'CHARACTER' || !!endInfo.value)
const endTitle = computed(() => {
  if (!isLocked.value) return ''
  const reason = endInfo.value?.endType || detail.value?.session.endReason
  if (reason === 'BOUNDARY_EXIT') return '对方结束了这次对话'
  return endedByCharacter.value ? '对话已结束' : '会话已结束'
})
const endSummaryText = computed(() => {
  const summary = endInfo.value?.summary || detail.value?.session.endSummary
  if (summary) return summary
  return endedByCharacter.value
    ? '对方已经离开，本次对话到此结束。你可以观看历史对话，或新开一场对话。'
    : '本次对话已结束，可查看历史或新开对话。'
})
const effectiveKbNames = computed(() =>
  (knowledge.value?.effective ?? []).map(
    item => `${item.kbName}${item.arc && item.arc !== 'ALL' ? `（${item.arc}）` : '（通用）'}`,
  ),
)

/** 篇章选项：ALL + 会话/角色篇章 + 当前绑定/生效项出现的篇章。 */
const arcOptions = computed(() => {
  const set = new Set<string>(['ALL', sessionArc.value?.storyArc || 'ALL', sessionArc.value?.characterArc || 'ALL'])
  for (const item of knowledge.value?.character ?? []) set.add(item.arc || 'ALL')
  for (const item of knowledge.value?.session ?? []) set.add(item.arc || 'ALL')
  for (const item of knowledge.value?.effective ?? []) set.add(item.arc || 'ALL')
  return Array.from(set)
})

/** 篇章展示文案。 */
function arcLabel(arc?: string) {
  return !arc || arc === 'ALL' ? '通用' : arc
}

/** 加载会话、历史、篇章与知识库生效状态。 */
async function init() {
  try {
    detail.value = await roleplayApi.getSession(sessionId.value)
    await Promise.all([load(sessionId.value), loadKnowledge(), loadArc()])
    if (isCompanion.value && !isLocked.value) {
      await nextTick()
      composerRef.value?.focus()
    }
  } catch (error) {
    ElMessage.error((error as Error).message)
  }
}

/** 加载会话篇章；失败不影响对话。 */
async function loadArc() {
  try {
    sessionArc.value = await roleplayApi.getSessionArc(sessionId.value)
  } catch {
    // 篇章加载失败时静默降级
  }
}

/** 加载可选知识库与会话知识库状态；失败不影响对话。 */
async function loadKnowledge() {
  try {
    const [kbs, state] = await Promise.all([
      knowledgeApi.list(),
      roleplayApi.getSessionKnowledge(sessionId.value),
    ])
    allKnowledgeBases.value = kbs
    knowledge.value = state
  } catch {
    // 知识库加载失败时静默降级，不阻塞角色对话
  }
}

/** 打开会话知识库覆盖弹窗，回填当前会话绑定。 */
function openKnowledgeDialog() {
  const sessionBindings = knowledge.value?.session ?? []
  overrideMode.value = sessionBindings.length > 0
  overrideItems.value = sessionBindings
    .filter(item => item.enabled)
    .sort((a, b) => a.priority - b.priority)
    .map(item => ({ kbId: item.kbId, arc: item.arc || 'ALL' }))
  knowledgeDialogVisible.value = true
}

/** 某知识库是否在会话覆盖中。 */
function isOverrideSelected(kbId: string) {
  return overrideItems.value.some(item => item.kbId === kbId)
}

/** 某知识库在覆盖列表中的序号。 */
function overrideOrder(kbId: string) {
  return overrideItems.value.findIndex(item => item.kbId === kbId)
}

/** 某知识库覆盖项的篇章（多条时取第一条）。 */
function overrideArc(kbId: string) {
  return overrideItems.value.find(item => item.kbId === kbId)?.arc || 'ALL'
}

/** 修改会话覆盖某项的篇章。 */
function setOverrideArc(kbId: string, arc: string | number | boolean) {
  const index = overrideItems.value.findIndex(item => item.kbId === kbId)
  if (index < 0) return
  const next = [...overrideItems.value]
  next[index] = { ...next[index], arc: String(arc || 'ALL') }
  overrideItems.value = next
}

/** 勾选/取消会话级知识库；新增覆盖项默认取当前会话篇章。 */
function toggleOverride(kbId: string, checked: boolean | string | number) {
  if (Boolean(checked)) {
    if (!isOverrideSelected(kbId)) {
      overrideItems.value = [
        ...overrideItems.value,
        { kbId, arc: sessionArc.value?.storyArc || 'ALL' },
      ]
    }
    return
  }
  overrideItems.value = overrideItems.value.filter(item => item.kbId !== kbId)
}

/** 保存会话级覆盖；跟随角色/清空覆盖时发送空数组回退角色绑定。 */
async function saveKnowledge() {
  savingKnowledge.value = true
  try {
    const items = overrideMode.value
      ? overrideItems.value.map((item, index) => ({
        kbId: item.kbId,
        priority: (index + 1) * 10,
        enabled: true,
        arc: item.arc || 'ALL',
      }))
      : []
    knowledge.value = await roleplayApi.replaceSessionKnowledge(sessionId.value, items)
    ElMessage.success('知识库已更新')
    knowledgeDialogVisible.value = false
  } catch (error) {
    ElMessage.error((error as Error).message)
  } finally {
    savingKnowledge.value = false
  }
}

/** 打开篇章切换弹窗。 */
function openArcDialog() {
  editingArc.value = sessionArc.value?.storyArc || 'ALL'
  arcDialogVisible.value = true
}

/** 保存会话篇章；只影响后续轮次，成功后刷新生效知识库。 */
async function saveArc() {
  savingArc.value = true
  try {
    sessionArc.value = await roleplayApi.updateSessionArc(sessionId.value, editingArc.value || 'ALL')
    arcDialogVisible.value = false
    ElMessage.success('会话篇章已切换，后续轮次生效')
    await loadKnowledge()
  } catch (error) {
    ElMessage.error((error as Error).message)
  } finally {
    savingArc.value = false
  }
}

/** 发送本轮。 */
function sendMessage() {
  send(sessionId.value)
}

/** 发送（模板绑定）。 */
function sendCurrent() {
  sendMessage()
}

/** 停止生成。 */
function stopCurrent() {
  stop()
}

/** 结束会话并进入复盘。 */
async function endSession() {
  ending.value = true
  try {
    await roleplayApi.endSession(sessionId.value)
    router.push({ name: 'app-roleplay-review', params: { sessionId: sessionId.value } })
  } catch (error) {
    ElMessage.error((error as Error).message)
  } finally {
    ending.value = false
  }
}

/** 角色主动结束事件到达后刷新会话，同步 endedBy/endSummary 等持久化状态。 */
async function refreshSessionDetail() {
  try {
    detail.value = await roleplayApi.getSession(sessionId.value)
  } catch {
    // 事件已带结束摘要，刷新失败时仍保持锁定
  }
}

/** 新开对话：陪伴直接新开同模式；剧情回到角色页预填上次身份供修改。 */
async function newConversation() {
  const session = detail.value?.session
  if (!session) return
  const persona = session.userPersona
  // 陪伴模式未填人设时按原行为直接新开；填了人设（或剧情模式）回角色页预填后修改再开
  if (!isCompanion.value || persona) {
    router.push({
      name: 'app-roleplay-character',
      params: { characterId: session.characterId },
      query: {
        start: isCompanion.value ? 'COMPANION' : 'STORY',
        name: persona?.name || '',
        identity: persona?.identity || '',
        relationship: persona?.relationship || '',
        background: persona?.background || '',
        appearance: persona?.appearance || '',
      },
    })
    return
  }
  startingNew.value = true
  try {
    const created = await roleplayApi.startSession(session.characterId, {
      conversationMode: 'COMPANION',
    })
    router.replace({ name: 'app-roleplay-session', params: { sessionId: created.session.id } })
  } catch (error) {
    ElMessage.error((error as Error).message)
  } finally {
    startingNew.value = false
  }
}

watch(ended, async (value) => {
  if (value) {
    await refreshSessionDetail()
  }
})

// 同一路由组件切换到新会话（如新开对话）时重新加载，避免复用旧会话状态
watch(sessionId, async (id) => {
  if (!id) return
  ended.value = false
  endInfo.value = null
  detail.value = null
  messages.value = []
  editingTitle.value = false
  titleDraft.value = ''
  asideHidden.value = false
  await init()
})

/** 返回角色详情。 */
function back() {
  const characterId = detail.value?.session.characterId
  if (characterId) {
    router.push({ name: 'app-roleplay-character', params: { characterId } })
  } else {
    router.push({ name: 'app-roleplay-library' })
  }
}

/** 显示/隐藏左侧背景描述面板。 */
function toggleAside() {
  asideHidden.value = !asideHidden.value
}

/** 进入会话标题编辑态。 */
function startEditTitle() {
  if (!detail.value) return
  titleDraft.value = detail.value.session.title || ''
  editingTitle.value = true
}

/** 取消标题编辑。 */
function cancelEditTitle() {
  editingTitle.value = false
  titleDraft.value = ''
}

/** 保存会话标题：去首尾空白后提交，成功更新头部与后端。 */
async function saveTitle() {
  const title = titleDraft.value.trim()
  if (!title) {
    ElMessage.warning('会话标题不能为空')
    return
  }
  if (title === detail.value?.session.title) {
    cancelEditTitle()
    return
  }
  savingTitle.value = true
  try {
    const updated = await roleplayApi.updateSessionTitle(sessionId.value, title)
    if (detail.value) {
      detail.value.session.title = updated.title
    }
    editingTitle.value = false
    ElMessage.success('会话标题已更新')
  } catch (error) {
    ElMessage.error((error as Error).message)
  } finally {
    savingTitle.value = false
  }
}

onMounted(init)
</script>

<style scoped lang="less">
.rp-session {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
  overflow: hidden;
}

.rp-session-head {
  flex-shrink: 0;
  height: 60px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 18px;
  background: #fff;
  border-bottom: 1px solid #e8e4f1;
}

.rp-session-head-left {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.rp-head-avatar {
  flex-shrink: 0;
  width: 40px;
  height: 40px;
  padding: 0;
  overflow: hidden;
  display: flex;
  align-items: center;
  justify-content: center;
  background: linear-gradient(135deg, #9d48ff, #6f8cff);
  border: 1px solid #e6dcf7;
  border-radius: 50%;
  color: #fff;
  font-size: 16px;
  font-weight: 700;
  cursor: pointer;

  img {
    width: 100%;
    height: 100%;
    object-fit: cover;
    display: block;
  }

  &:hover {
    border-color: #9d48ff;
  }
}

.rp-session-head-main {
  min-width: 0;
}

.rp-session-title-row {
  display: flex;
  align-items: center;
  gap: 4px;
  min-width: 0;
}

.rp-session-title {
  max-width: 360px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-weight: 700;
  font-size: 15px;
  cursor: pointer;

  &:hover {
    color: #6d3bd4;
  }
}

.rp-title-edit-btn {
  height: 20px;
  padding: 0 4px;
}

.rp-title-edit {
  display: flex;
  align-items: center;
  gap: 6px;

  :deep(.el-input) {
    width: 240px;
  }
}

.rp-session-head-right {
  display: flex;
  flex-shrink: 0;
  align-items: center;
  gap: 4px;

  :deep(.el-button + .el-button) {
    margin-left: 0;
  }
}

.rp-session-sub {
  color: #8a8498;
  font-size: 11px;
  margin-top: 2px;
}

.rp-session-body {
  flex: 1;
  min-height: 0;
  display: flex;
  gap: 0;
  background: #f6f4fb;
}

.rp-aside {
  flex: 0 0 33.333%;
  width: 33.333%;
  box-sizing: border-box;
  min-width: 0;
  padding: 16px;
  overflow: auto;
  background: #fbfaff;
  border-right: 1px solid #e8e4f1;
}

.rp-session-body.aside-hidden .rp-aside {
  display: none;
}

.rp-aside-name {
  font-weight: 700;
  font-size: 16px;
}

.rp-aside-tagline {
  margin: 4px 0 14px;
  color: #8a8498;
  font-size: 12px;
}

.rp-aside-block {
  margin-bottom: 14px;

  label {
    display: block;
    color: #8a8498;
    font-size: 11px;
    margin-bottom: 4px;
  }

  p {
    margin: 0;
    font-size: 12px;
    line-height: 1.65;
    white-space: pre-wrap;
    color: #4d475a;
  }
}

.rp-chat {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  min-height: 0;
}

.rp-messages {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

.rp-composer {
  flex-shrink: 0;
  padding: 12px 16px 16px;
  background: #fff;
  border-top: 1px solid #e8e4f1;

  textarea {
    width: 100%;
    resize: none;
    border: 1px solid #ddd6ea;
    border-radius: 10px;
    padding: 10px 12px;
    font-size: 13px;
    line-height: 1.6;
    outline: none;
    font-family: inherit;

    &:focus {
      border-color: #9d48ff;
    }
  }
}

.rp-composer-actions {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 8px;
  margin-top: 8px;
}

.rp-composer-hint {
  margin-right: auto;
  color: #a19aad;
  font-size: 11px;
}

.rp-supplement {
  margin-top: 8px;
  padding: 8px 10px;
  background: #faf8ff;
  border: 1px solid #eee6fa;
  border-radius: 10px;

  .rp-supplement-head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 8px;
    margin-bottom: 6px;
  }

  .rp-supplement-label {
    color: #8a8498;
    font-size: 11px;
  }

  textarea {
    width: 100%;
    padding: 7px 9px;
    font-size: 12px;
    line-height: 1.6;
    background: #fff;
    border: 1px solid #e2d9f2;
    border-radius: 8px;
    resize: none;
    outline: none;
    font-family: inherit;

    &:focus {
      border-color: #9d48ff;
    }
  }
}

.rp-citations {
  flex-shrink: 0;
  background: #faf8ff;
  border-bottom: 1px solid #e8e4f1;
  padding: 6px 18px;
}

.rp-citations-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  cursor: pointer;
  font-size: 12px;
}

.rp-citations-title {
  color: #6d3bd4;
  font-weight: 700;
}

.rp-citations-toggle {
  color: #8a8498;
}

.rp-citations-body {
  max-height: 180px;
  overflow: auto;
  padding: 6px 0 4px;
}

.rp-citation {
  padding: 6px 8px;
  margin-bottom: 5px;
  background: #fff;
  border: 1px solid #e8e4f1;
  border-radius: 6px;
}

.rp-citation-meta {
  color: #8a8498;
  font-size: 11px;
}

.rp-citation-file {
  color: #4d475a;
  font-weight: 600;
}

.rp-citation-text {
  margin-top: 2px;
  color: #4d475a;
  font-size: 12px;
  line-height: 1.55;
  white-space: pre-wrap;
}

.rp-kb-dialog {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.rp-kb-hint {
  margin: 0;
  color: #8a8498;
  font-size: 12px;
  line-height: 1.6;
}

.rp-kb-options {
  display: flex;
  flex-direction: column;
  gap: 4px;
  max-height: 260px;
  overflow: auto;
  padding: 8px;
  border: 1px solid #eeeaf6;
  border-radius: 8px;
}

.rp-kb-option {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 4px 6px;
  border-radius: 6px;

  &:hover {
    background: #faf8ff;
  }
}

.rp-kb-effective {
  padding: 8px 10px;
  background: #faf8ff;
  border-radius: 8px;
  color: #4d475a;
  font-size: 12px;
}

.rp-arc-dialog-row {
  display: flex;
  align-items: center;
  gap: 10px;
  margin: 10px 0;
}

.rp-arc-label {
  color: #8a8498;
  font-size: 12px;
  white-space: nowrap;
}

@media (max-width: 860px) {
  .rp-aside {
    flex-basis: 260px;
    width: 260px;
  }
}

.rp-mode-tag {
  margin-left: 6px;
  vertical-align: middle;
}

.rp-companion-empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 6px;
  flex: 1;
  min-height: 0;
  padding: 32px 16px;
  text-align: center;
  color: #7d7590;

  h3 {
    margin: 4px 0 0;
    font-size: 18px;
    color: #3d2a6c;
  }

  p {
    margin: 0;
    font-size: 13px;
  }

  span {
    margin-top: 8px;
    font-size: 12px;
    color: #a19aad;
  }
}

.rp-companion-avatar {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 56px;
  height: 56px;
  border-radius: 50%;
  background: linear-gradient(135deg, #f0e7ff, #d9c6ff);
  color: #5b3b8c;
  font-size: 22px;
  font-weight: 700;

  img {
    width: 100%;
    height: 100%;
    object-fit: cover;
    display: block;
  }
}

.rp-locked-bar {
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  padding: 12px 16px;
  background: #faf8ff;
  border-top: 1px solid #e8e4f1;

  .rp-locked-info {
    min-width: 0;

    b {
      display: block;
      margin-bottom: 4px;
      font-size: 13px;
      color: #3d2a6c;
    }

    p {
      margin: 0;
      font-size: 12px;
      line-height: 1.5;
      color: #7d7590;
      word-break: break-all;
    }
  }

  .rp-locked-actions {
    display: flex;
    flex-shrink: 0;
    gap: 8px;
  }
}
</style>
