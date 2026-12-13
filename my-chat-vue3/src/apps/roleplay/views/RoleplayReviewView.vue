<template>
  <div v-loading="loading" class="rp-review">
    <div class="rp-review-head">
      <div>
        <h2>复盘</h2>
        <p>{{ detail?.session.title }} · {{ detail?.session.characterName }}</p>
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
        <h3>三维评分</h3>
        <div v-for="dimension in evaluation.dimensions" :key="dimension.key" class="rp-dimension">
          <div class="rp-dimension-head">
            <span>{{ dimension.name }}</span>
            <span class="rp-dimension-score">{{ dimension.score }} / 5</span>
          </div>
          <el-progress :percentage="dimension.score * 20" :show-text="false" :stroke-width="7" />
          <p class="rp-dimension-comment">{{ dimension.comment || '（无点评）' }}</p>
          <div class="rp-evidence">
            <div v-for="(evidence, index) in dimension.evidence" :key="index" class="rp-evidence-row">
              <el-tag size="small" :type="evidence.verified ? 'success' : 'info'">
                {{ evidence.verified ? '原文' : '未校验' }}
              </el-tag>
              <span class="rp-evidence-quote">“{{ evidence.quote }}”</span>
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
    </div>

    <el-empty v-else-if="!evaluation" description="还没有评估结果；结束会话后会自动生成。" />
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { roleplayApi } from '@/apps/roleplay/api'
import type {
  RoleplayEvaluation,
  RoleplayMessage,
  RoleplaySessionDetail,
} from '@/apps/roleplay/types'

const route = useRoute()
const router = useRouter()
const detail = ref<RoleplaySessionDetail | null>(null)
const evaluation = ref<RoleplayEvaluation | null>(null)
const messages = ref<RoleplayMessage[]>([])
const loading = ref(false)
const rerunning = ref(false)
let timer: number | null = null

const sessionId = computed(() => String(route.params.sessionId || ''))

/** 加载详情、消息与评估。 */
async function load() {
  loading.value = true
  try {
    const [session, rows, evalResult] = await Promise.all([
      roleplayApi.getSession(sessionId.value),
      roleplayApi.messages(sessionId.value),
      roleplayApi.evaluation(sessionId.value),
    ])
    detail.value = session
    messages.value = rows
    evaluation.value = evalResult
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
