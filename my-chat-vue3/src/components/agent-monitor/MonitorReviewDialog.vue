<template>
  <el-dialog
    v-model="visible"
    title="人工复核"
    width="min(880px, 92vw)"
    align-center
    append-to-body
    destroy-on-close
    class="review-dialog"
  >
    <div v-loading="loading" class="dialog-body">
      <el-alert
        v-if="!loading && !current"
        type="info"
        :closable="false"
        title="评估记录不存在或已失效，请关闭后刷新队列重试。"
      />
      <template v-else-if="current">
        <div class="dialog-hint">
          机评结论不可修改；人工复核只写 human_* 字段，不覆盖机评，用于校准评估质量与改判率。提交前会再次确认。
        </div>

        <AgentQualityCard :assessments="currentList" :show-review-action="false" />

        <div class="form">
          <div class="form-row">
            <label class="form-label">人工结论 <i>*</i></label>
            <div class="form-control">
              <el-radio-group v-model="verdict">
                <el-radio-button value="PASS">通过 PASS</el-radio-button>
                <el-radio-button value="FAIL">不通过 FAIL</el-radio-button>
                <el-radio-button value="UNSURE">不确定 UNSURE</el-radio-button>
              </el-radio-group>
              <span class="form-tip">默认沿用人工结论；无人工结论时默认「通过」，请按证据判断。</span>
            </div>
          </div>
          <div class="form-row">
            <label class="form-label">备注</label>
            <div class="form-control">
              <el-input
                v-model="note"
                type="textarea"
                :rows="3"
                maxlength="500"
                show-word-limit
                placeholder="可选：说明改判理由、证据问题或后续动作（最多 500 字）"
              />
            </div>
          </div>
          <div class="form-row">
            <label class="form-label">标签</label>
            <div class="form-control">
              <el-select
                v-model="tags"
                multiple
                filterable
                allow-create
                default-first-option
                placeholder="输入后回车添加标签（可选）"
                style="width: 100%"
              >
                <el-option v-for="tag in presetTags" :key="tag" :label="tag" :value="tag" />
              </el-select>
              <span class="form-tip">标签写入 attributes.humanTags，便于后续统计误判类型。</span>
            </div>
          </div>
        </div>
      </template>
    </div>
    <template #footer>
      <el-button size="small" :disabled="submitting" @click="visible = false">取消</el-button>
      <el-button size="small" type="primary" :loading="submitting" :disabled="!current || loading" @click="handleSubmit">
        提交复核
      </el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { agentEvalApi } from '@/api/agentEval'
import type { AgentEvalAssessment, AgentEvalReviewVerdict } from '@/types/agentEval'
import AgentQualityCard from './AgentQualityCard.vue'
import { reviewVerdictLabel } from './labels'

const props = defineProps<{ assessment: AgentEvalAssessment | null }>()
const visible = defineModel<boolean>({ default: false })
const emit = defineEmits<{ (e: 'done'): void }>()

const presetTags = ['判定偏差', '证据不足', '置信偏低', '可接受', '需重跑']
const current = ref<AgentEvalAssessment | null>(null)
const verdict = ref<AgentEvalReviewVerdict>('PASS')
const note = ref('')
const tags = ref<string[]>([])
const loading = ref(false)
const submitting = ref(false)
const currentList = computed<AgentEvalAssessment[]>(() => (current.value ? [current.value] : []))

/** 从评估记录回填表单（人工结论优先，其次默认 PASS）。 */
function fillForm(item: AgentEvalAssessment) {
  const human = item.humanVerdict
  verdict.value = human === 'PASS' || human === 'FAIL' || human === 'UNSURE' ? human : 'PASS'
  note.value = item.humanNote ?? ''
  const rawTags = item.attributes?.humanTags
  tags.value = Array.isArray(rawTags) ? rawTags.map((tag) => String(tag)).filter(Boolean) : []
}

/** 打开弹窗或评估变化时加载最新记录并回填表单。 */
async function prepare() {
  if (!visible.value) return
  const target = props.assessment
  if (!target) {
    current.value = null
    return
  }
  loading.value = true
  submitting.value = false
  try {
    const latest = await agentEvalApi.assessment(target.id, true)
    current.value = latest && latest.id === target.id ? latest : target
  } catch {
    // 静默失败：退回队列/抽屉传入的快照
    current.value = target
  } finally {
    fillForm(current.value)
    loading.value = false
  }
}

/** 提交人工复核：ElMessageBox.confirm 二次确认后调用接口，成功提示并刷新。 */
async function handleSubmit() {
  if (!current.value || submitting.value || loading.value) return
  const target = current.value
  const label = `${reviewVerdictLabel(verdict.value)}（${verdict.value}）`
  try {
    await ElMessageBox.confirm(
      `确认提交人工复核结论「${label}」？提交后计入已复核与改判率，机评结论保持不变。`,
      '确认提交复核',
      { type: 'warning', confirmButtonText: '确认提交', cancelButtonText: '再检查一下' },
    )
  } catch {
    return
  }
  submitting.value = true
  try {
    await agentEvalApi.review(target.id, {
      verdict: verdict.value,
      note: note.value.trim() || undefined,
      tags: tags.value.length ? tags.value : undefined,
    })
    ElMessage.success(`人工复核已提交：${label}`)
    visible.value = false
    emit('done')
  } catch {
    // ragClient 已统一 ElMessage.error
  } finally {
    submitting.value = false
  }
}

watch([visible, () => props.assessment?.id], () => {
  void prepare()
})
</script>

<style scoped lang="less">
.review-dialog :deep(.el-dialog__body) {
  max-height: 70vh;
  overflow: auto;
  padding-top: 8px;
}
.dialog-body { min-height: 120px; display: flex; flex-direction: column; gap: 9px; }
.dialog-hint { color: #64748b; font-size: 11px; line-height: 1.6; background: #f8fafc; border: 1px solid #e2e8f0; border-radius: 6px; padding: 6px 9px; }
.form { border-top: 1px dashed #e2e8f0; padding-top: 9px; display: flex; flex-direction: column; gap: 9px; }
.form-row { display: flex; align-items: flex-start; gap: 10px; }
.form-label { flex: 0 0 68px; padding-top: 5px; color: #475569; font-size: 12px; font-weight: 600; }
.form-label i { color: #dc2626; font-style: normal; }
.form-control { flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 4px; }
.form-tip { color: #94a3b8; font-size: 10px; line-height: 1.5; }
</style>
