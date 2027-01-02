<script setup>
import { ref, watch } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import Button from 'primevue/button'
import Column from 'primevue/column'
import DataTable from 'primevue/datatable'
import DatePicker from 'primevue/datepicker'
import Message from 'primevue/message'
import Select from 'primevue/select'
import Tag from 'primevue/tag'
import { listQuotaTransactions } from '@/api/quota'
import FormField from '@/components/FormField.vue'
import { toFormErrors } from '@/utils/errors'
import { TRANSACTION_TYPES } from '@/utils/quota'
import {
  formatDateTime,
  fromPickerDate,
  isValidDate,
  startOfDay,
  startOfNextDay,
  toPickerDate,
} from '@/utils/time'

const PAGE_SIZE = 20
const MAX_PAGE = 1_000_001
const TYPE_OPTIONS = [
  { value: null, label: '全部類型' },
  ...Object.entries(TRANSACTION_TYPES).map(([value, { label }]) => ({ value, label })),
]

const route = useRoute()
const router = useRouter()

// 篩選條件以網址為準，網址的頁碼從 1 開始
const filter = ref(parseQuery(route.query))
const typeInput = ref(null)
const fromInput = ref(null)
const toInput = ref(null)

const result = ref({ items: [], totalItems: 0 })
const loading = ref(false)
const errors = ref({ fields: {}, form: null })
/** 加值成功後還沒讀到新的明細，讀取失敗時要說明加值已完成。 */
const toppedUp = ref(false)

let latestRequest = 0

watch(
  () => route.query,
  (query) => {
    // 離開畫面時網址也會改變，不需要再讀取
    if (route.name !== 'quota') return
    filter.value = parseQuery(query)
    resetInputs()
    load()
  },
  { immediate: true },
)

/** 讓輸入框與已套用的篩選條件一致，還沒搜尋的輸入會被清除。 */
function resetInputs() {
  typeInput.value = filter.value.type
  fromInput.value = toPickerDate(filter.value.from)
  toInput.value = toPickerDate(filter.value.to)
}

/** 網址可能被手動修改，不合法的值改用預設值。 */
function parseQuery({ type, from, to, page }) {
  const pageNumber = /^\d{1,7}$/.test(page) ? Number(page) : 1
  return {
    type: typeof type === 'string' && Object.hasOwn(TRANSACTION_TYPES, type) ? type : null,
    from: isValidDate(from) ? from : null,
    to: isValidDate(to) ? to : null,
    page: pageNumber >= 1 && pageNumber <= MAX_PAGE ? pageNumber : 1,
  }
}

function toQuery({ type, from, to, page }) {
  return {
    ...(type && { type }),
    ...(from && { from }),
    ...(to && { to }),
    ...(page > 1 && { page: String(page) }),
  }
}

async function load() {
  const current = ++latestRequest
  const { type, from, to, page } = filter.value
  // 讀取中不可把舊條件的明細當成新結果；保留總筆數，分頁才不會閃動
  result.value = { ...result.value, items: [] }
  errors.value = { fields: {}, form: null }
  // 只差一天時換算後兩者相等，後端不會視為錯誤，因此在這裡檢查
  if (from && to && from > to) {
    errors.value.fields.from = '開始日期不可晚於結束日期'
    loading.value = false
    return
  }
  loading.value = true
  try {
    const loaded = await listQuotaTransactions({
      type,
      from: from && startOfDay(from),
      to: to && startOfNextDay(to),
      page: page - 1,
      size: PAGE_SIZE,
    })
    // 較晚回來的舊回應不可覆蓋新結果
    if (current !== latestRequest) return
    const lastPage = Math.max(1, Math.ceil(loaded.totalItems / PAGE_SIZE))
    if (page > lastPage && route.name === 'quota') {
      // 改變網址後會再讀取一次，期間維持讀取中，不顯示成沒有資料
      router.replace({ query: toQuery({ ...filter.value, page: lastPage }) })
      return
    }
    result.value = loaded
    toppedUp.value = false
  } catch (error) {
    if (current !== latestRequest) return
    errors.value = toFormErrors(error, ['from'])
  }
  loading.value = false
}

/** 改變篩選條件；網址沒變時不會觸發重設與讀取，因此直接執行。 */
async function apply(newFilter) {
  const before = route.fullPath
  await router.push({ query: toQuery(newFilter) })
  if (route.name !== 'quota' || route.fullPath !== before) return
  resetInputs()
  load()
}

function search() {
  apply({
    type: typeInput.value,
    from: fromPickerDate(fromInput.value),
    to: fromPickerDate(toInput.value),
    page: 1,
  })
}

/** 清除篩選並回到第 1 頁，才看得到剛加值的明細。 */
function showTopUp() {
  // 加值前就送出的讀取不含新的明細，因此作廢
  latestRequest++
  loading.value = true
  toppedUp.value = true
  apply({ page: 1 })
}

/** 先前離開畫面的加值成功了：保留使用者目前的篩選，只重新讀取。 */
function reloadAfterTopUp() {
  toppedUp.value = true
  load()
}

defineExpose({ reload: load, showTopUp, reloadAfterTopUp })
</script>

<template>
  <div class="heading">
    <h2>異動明細</h2>
    <Button
      type="button"
      label="重新整理"
      icon="pi pi-refresh"
      severity="secondary"
      size="small"
      text
      :disabled="loading"
      @click="load"
    />
  </div>
  <form class="filters" role="search" @submit.prevent="search">
    <FormField id="type" label="類型">
      <Select
        v-model="typeInput"
        label-id="type"
        :options="TYPE_OPTIONS"
        option-label="label"
        option-value="value"
        placeholder="全部類型"
        class="type"
        @change="search"
      />
    </FormField>
    <FormField id="from" label="日期（起）" :error="errors.fields.from">
      <DatePicker
        v-model="fromInput"
        input-id="from"
        date-format="yy-mm-dd"
        placeholder="不限"
        :manual-input="false"
        show-clear
        :invalid="!!errors.fields.from"
      />
    </FormField>
    <FormField id="to" label="日期（迄）">
      <DatePicker
        v-model="toInput"
        input-id="to"
        date-format="yy-mm-dd"
        placeholder="不限"
        :manual-input="false"
        show-clear
      />
    </FormField>
    <div class="buttons">
      <Button type="submit" label="搜尋" icon="pi pi-search" severity="secondary" />
      <Button type="button" label="清除" severity="secondary" text @click="apply({ page: 1 })" />
    </div>
  </form>

  <div v-if="errors.form" class="failure">
    <Message severity="error">
      <template v-if="toppedUp">已加值，但明細讀取失敗，請勿重複加值。</template>{{ errors.form }}
    </Message>
    <Button label="重新讀取" icon="pi pi-refresh" severity="secondary" @click="load" />
  </div>
  <DataTable
    v-else-if="Object.keys(errors.fields).length === 0"
    :value="result.items"
    :loading="loading"
    :rows="PAGE_SIZE"
    :first="(filter.page - 1) * PAGE_SIZE"
    :total-records="result.totalItems"
    data-key="id"
    lazy
    paginator
    :always-show-paginator="false"
    @page="router.push({ query: toQuery({ ...filter, page: $event.page + 1 }) })"
  >
    <template #empty>{{ loading ? '載入中…' : '沒有異動明細' }}</template>
    <Column header="時間" class="compact">
      <template #body="{ data }">{{ formatDateTime(data.createdAt) }}</template>
    </Column>
    <Column header="類型" class="compact">
      <template #body="{ data }">
        <Tag
          :value="TRANSACTION_TYPES[data.type].label"
          :severity="TRANSACTION_TYPES[data.type].severity"
        />
      </template>
    </Column>
    <Column header="點數" class="compact">
      <template #body="{ data }">{{ data.points.toLocaleString('en-US') }}</template>
    </Column>
    <Column header="訊息" class="compact">
      <template #body="{ data }">
        <RouterLink v-if="data.messageId" :to="`/messages/${data.messageId}`">{{
          data.messageId
        }}</RouterLink>
        <template v-else>—</template>
      </template>
    </Column>
    <Column header="備註">
      <template #body="{ data }">
        <span class="note">{{ data.note ?? '—' }}</span>
      </template>
    </Column>
  </DataTable>
</template>

<style scoped>
.heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 1rem;
}

h2 {
  margin: 0;
  font-size: 1.125rem;
}

.filters {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  gap: 1rem;
  margin-bottom: 1rem;
}

.type {
  min-width: 9rem;
}

.buttons {
  display: flex;
  gap: 0.5rem;
  /* 與輸入框對齊，標籤高度加上間距 */
  margin-top: 1.875rem;
}

/* 備註很長時只有備註換行，其他欄位不可被擠壓 */
:deep(.compact) {
  white-space: nowrap;
}

.note {
  overflow-wrap: anywhere;
}

.failure {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 1rem;
}
</style>
