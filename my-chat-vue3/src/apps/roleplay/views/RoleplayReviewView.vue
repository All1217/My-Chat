<template>
  <div v-loading="loading" class="rp-review">
    <div class="rp-review-head">
      <div>
        <h2>复盘</h2>
        <p>
          {{ detail?.session.title }} · {{ detail?.session.characterName }}
          <span v-if="sessionArc"> · 篇章：{{ arcLabel(sessionArc.storyArc) }}</span>
        </p>
      </div>
      <div class="rp-review-actions">
        <el-button @click="backCharacter">返回角色</el-button>
        <el-button @click="backSession">回到会话</el-button>
        <el-button type="primary" :loading="rerunning" @click="rerun">重新评估</el-button>
      </div>
    </div>

    <el-alert
      v-if="evaluation?.status === 'FAILED'"
      type="error"
      :closable="false"
      :title="evaluation.errorMessage || '评估失败'"
      class="rp-alert"
    />
    <el-alert
      v-else-if="evaluation && evaluation.status !== 'SUCCEEDED'"
      type="info"
      :closable="false"
      title="评估进行中，通常 10–30 秒；本页会自动刷新。"
      class="rp-alert"
    />

    <div v-if="evaluation && evaluation.status === 'SUCCEEDED'" class="rp-review-grid">
      <section class="rp-panel">
        <h3>总评</h3>
        <div class="rp-score">
          <span class="rp-score-num">{{ evaluation.overallScore ?? '—' }}</span>
          <span class="rp-score-unit">/ 5</span>
        </div>
        <p class="rp-overall">{{ evaluation.overallComment || '（模型未给出总评）' }}</p>
        <div v-if="evaluation.improvements.length" class="rp-improvements">
          <label>改进建议</label>
          <ul>
            <li v-for="item in evaluation.improvements" :key="item">{{ item }}</li>
          </ul>
        </div>
        <div v-if="evaluation.flags.length" class="rp-flags">
          <el-tag v-for="flag in evaluation.flags" :key="flag" size="small" type="warning">{{ flag }}</el-tag>
        </div>
      </section>

      <section class="rp-panel">
        <h3>四维评分</h3>
        <div v-for="dimension in evaluation.dimensions" :key="dimension.key" class="rp-dimension">
          <div class="rp-dimension-head">
            <span>{{ dimension.name }}</span>
            <span class="rp-dimension-score">{{ dimension.score }} / 5</span>
          </div>
          <el-progress :percentage="dimension.score * 20" :show-text="false" :stroke-width="7" />
          <p class="rp-dimension-comment">{{ dimension.comment || '（无点评）' }}</p>
          <div class="rp-evidence">
            <div v-for="(evidence, index) in dimension.evidence" :key="index" class="rp-evidence-item">
              <div class="rp-evidence-row">
                <el-tag size="small" :type="evidence.verified ? 'success' : 'info'">
                  {{ evidence.verified ? '原文' : '未校验' }}
                </el-tag>
                <span class="rp-evidence-quote">“{{ evidence.quote }}”</span>
              </div>
              <div
                v-if="evidence.filename || evidence.chunkId || evidence.knowledgeVerified != null"
                class="rp-evidence-source"
              >
                <span v-if="evidence.filename">{{ evidence.filename }}</span>
                <code v-if="evidence.chunkId">{{ evidence.chunkId }}</code>
                <el-tag v-if="evidence.knowledgeVerified === false" size="small" type="danger">
                  设定引用未校验
                </el-tag>
                <el-tag v-else-if="evidence.knowledgeVerified === true" size="small" type="success">
                  设定已校验
                </el-tag>
              </div>
            </div>
          </div>
          <el-tag v-if="!dimension.verified" size="small" type="warning">证据不足</el-tag>
        </div>
      </section>

      <section class="rp-panel rp-transcript">
        <h3>对话原文</h3>
        <div v-for="message in messages" :key="message.index" class="rp-message" :class="message.role.toLowerCase()">
          <span class="rp-message-role">{{ message.role === 'USER' ? '你' : detail?.card.name }}</span>
          <p>{{ message.text }}</p>
        </div>
      </section>

      <section class="rp-panel rp-refs">
        <h3>本会话参考设定</h3>
        <el-empty v-if="referenceItems.length === 0" description="本会话未检索/触发知识库或世界书设定" />
        <div v-else class="rp-ref-list">
          <div v-for="item in referenceItems" :key="item.ref" class="rp-ref-row">
            <div class="rp-ref-meta">
              <el-tag size="small" effect="plain">{{ item.source }}</el-tag>
              <code>{{ item.ref }}</code>
              <span v-if="item.meta">{{ item.meta }}</span>
            </div>
            <div class="rp-ref-text">{{ item.text }}</div>
          </div>
        </div>
      </section>
    </div>

      <el-empty v-else-if="!evaluation" description="还没有评估结果；可点右上角「重新评估」生成。" />
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { roleplayApi } from '@/apps/roleplay/api'
import type {
  RoleplayEvaluation,
  RoleplayEventSummary,
  RoleplayMessage,
  RoleplaySessionArc,
  RoleplaySessionDetail,
} from '@/apps/roleplay/types'

interface ReferenceItem {
  ref: string
  source: string
  text: string
  meta?: string
}

const route = useRoute()
const router = useRouter()
const detail = ref<RoleplaySessionDetail | null>(null)
const evaluation = ref<RoleplayEvaluation | null>(null)
const messages = ref<RoleplayMessage[]>([])
const events = ref<RoleplayEventSummary[]>([])
const sessionArc = ref<RoleplaySessionArc | null>(null)
const loading = ref(false)
const rerunning = ref(false)
let timer: number | null = null

const sessionId = computed(() => String(route.params.sessionId || ''))

/** 篇章展示文案。 */
function arcLabel(arc?: string) {
  return !arc || arc === 'ALL' ? '通用' : arc
}

/** 从事件账本提取本会话参考设定（知识库命中 + 世界书触发）。 */
const referenceItems = computed<ReferenceItem[]>(() => {
  const result: ReferenceItem[] = []
  for (const event of events.value) {
    const payload = (event.payload || {}) as Record<string, unknown>
    if (event.type === 'KNOWLEDGE_RETRIEVED') {
      const hits = Array.isArray(payload.hits) ? payload.hits : []
      for (const raw of hits) {
        const hit = raw as Record<string, unknown>
        const chunkId = String(hit.chunkId || '')
        if (!chunkId) continue
        const score = hit.rerankScore ?? hit.score
        result.push({
          ref: chunkId,
          source: String(hit.filename || '知识库'),
          text: String(hit.text || hit.summary || ''),
          meta: score != null ? `分数 ${Number(score).toFixed(2)}` : undefined,
        })
      }
    }
    if (event.type === 'LORE_TRIGGERED') {
      const entries = Array.isArray(payload.entries) ? payload.entries : []
      for (const raw of entries) {
        const entry = raw as Record<string, unknown>
        const id = String(entry.id || '')
        if (!id) continue
        const keys = Array.isArray(entry.keys) ? entry.keys.map(String) : []
        result.push({
          ref: `lore:${id}`,
          source: keys.length ? `世界书（${keys.join('、')}）` : '世界书',
          text: String(entry.content || ''),
        })
      }
    }
  }
  return result
})

/** 加载详情、消息、评估与事件账本。 */
async function load() {
  loading.value = true
  try {
    const [session, rows, evalResult, eventRows, arc] = await Promise.all([
      roleplayApi.getSession(sessionId.value),
      roleplayApi.messages(sessionId.value),
      roleplayApi.evaluation(sessionId.value),
      roleplayApi.events(sessionId.value).catch(() => []),
      roleplayApi.getSessionArc(sessionId.value).catch(() => null),
    ])
    detail.value = session
    messages.value = rows
    evaluation.value = evalResult
    events.value = eventRows
    sessionArc.value = arc
    schedulePoll()
  } catch (error) {
    ElMessage.error((error as Error).message)
  } finally {
    loading.value = false
  }
}

/** 未终态时 2 秒轮询一次。 */
function schedulePoll() {
  clearTimer()
  if (!evaluation.value || evaluation.value.status === 'SUCCEEDED' || evaluation.value.status === 'FAILED') {
    return
  }
  timer = window.setTimeout(async () => {
    try {
      evaluation.value = await roleplayApi.evaluation(sessionId.value)
      schedulePoll()
    } catch {
      schedulePoll()
    }
  }, 2000)
}

/** 清掉轮询。 */
function clearTimer() {
  if (timer != null) {
    window.clearTimeout(timer)
    timer = null
  }
}

/** 重新评估。 */
async function rerun() {
  rerunning.value = true
  try {
    evaluation.value = await roleplayApi.rerunEvaluation(sessionId.value)
    schedulePoll()
  } catch (error) {
    ElMessage.error((error as Error).message)
  } finally {
    rerunning.value = false
  }
}

/** 返回角色详情。 */
function backCharacter() {
  const characterId = detail.value?.session.characterId
  if (characterId) {
    router.push({ name: 'app-roleplay-character', params: { characterId } })
  } else {
    router.push({ name: 'app-roleplay-library' })
  }
}

/** 回到会话页。 */
function backSession() {
  router.push({ name: 'app-roleplay-session', params: { sessionId: sessionId.value } })
}

onMounted(load)
onUnmounted(clearTimer)
</script>

<style scoped lang="less">
.rp-review {
  max-width: 1120px;
  margin: 0 auto;
  padding: 24px;
}

.rp-review-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 16px;

  h2 {
    margin: 0 0 4px;
    font-size: 22px;
  }

  p {
    margin: 0;
    color: #8a8498;
    font-size: 13px;
  }
}

.rp-review-actions {
  display: flex;
  gap: 8px;
  flex-shrink: 0;
}

.rp-alert {
  margin-bottom: 14px;
}

.rp-review-grid {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(0, 1.2fr);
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

.rp-score {
  display: flex;
  align-items: baseline;
  gap: 4px;
}

.rp-score-num {
  font-size: 40px;
  font-weight: 800;
  color: #6d3bd4;
  line-height: 1;
}

.rp-score-unit {
  color: #8a8498;
  font-size: 13px;
}

.rp-overall {
  margin: 10px 0 0;
  font-size: 13px;
  line-height: 1.7;
  color: #4d475a;
}

.rp-improvements {
  margin-top: 14px;

  label {
    color: #8a8498;
    font-size: 12px;
  }

  ul {
    margin: 6px 0 0;
    padding-left: 18px;
    color: #4d475a;
    font-size: 12px;
    line-height: 1.7;
  }
}

.rp-flags {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
  margin-top: 12px;
}

.rp-dimension {
  margin-bottom: 16px;

  &:last-child {
    margin-bottom: 0;
  }
}

.rp-dimension-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 6px;
  font-size: 13px;
  font-weight: 600;
}

.rp-dimension-score {
  color: #6d3bd4;
}

.rp-dimension-comment {
  margin: 6px 0;
  color: #6b6578;
  font-size: 12px;
  line-height: 1.6;
}

.rp-evidence {
  display: flex;
  flex-direction: column;
  gap: 4px;
  margin-bottom: 6px;
}

.rp-evidence-row {
  display: flex;
  align-items: flex-start;
  gap: 6px;
  font-size: 12px;
  color: #4d475a;
  line-height: 1.5;
}

.rp-evidence-quote {
  flex: 1;
  padding: 4px 8px;
  background: #faf8ff;
  border-radius: 4px;
}

.rp-evidence-item {
  margin-bottom: 6px;
}

.rp-evidence-source {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  margin: 4px 0 0 44px;
  color: #6b6578;
  font-size: 11px;
}

.rp-refs {
  grid-column: 1 / -1;
}

.rp-ref-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.rp-ref-row {
  padding: 8px 10px;
  background: #faf8ff;
  border: 1px solid #eeeaf6;
  border-radius: 8px;
}

.rp-ref-meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  color: #8a8498;
  font-size: 11px;
}

.rp-ref-text {
  margin-top: 4px;
  color: #4d475a;
  font-size: 12px;
  line-height: 1.55;
  white-space: pre-wrap;
}

.rp-transcript {
  grid-column: 1 / -1;
}

.rp-message {
  display: flex;
  gap: 10px;
  padding: 8px 0;
  border-bottom: 1px dashed #eeeaf6;

  &:last-child {
    border-bottom: none;
  }

  p {
    margin: 0;
    font-size: 13px;
    line-height: 1.65;
    white-space: pre-wrap;
  }

  &.user .rp-message-role {
    color: #437dff;
  }

  &.assistant .rp-message-role {
    color: #6d3bd4;
  }
}

.rp-message-role {
  flex-shrink: 0;
  width: 56px;
  font-size: 12px;
  font-weight: 600;
}

@media (max-width: 860px) {
  .rp-review-grid {
    grid-template-columns: 1fr;
  }
}
</style>
