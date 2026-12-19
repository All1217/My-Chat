<template>
  <div v-loading="loading" class="rp-character">
    <div class="rp-character-head">
      <div class="rp-character-identity">
        <div class="rp-avatar-lg">{{ card?.name?.slice(0, 1) || '角' }}</div>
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
        <el-button type="primary" :loading="starting" @click="start">开始新会话</el-button>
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
                {{ session.turnCount }} 轮 · {{ session.status === 'ACTIVE' ? '进行中' : '已结束' }}
                <span v-if="session.evaluationId"> · 已评估</span>
              </div>
            </div>
            <el-tag size="small" :type="session.status === 'ACTIVE' ? 'success' : 'info'">
              {{ session.status === 'ACTIVE' ? '继续' : '复盘' }}
            </el-tag>
          </article>
        </div>
      </section>
    </div>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { roleplayApi } from '@/apps/roleplay/api'
import type {
  RoleplayCard,
  RoleplayKnowledgeBinding,
  RoleplayLorebookEntry,
  RoleplaySession,
} from '@/apps/roleplay/types'

const route = useRoute()
const router = useRouter()
const card = ref<RoleplayCard | null>(null)
const sessions = ref<RoleplaySession[]>([])
const knowledge = ref<RoleplayKnowledgeBinding[]>([])
const lorebook = ref<RoleplayLorebookEntry[]>([])
const currentArc = ref('ALL')
const loading = ref(false)
const starting = ref(false)

const characterId = () => String(route.params.characterId || '')

/** 篇章展示文案。 */
function arcLabel(arc?: string) {
  return !arc || arc === 'ALL' ? '通用' : arc
}

/** 加载角色、会话、当前篇章、知识库绑定与世界书。 */
async function load() {
  loading.value = true
  try {
    const [detail, list, bindings, lore, arc] = await Promise.all([
      roleplayApi.getCharacter(characterId()),
      roleplayApi.listSessions(characterId()),
      roleplayApi.getCharacterKnowledge(characterId()).catch(() => []),
      roleplayApi.listLorebook(characterId()).catch(() => []),
      roleplayApi.getCharacterArc(characterId()).catch(() => ({ currentArc: 'ALL' })),
    ])
    card.value = detail
    sessions.value = list
    knowledge.value = bindings.filter(item => item.enabled)
    lorebook.value = lore.filter(item => item.enabled)
    currentArc.value = arc?.currentArc || 'ALL'
  } catch (error) {
    ElMessage.error((error as Error).message)
  } finally {
    loading.value = false
  }
}

/** 开始新会话。 */
async function start() {
  starting.value = true
  try {
    const detail = await roleplayApi.startSession(characterId())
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

onMounted(load)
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

.rp-avatar-lg {
  width: 64px;
  height: 64px;
  border-radius: 18px;
  display: grid;
  place-items: center;
  background: linear-gradient(135deg, #9d48ff, #6f8cff);
  color: #fff;
  font-size: 26px;
  font-weight: 700;
}

.rp-character-actions {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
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
}
</style>
