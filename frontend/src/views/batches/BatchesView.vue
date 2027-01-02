<script setup>
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import Button from 'primevue/button'
import Column from 'primevue/column'
import DataTable from 'primevue/datatable'
import Message from 'primevue/message'
import { listBatches } from '@/api/batches'
import { useAuthStore } from '@/stores/auth'
import { errorMessage } from '@/utils/errors'
import { SENDERS } from '@/utils/roles'
import { formatDateTime } from '@/utils/time'

const PAGE_SIZE = 20
const MAX_PAGE = 1_000_001

const auth = useAuthStore()
const route = useRoute()
const router = useRouter()

// 以網址為準，網址的頁碼從 1 開始
const page = ref(1)
const result = ref({ items: [], totalItems: 0 })
const loading = ref(false)
const loadError = ref(null)
const canSend = computed(() => SENDERS.includes(auth.role))

let latestRequest = 0

watch(
  () => route.query.page,
  (value) => {
    // 離開畫面時網址也會改變，不需要再讀取
    if (route.name !== 'batches') return
    const number = /^\d{1,7}$/.test(value) ? Number(value) : 1
    page.value = number >= 1 && number <= MAX_PAGE ? number : 1
    load()
  },
  { immediate: true },
)

const toQuery = (number) => (number > 1 ? { page: String(number) } : {})

async function load() {
  const current = ++latestRequest
  loading.value = true
  loadError.value = null
  try {
    const loaded = await listBatches({ page: page.value - 1, size: PAGE_SIZE })
    // 較晚回來的舊回應不可覆蓋新結果
    if (current !== latestRequest) return
    const lastPage = Math.max(1, Math.ceil(loaded.totalItems / PAGE_SIZE))
    if (page.value > lastPage && route.name === 'batches') {
      // 改變網址後會再讀取一次，期間維持讀取中，不顯示成沒有資料
      router.replace({ query: toQuery(lastPage) })
      return
    }
    result.value = loaded
  } catch (error) {
    if (current !== latestRequest) return
    loadError.value = errorMessage(error)
  }
  loading.value = false
}
</script>

<template>
  <div class="heading">
    <h1>批次紀錄</h1>
    <Button
      v-if="canSend"
      label="新增批次"
      icon="pi pi-plus"
      @click="router.push('/batches/new')"
    />
  </div>

  <div v-if="loadError" class="failure">
    <Message severity="error">{{ loadError }}</Message>
    <Button label="重新讀取" icon="pi pi-refresh" severity="secondary" @click="load" />
  </div>
  <DataTable
    v-else
    :value="result.items"
    :loading="loading"
    :rows="PAGE_SIZE"
    :first="(page - 1) * PAGE_SIZE"
    :total-records="result.totalItems"
    data-key="id"
    lazy
    paginator
    :always-show-paginator="false"
    @page="router.push({ query: toQuery($event.page + 1) })"
  >
    <template #empty>{{ loading ? '載入中…' : '沒有批次' }}</template>
    <Column header="編號" class="compact" field="id" />
    <Column header="名稱">
      <template #body="{ data }">
        <RouterLink :to="`/batches/${data.id}`" class="name">{{ data.name }}</RouterLink>
      </template>
    </Column>
    <Column header="收件人數" class="compact">
      <template #body="{ data }">{{ data.totalCount.toLocaleString('en-US') }}</template>
    </Column>
    <Column header="預約時間" class="compact">
      <template #body="{ data }">
        {{ data.scheduledAt ? formatDateTime(data.scheduledAt) : '—' }}
      </template>
    </Column>
    <Column header="建立時間" class="compact">
      <template #body="{ data }">{{ formatDateTime(data.createdAt) }}</template>
    </Column>
    <Column header="取消時間" class="compact">
      <template #body="{ data }">
        {{ data.cancelledAt ? formatDateTime(data.cancelledAt) : '—' }}
      </template>
    </Column>
  </DataTable>
</template>

<style scoped>
.heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

/* 名稱很長時只有名稱換行，其他欄位不可被擠壓 */
:deep(.compact) {
  white-space: nowrap;
}

.name {
  overflow-wrap: anywhere;
}

.failure {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 1rem;
}
</style>
