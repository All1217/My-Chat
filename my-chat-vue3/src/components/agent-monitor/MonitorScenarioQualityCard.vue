<template>
  <section class="quality-panel">
    <header>
      <div class="panel-head">
        <h3>场景质量卡</h3>
        <span class="panel-sub">按场景契约评估 · 覆盖率与通过率</span>
      </div>
      <div v-if="quality" class="head-summary">
        <el-tag size="small" :type="overallRateTag" effect="plain">
          总通过率 {{ quality.passRate === null ? '样本不足' : formatPct(quality.passRate) }}（n={{ quality.passRateN }}）
        </el-tag>
        <span class="head-meta">应评 {{ quality.eligible }} · 已评 {{ quality.evaluated }} · 跳过 {{ quality.skipped }} · 缺评 {{ quality.missing }} · 失败 {{ quality.evalFailed }}</span>
      </div>
    </header>

    <div v-if="!evaluation" class="empty">评估未启用：评估总开关关闭或当前后端未返回评估概览，页面仅展示运行口径。</div>
    <div v-else-if="!cards.length" class="empty">窗口内暂无成功运行或评估记录，暂无法生成场景质量卡。</div>
    <div v-else class="scenario-grid">
      <article v-for="card in cards" :key="card.scenario" class="scenario-card">
        <div class="card-head">
          <div class="scenario-name">
            <b :title="scenarioWithCode(card.scenario)">{{ scenarioLabel(card.scenario) }}</b>
            <code v-if="scenarioLabel(card.scenario) !== card.scenario">{{ card.scenario }}</code>
          </div>
          <div class="card-head-right">
            <el-tag size="small" effect="plain" :type="card.unit === 'SESSION' ? 'warning' : 'info'">
              {{ unitLabel(card.unit) }}
            </el-tag>
            <span class="rate" :class="rateTone(card)">
              {{ card.passRate === null ? `样本不足（n=${card.passRateN}）` : `通过率 ${formatPct(card.passRate)}（n=${card.passRateN}）` }}
            </span>
          </div>
        </div>

        <div class="coverage-bar" :title="barTitle(card)">
          <i
            v-for="seg in barSegments(card)"
            :key="seg.key"
            :style="{ width: `${seg.percent}%`, background: seg.color }"
          />
        </div>

        <div class="counts">
          <span class="cnt pass">PASS {{ card.pass }}</span>
          <span class="cnt warn">WARN {{ card.warn }}</span>
          <span class="cnt fail">FAIL {{ card.fail }}</span>
          <span class="cnt skipped">跳过 {{ card.skipped }}</span>
          <span class="cnt missing">缺评 {{ card.missing }}</span>
          <span v-if="card.evalFailed > 0" class="cnt eval-failed">评估失败 {{ card.evalFailed }}</span>
          <span class="cnt coverage">已评 {{ card.evaluated }} / 应评 {{ card.eligible }}</span>
        </div>

        <div v-if="card.note" class="meta note">{{ card.note }}</div>
        <div v-if="card.sampling" class="meta sampling" :title="card.sampling">采样：{{ card.sampling }}</div>
        <div v-if="card.skipReasons.length" class="reasons">
          <span class="reasons-label">未评原因：</span>
          <el-tag
            v-for="reason in card.skipReasons"
            :key="reason"
            size="small"
            type="info"
            effect="plain"
            :title="reason"
          >{{ skipReasonLabel(reason) }}</el-tag>
        </div>
      </article>
    </div>
  </section>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import type { AgentEvalOverview, AgentEvalQualityByScenario } from '@/types/agentEval'
import { formatPct } from './format'
import { scenarioLabel, scenarioWithCode } from './labels'

const props = defineProps<{
  evaluation: AgentEvalOverview | null
}>()

const quality = computed(() => props.evaluation?.quality ?? null)
const cards = computed<AgentEvalQualityByScenario[]>(() => quality.value?.byScenario ?? [])

/** 总通过率标签色。 */
const overallRateTag = computed<'success' | 'warning' | 'danger' | 'info'>(() => {
  const rate = quality.value?.passRate
  if (rate === null || rate === undefined) return 'info'
  if (rate >= 0.9) return 'success'
  if (rate >= 0.75) return 'warning'
  return 'danger'
})

/** 质量单位中文名。 */
function unitLabel(unit: string): string {
  return unit === 'SESSION' ? '会话级 SESSION' : '运行级 RUN'
}

/** 通过率色调。 */
function rateTone(card: AgentEvalQualityByScenario): string {
  if (card.passRate === null) return 'neutral'
  if (card.passRate >= 0.9) return 'good'
  if (card.passRate >= 0.75) return 'warn'
  return 'bad'
}

/** 覆盖条分段（PASS/WARN/FAIL/评估失败/跳过/缺评）。 */
function barSegments(card: AgentEvalQualityByScenario) {
  const total = Math.max(1, card.eligible)
  const raw = [
    { key: 'pass', label: 'PASS', count: card.pass, color: '#22c55e' },
    { key: 'warn', label: 'WARN', count: card.warn, color: '#f59e0b' },
    { key: 'fail', label: 'FAIL', count: card.fail, color: '#ef4444' },
    { key: 'evalFailed', label: '评估失败', count: card.evalFailed, color: '#a855f7' },
    { key: 'skipped', label: '跳过', count: card.skipped, color: '#cbd5e1' },
    { key: 'missing', label: '缺评', count: card.missing, color: '#e2e8f0' },
  ]
  return raw
    .filter((seg) => seg.count > 0)
    .map((seg) => ({ ...seg, percent: Math.max(2, Math.round((seg.count / total) * 100)) }))
}

/** 覆盖条悬浮提示。 */
function barTitle(card: AgentEvalQualityByScenario): string {
  return `应评 ${card.eligible}：PASS ${card.pass} / WARN ${card.warn} / FAIL ${card.fail} / 评估失败 ${card.evalFailed} / 跳过 ${card.skipped} / 缺评 ${card.missing}`
}

/** 未评原因中文映射（未知原因保留原码）。 */
function skipReasonLabel(reason: string): string {
  const map: Record<string, string> = {
    WEEKLY_CAP: '周评估上限',
    NOT_SAMPLED: '未抽样',
    SKIPPED_BUDGET: '评估预算耗尽',
    NO_RUBRIC: '缺少 rubric',
    EVAL_DISABLED: '评估未启用',
    QUALITY_LOOP_SKIPPED: '未触发质量环',
    NO_LLM: '未配置 LLM 评估',
  }
  return map[reason] ?? reason
}
</script>

<style scoped lang="less">
.quality-panel {
  background: #fff;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  overflow: hidden;
  height: 100%;
}
.quality-panel > header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
  padding: 8px 12px;
  border-bottom: 1px solid #f1f5f9;
}
.panel-head { display: flex; align-items: baseline; gap: 8px; min-width: 0; }
.panel-head h3 { margin: 0; font-size: 13px; color: #0f172a; }
.panel-sub { color: #94a3b8; font-size: 10px; }
.head-summary { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.head-meta { color: #64748b; font-size: 10px; }
.scenario-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 8px; padding: 10px 12px 12px; }
.scenario-card {
  min-width: 0;
  border: 1px solid #e2e8f0;
  border-radius: 7px;
  padding: 8px 9px;
  background: #fcfdff;
  display: flex;
  flex-direction: column;
  gap: 5px;
}
.card-head { display: flex; align-items: center; justify-content: space-between; gap: 6px; flex-wrap: wrap; }
.scenario-name { display: flex; align-items: baseline; gap: 5px; min-width: 0; }
.scenario-name b { font-size: 12px; color: #1e293b; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.scenario-name code { font-size: 9px; color: #94a3b8; background: #f1f5f9; padding: 0 4px; border-radius: 3px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; max-width: 140px; }
.card-head-right { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; justify-content: flex-end; }
.rate { font-size: 11px; font-weight: 700; white-space: nowrap; }
.rate.good { color: #15803d; }
.rate.warn { color: #b45309; }
.rate.bad { color: #b91c1c; }
.rate.neutral { color: #64748b; font-weight: 500; }
.coverage-bar { display: flex; height: 6px; border-radius: 4px; overflow: hidden; background: #f1f5f9; }
.coverage-bar i { display: block; height: 100%; }
.counts { display: flex; flex-wrap: wrap; gap: 2px 8px; font-size: 10px; line-height: 1.5; }
.cnt { color: #64748b; white-space: nowrap; }
.cnt.pass { color: #15803d; }
.cnt.warn { color: #b45309; }
.cnt.fail { color: #b91c1c; }
.cnt.skipped { color: #64748b; }
.cnt.missing { color: #94a3b8; }
.cnt.eval-failed { color: #7e22ce; }
.cnt.coverage { margin-left: auto; color: #475569; font-weight: 600; }
.meta { font-size: 10px; color: #64748b; line-height: 1.5; overflow-wrap: anywhere; }
.meta.note { color: #475569; }
.meta.sampling { color: #94a3b8; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.reasons { display: flex; align-items: center; flex-wrap: wrap; gap: 4px; }
.reasons-label { color: #94a3b8; font-size: 10px; }
.reasons :deep(.el-tag) { height: 18px; line-height: 16px; padding: 0 5px; font-size: 10px; }
.empty { padding: 16px 12px; color: #94a3b8; font-size: 11px; }
@media (max-width: 1200px) {
  .scenario-grid { grid-template-columns: 1fr; }
}
</style>
