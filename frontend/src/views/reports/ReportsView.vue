<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import Button from 'primevue/button'
import DatePicker from 'primevue/datepicker'
import Message from 'primevue/message'
import { downloadDailyCsv, getDailyReport, getTemplateReport } from '@/api/reports'
import DailyChart from '@/components/DailyChart.vue'
import FormField from '@/components/FormField.vue'
import SectionContent from '@/components/SectionContent.vue'
import { useSection } from '@/composables/useSection'
import { saveFile } from '@/utils/download'
import { errorMessage } from '@/utils/errors'
import { hasMessages, periodProblem, recentPeriod } from '@/utils/reports'
import { fromPickerDate, isValidDate, taipeiToday, toPickerDate } from '@/utils/time'
import StatsTable from './StatsTable.vue'

const route = useRoute()
const router = useRouter()

/** 已套用的日期，以網址為準；輸入框的日期按下查詢後才套用。 */
const period = ref(null)
const fromInput = ref(null)
const toInput = ref(null)
const problem = computed(() => periodProblem(period.value))

const daily = useSection(() => getDailyReport(period.value))
const templates = useSection(() => getTemplateReport(period.value))

const downloading = ref(false)
/** 途中可能改查其他日期，因此記下是哪段日期下載失敗：{ from, to, message }。 */
const downloadError = ref(null)
let left = false
onBeforeUnmount(() => (left = true))

watch(
  () => route.query,
  (query) => {
    // 離開畫面時網址也會改變，不需要再讀取
    if (route.name !== 'reports') return
    period.value = parseQuery(query)
    fromInput.value = toPickerDate(period.value.from)
    toInput.value = toPickerDate(period.value.to)
    load()
  },
  { immediate: true },
)

/** 網址可能被手動修改，任一個日期不合法時都改用最近 7 天。 */
function parseQuery({ from, to }) {
  return isValidDate(from) && isValidDate(to) ? { from, to } : recentPeriod(taipeiToday())
}

function load() {
  downloadError.value = null
  if (problem.value) {
    // 舊日期的結果不可留在畫面上
    daily.clear()
    templates.clear()
    return
  }
  daily.load()
  templates.load()
}

async function search() {
  const before = route.fullPath
  await router.push({
    query: { from: fromPickerDate(fromInput.value), to: fromPickerDate(toInput.value) },
  })
  // 日期沒變時網址相同，不會觸發讀取
  if (route.name === 'reports' && route.fullPath === before) load()
}

async function downloadCsv() {
  if (downloading.value) return
  const requested = period.value
  downloading.value = true
  downloadError.value = null
  try {
    const file = await downloadDailyCsv(requested)
    // 已離開畫面或登出時放棄
    if (!left) saveFile(file, `daily-report_${requested.from}_${requested.to}.csv`)
  } catch (error) {
    downloadError.value = { ...requested, message: errorMessage(error) }
  } finally {
    downloading.value = false
  }
}
</script>

<template>
  <h1>報表</h1>
  <form class="filters" role="search" @submit.prevent="search">
    <FormField id="from" label="開始日期" :error="problem">
      <DatePicker
        v-model="fromInput"
        input-id="from"
        date-format="yy-mm-dd"
        :manual-input="false"
        :invalid="!!problem"
      />
    </FormField>
    <FormField id="to" label="結束日期">
      <DatePicker
        v-model="toInput"
        input-id="to"
        date-format="yy-mm-dd"
        :manual-input="false"
        :invalid="!!problem"
      />
    </FormField>
    <div class="buttons">
      <Button type="submit" label="查詢" icon="pi pi-search" severity="secondary" />
      <Button
        type="button"
        label="下載 CSV"
        icon="pi pi-download"
        severity="secondary"
        outlined
        :loading="downloading"
        :disabled="!!problem || downloading"
        @click="downloadCsv"
      />
    </div>
  </form>
  <Message v-if="downloadError" severity="error" class="download-error">
    {{ downloadError.from }} 至 {{ downloadError.to }} 的 CSV 下載失敗，沒有產生檔案。{{
      downloadError.message
    }}
  </Message>
  <p class="note">
    以訊息的建立日期統計（台北時間）。扣點也歸在建立日期，因此預約或跨日發送的訊息，日期可能與額度明細的扣款時間不同。
  </p>

  <template v-if="!problem">
    <section>
      <h2>每日統計（{{ period.from }} 至 {{ period.to }}）</h2>
      <SectionContent v-slot="{ data }" :section="daily" @retry="daily.load()">
        <DailyChart v-if="hasMessages(data.items)" :items="data.items" />
        <p v-else class="empty">這段期間沒有建立訊息。</p>
        <StatsTable :items="data.items" header="日期" field="date" row-key="date" />
      </SectionContent>
    </section>
    <section>
      <h2>模板統計（{{ period.from }} 至 {{ period.to }}）</h2>
      <SectionContent v-slot="{ data }" :section="templates" @retry="templates.load()">
        <StatsTable
          :items="data.items"
          header="模板"
          field="templateName"
          row-key="templateId"
          empty="這段期間沒有使用任何模板。"
        />
      </SectionContent>
    </section>
  </template>
</template>

<style scoped>
.filters {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  gap: 1rem;
  margin-bottom: 1rem;
}

.buttons {
  display: flex;
  gap: 0.5rem;
  /* 與輸入框對齊，標籤高度加上間距 */
  margin-top: 1.875rem;
}

.download-error {
  margin-bottom: 1rem;
}

.note,
.empty {
  color: var(--p-text-muted-color);
}

section {
  margin-bottom: 1.5rem;
  padding: 1.25rem;
  border: 1px solid var(--p-surface-200);
  border-radius: 0.5rem;
  background: var(--p-surface-0);
}

h2 {
  margin: 0 0 1rem;
  font-size: 1.125rem;
}
</style>
