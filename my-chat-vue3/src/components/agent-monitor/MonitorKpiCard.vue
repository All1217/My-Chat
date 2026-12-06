<template>
  <div class="kpi-card" :class="tone">
    <div class="kpi-label">{{ label }}</div>
    <div class="kpi-value">{{ value }}</div>
    <div v-if="sub" class="kpi-sub">{{ sub }}</div>
  </div>
</template>

<script setup lang="ts">
/** 通用/交易监测 KPI 卡。 */
defineProps<{
  label: string
  value: string | number
  sub?: string
  tone?: 'default' | 'good' | 'warn' | 'bad'
}>()
</script>

<style scoped lang="less">
.kpi-card {
  min-width: 0;
  background: #fff;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  padding: 11px 12px;
  min-height: 74px;
}
.kpi-label { color: #64748b; font-size: 11px; }
.kpi-value { margin-top: 3px; font-size: 23px; font-weight: 800; letter-spacing: -0.4px; color: #0f172a; }
.kpi-sub { margin-top: 2px; color: #94a3b8; font-size: 10px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.kpi-card.good .kpi-value { color: #166534; }
.kpi-card.warn .kpi-value { color: #b45309; }
.kpi-card.bad .kpi-value { color: #b91c1c; }
</style>
