<template>
  <div class="dip-sched">
    <div class="sched-row">
      <div class="sched-meta">
        <strong>自选股低点分析</strong>
        <p>{{ cronHintLine(DEFAULT_CRONS.analysis, form.analysisCron) }}</p>
      </div>
      <div class="sched-ops">
        <el-button size="small" :loading="saving" @click="onSave">保存</el-button>
        <el-button size="small" :loading="running" @click="onRun">
          执行一次
        </el-button>
        <el-switch v-model="form.analysisEnabled" />
      </div>
    </div>
    <el-input
      v-model="form.analysisCron"
      class="cron-input"
      placeholder="0 0 9 * * MON-FRI"
    />
    <template v-if="showEmail">
      <p class="hint email-hint">提醒邮件收件人</p>
      <el-input
        v-model="form.evaluatorEmail"
        class="cron-input"
        placeholder="name@example.com"
      />
    </template>
    <p v-else class="hint note">收件人沿用统一通知收件人。</p>
    <p class="hint note">
      四层条件满足 3 层（75%）才发邮件；数据不足或当日无新 K 线不触发，不调用大模型。
    </p>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { paperTradeApi } from '@/apps/paper-trade/api'
import { cronHintLine, DEFAULT_CRONS } from '@/apps/paper-trade/utils/cronZh'

const props = withDefaults(
  defineProps<{
    /** 是否在面板内编辑收件人；账户设置页复用已有收件人输入框。 */
    showEmail?: boolean
  }>(),
  { showEmail: true },
)

const emit = defineEmits<{
  (e: 'done'): void
}>()

const form = reactive({
  analysisEnabled: true,
  analysisCron: DEFAULT_CRONS.analysis,
  evaluatorEmail: '',
})
const saving = ref(false)
const running = ref(false)

/** 读取定时配置并回填低点分析字段。 */
async function load() {
  try {
    const sch = await paperTradeApi.getSchedule()
    form.analysisEnabled = sch.analysisEnabled !== false
    form.analysisCron = sch.analysisCron || DEFAULT_CRONS.analysis
    form.evaluatorEmail = sch.evaluatorEmail || ''
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : '读取定时配置失败')
  }
}

/** 保存低点分析开关、cron 和可选收件人。 */
async function onSave() {
  saving.value = true
  try {
    const payload: Record<string, unknown> = {
      analysisEnabled: form.analysisEnabled,
      analysisCron: form.analysisCron.trim(),
    }
    if (props.showEmail) {
      payload.evaluatorEmail = form.evaluatorEmail.trim()
    }
    await paperTradeApi.saveSchedule(payload)
    ElMessage.success('低点分析定时已保存')
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : '保存失败')
  } finally {
    saving.value = false
  }
}

/** 手动执行一次并轮询到终态。 */
async function onRun() {
  running.value = true
  try {
    const submit = await paperTradeApi.dipRun()
    for (let i = 0; i < 60; i++) {
      const run = await paperTradeApi.dipRunDetail(submit.runId)
      if (run.status === 'SUCCEEDED') {
        ElMessage.success('低点分析完成')
        emit('done')
        return
      }
      if (run.status === 'FAILED') {
        throw new Error(run.errorMessage || '低点分析失败')
      }
      await new Promise((resolve) => window.setTimeout(resolve, 1500))
    }
    throw new Error('低点分析仍在执行，请稍后刷新结果')
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : '低点分析执行失败')
  } finally {
    running.value = false
  }
}

onMounted(load)
</script>

<style scoped lang="less">
.dip-sched {
  .sched-row {
    display: flex;
    justify-content: space-between;
    align-items: center;
    gap: 12px;
    margin-bottom: 6px;

    .sched-meta {
      min-width: 0;

      strong {
        font-size: 13px;
        color: #14532d;
      }

      p {
        margin: 2px 0 0;
        font-size: 12px;
        color: #94a3b8;
      }
    }
  }

  .sched-ops {
    display: flex;
    align-items: center;
    gap: 8px;
    flex-shrink: 0;
  }

  .cron-input {
    margin-bottom: 12px;
  }

  .hint {
    font-size: 12px;
    color: #94a3b8;
  }

  .note {
    margin: -6px 0 12px;
  }
}
</style>
