<script setup>
import { computed } from 'vue'
import Chart from 'primevue/chart'
// PrimeVue 會在畫面出現後才載入 Chart.js，先載入可避免這段期間離開畫面時找不到 canvas
import 'chart.js/auto'
import { toChartData } from '@/utils/reports'

const props = defineProps({
  /** 每日統計的 items，由舊到新。 */
  items: { type: Array, required: true },
})

const data = computed(() => toChartData(props.items))
const label = computed(
  () => `${props.items[0]?.date} 至 ${props.items.at(-1)?.date} 的每日訊息數量折線圖`,
)
const options = {
  maintainAspectRatio: false,
  animation: false,
  interaction: { mode: 'index', intersect: false },
  plugins: {
    // 資料依繪製的上下層排列，顯示時反過來，從「建立」開始
    legend: { position: 'bottom', reverse: true, labels: { usePointStyle: true, boxHeight: 8 } },
    tooltip: { usePointStyle: true, itemSort: (a, b) => b.datasetIndex - a.datasetIndex },
  },
  scales: {
    x: { grid: { display: false }, ticks: { maxRotation: 0, autoSkipPadding: 16 } },
    y: { beginAtZero: true, suggestedMax: 5, ticks: { precision: 0 } },
  },
}
</script>

<template>
  <Chart
    type="line"
    :data="data"
    :options="options"
    :canvas-props="{ role: 'img', 'aria-label': label }"
    class="chart"
  />
</template>

<style scoped>
.chart {
  position: relative;
  height: 18rem;
  margin-bottom: 1rem;
}
</style>
