<template>
  <div ref="chartEl" class="trend-chart" />
</template>

<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import * as echarts from 'echarts'

/** 趋势图系列定义。 */
export interface TrendSeries {
  key: string
  label: string
  color: string
}

const props = defineProps<{
  points: Array<Record<string, string | number>>
  series: TrendSeries[]
  retryKey?: string
  retryLabel?: string
}>()

const chartEl = ref<HTMLElement | null>(null)
let chart: echarts.ECharts | null = null
let observer: ResizeObserver | null = null

/** 重建图表配置。 */
function render() {
  if (!chart) return
  const retryKey = props.retryKey
  const series: echarts.EChartsOption['series'] = props.series.map((item) => ({
    name: item.label,
    type: 'bar',
    stack: 'total',
    barMaxWidth: 22,
    itemStyle: { color: item.color, borderRadius: [2, 2, 0, 0] },
    data: props.points.map((point) => Number(point[item.key] ?? 0)),
  }))
  if (retryKey) {
    series.push({
      name: props.retryLabel ?? '重试',
      type: 'line',
      smooth: true,
      symbol: 'circle',
      symbolSize: 4,
      yAxisIndex: 1,
      itemStyle: { color: '#7c3aed' },
      lineStyle: { width: 1.5 },
      data: props.points.map((point) => Number(point[retryKey] ?? 0)),
    })
  }
  chart.setOption({
    animationDuration: 300,
    grid: { left: 34, right: retryKey ? 28 : 10, top: 26, bottom: 24 },
    tooltip: { trigger: 'axis' },
    legend: {
      top: 0,
      right: 0,
      itemWidth: 8,
      itemHeight: 8,
      textStyle: { color: '#64748b', fontSize: 10 },
    },
    xAxis: {
      type: 'category',
      boundaryGap: true,
      data: props.points.map((point) => String(point.date ?? '')),
      axisLine: { lineStyle: { color: '#e2e8f0' } },
      axisLabel: { color: '#94a3b8', fontSize: 9 },
      axisTick: { show: false },
    },
    yAxis: [
      {
        type: 'value',
        minInterval: 1,
        splitLine: { lineStyle: { color: '#f1f5f9' } },
        axisLabel: { color: '#94a3b8', fontSize: 9 },
      },
      {
        type: 'value',
        minInterval: 1,
        show: retryKey !== undefined,
        splitLine: { show: false },
        axisLabel: { color: '#94a3b8', fontSize: 9 },
      },
    ],
    series,
  }, true)
}

/** 初始化并监听容器变化。 */
onMounted(() => {
  if (!chartEl.value) return
  chart = echarts.init(chartEl.value)
  render()
  observer = new ResizeObserver(() => chart?.resize())
  observer.observe(chartEl.value)
})

/** 数据变化重绘。 */
watch(() => [props.points, props.series, props.retryKey], render, { deep: true })

/** 释放实例。 */
onBeforeUnmount(() => {
  observer?.disconnect()
  chart?.dispose()
  chart = null
})
</script>

<style scoped>
.trend-chart { width: 100%; height: 220px; }
</style>
