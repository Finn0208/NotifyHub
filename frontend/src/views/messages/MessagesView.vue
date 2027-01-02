<script setup>
import { ref, watch } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import Button from 'primevue/button'
import Column from 'primevue/column'
import DataTable from 'primevue/datatable'
import DatePicker from 'primevue/datepicker'
import InputText from 'primevue/inputtext'
import Message from 'primevue/message'
import Select from 'primevue/select'
import Tag from 'primevue/tag'
import { listMessages } from '@/api/messages'
import FormField from '@/components/FormField.vue'
import { useMessageFilterStore } from '@/stores/messageFilter'
import { toFormErrors } from '@/utils/errors'
import { MESSAGE_STATUSES } from '@/utils/messages'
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
const STATUS_OPTIONS = [
  { value: null, label: '全部狀態' },
  ...Object.entries(MESSAGE_STATUSES).map(([value, { label }]) => ({ value, label })),
]

const route = useRoute()
const router = useRouter()
const messageFilter = useMessageFilterStore()

// 號碼以外的篩選條件以網址為準，網址的頁碼從 1 開始
const filter = ref(parseQuery(route.query))
const statusInput = ref(null)
const fromInput = ref(null)
const toInput = ref(null)
const phoneInput = ref(messageFilter.phone)

const result = ref({ items: [], totalItems: 0 })
const loading = ref(false)
const errors = ref({ fields: {}, form: null })

let latestRequest = 0

watch(
  () => route.query,
  (query) => {
    // 離開畫面時網址也會改變，不需要再讀取
    if (route.name !== 'messages') return
    filter.value = parseQuery(query)
    if ('batchId' in query && !filter.value.batchId) {
      // 改變網址後才讀取，期間維持讀取中
      loading.value = true
      router.replace({ query: { ...query, batchId: undefined } })
      return
    }
    statusInput.value = filter.value.status
    fromInput.value = toPickerDate(filter.value.from)
    toInput.value = toPickerDate(filter.value.to)
    phoneInput.value = messageFilter.phone
    load()
  },
  { immediate: true },
)

/** 網址可能被手動修改，不合法的值改用預設值。 */
function parseQuery({ status, batchId, from, to, page }) {
  const pageNumber = /^\d{1,7}$/.test(page) ? Number(page) : 1
  return {
    status: typeof status === 'string' && Object.hasOwn(MESSAGE_STATUSES, status) ? status : null,
    // 最多 18 位數，不會超過後端 long 的範圍
    batchId: typeof batchId === 'string' && /^[1-9]\d{0,17}$/.test(batchId) ? batchId : null,
    from: isValidDate(from) ? from : null,
    to: isValidDate(to) ? to : null,
    page: pageNumber >= 1 && pageNumber <= MAX_PAGE ? pageNumber : 1,
  }
}

function toQuery({ status, batchId, from, to, page }) {
  return {
    ...(status && { status }),
    ...(batchId && { batchId }),
    ...(from && { from }),
    ...(to && { to }),
    ...(page > 1 && { page: String(page) }),
  }
}

async function load() {
  const current = ++latestRequest
  const { status, batchId, from, to, page } = filter.value
  errors.value = { fields: {}, form: null }
  // 只差一天時換算後兩者相等，後端不會視為錯誤，因此在這裡檢查
  if (from && to && from > to) {
    errors.value.fields.from = '開始日期不可晚於結束日期'
    loading.value = false
    return
  }
  loading.value = true
  try {
    const loaded = await listMessages({
      status,
      phone: messageFilter.phone,
      batchId,
      from: from && startOfDay(from),
      to: to && startOfNextDay(to),
      page: page - 1,
      size: PAGE_SIZE,
    })
    // 較晚回來的舊回應不可覆蓋新結果
    if (current !== latestRequest) return
    const lastPage = Math.max(1, Math.ceil(loaded.totalItems / PAGE_SIZE))
    if (page > lastPage && route.name === 'messages') {
      // 改變網址後會再讀取一次，期間維持讀取中，不顯示成沒有資料
      router.replace({ query: toQuery({ ...filter.value, page: lastPage }) })
      return
    }
    result.value = loaded
  } catch (error) {
    if (current !== latestRequest) return
    errors.value = toFormErrors(error, ['phone', 'from'])
  }
  loading.value = false
}

async function search(batchId = filter.value.batchId) {
  messageFilter.phone = phoneInput.value.trim()
  const before = route.fullPath
  await router.push({
    query: toQuery({
      status: statusInput.value,
      batchId,
      from: fromPickerDate(fromInput.value),
      to: fromPickerDate(toInput.value),
      page: 1,
    }),
  })
  // 只改變號碼時網址相同，不會觸發讀取
  if (route.name === 'messages' && route.fullPath === before) load()
}

function clear() {
  statusInput.value = null
  fromInput.value = null
  toInput.value = null
  phoneInput.value = ''
  search(null)
}

function changePage({ page }) {
  router.push({ query: toQuery({ ...filter.value, page: page + 1 }) })
}
</script>

<template>
  <h1>訊息紀錄</h1>
  <form class="filters" role="search" @submit.prevent="search()">
    <FormField id="status" label="狀態">
      <Select
        v-model="statusInput"
        label-id="status"
        :options="STATUS_OPTIONS"
        option-label="label"
        option-value="value"
        placeholder="全部狀態"
        class="status"
        @change="search()"
      />
    </FormField>
    <FormField id="phone" label="號碼" :error="errors.fields.phone">
      <InputText
        id="phone"
        v-model="phoneInput"
        maxlength="20"
        placeholder="完整號碼"
        autocomplete="off"
        :invalid="!!errors.fields.phone"
      />
    </FormField>
    <FormField id="from" label="建立日期（起）" :error="errors.fields.from">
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
    <FormField id="to" label="建立日期（迄）">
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
      <Button type="button" label="清除" severity="secondary" text @click="clear" />
    </div>
  </form>

  <div v-if="filter.batchId" class="batch">
    只顯示<RouterLink :to="`/batches/${filter.batchId}`">批次 #{{ filter.batchId }}</RouterLink
    >的訊息
    <Button
      type="button"
      label="顯示全部批次"
      icon="pi pi-times"
      severity="secondary"
      size="small"
      text
      @click="search(null)"
    />
  </div>
  <div v-if="errors.form" class="failure">
    <Message severity="error">{{ errors.form }}</Message>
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
    @page="changePage"
  >
    <template #empty>{{ loading ? '載入中…' : '沒有訊息' }}</template>
    <Column header="編號">
      <template #body="{ data }">
        <RouterLink :to="`/messages/${data.id}`">{{ data.id }}</RouterLink>
      </template>
    </Column>
    <Column header="狀態">
      <template #body="{ data }">
        <Tag
          :value="MESSAGE_STATUSES[data.status].label"
          :severity="MESSAGE_STATUSES[data.status].severity"
        />
      </template>
    </Column>
    <Column header="號碼" field="phone" />
    <Column header="計費則數" field="segments" />
    <Column header="預約時間">
      <template #body="{ data }">
        {{ data.scheduledAt ? formatDateTime(data.scheduledAt) : '—' }}
      </template>
    </Column>
    <Column header="建立時間">
      <template #body="{ data }">{{ formatDateTime(data.createdAt) }}</template>
    </Column>
  </DataTable>
</template>

<style scoped>
.filters {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  gap: 0.75rem;
  margin-bottom: 1rem;
}

.status {
  width: 9rem;
}

.buttons {
  display: flex;
  gap: 0.25rem;
  /* 與欄位標籤下方的輸入框對齊 */
  padding-top: 1.75rem;
}

.batch {
  display: flex;
  align-items: center;
  gap: 0.375rem;
  margin-bottom: 0.5rem;
}

.failure {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 1rem;
}
</style>
