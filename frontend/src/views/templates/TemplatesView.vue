<script setup>
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import Button from 'primevue/button'
import Column from 'primevue/column'
import DataTable from 'primevue/datatable'
import InputText from 'primevue/inputtext'
import Message from 'primevue/message'
import Select from 'primevue/select'
import Tag from 'primevue/tag'
import { useConfirm } from 'primevue/useconfirm'
import { useToast } from 'primevue/usetoast'
import { activateTemplate, archiveTemplate, listTemplates } from '@/api/templates'
import { useAuthStore } from '@/stores/auth'
import { errorMessage } from '@/utils/errors'
import { SENDERS } from '@/utils/roles'
import { ARCHIVED, DRAFT, TEMPLATE_STATUSES } from '@/utils/templates'
import { formatDateTime } from '@/utils/time'
import TemplateFormDialog from './TemplateFormDialog.vue'
import TemplatePreviewDialog from './TemplatePreviewDialog.vue'

const PAGE_SIZE = 20
const MAX_PAGE = 1_000_001
const MAX_KEYWORD_LENGTH = 100
const STATUS_OPTIONS = [
  { value: null, label: '全部狀態' },
  ...Object.entries(TEMPLATE_STATUSES).map(([value, { label }]) => ({ value, label })),
]

const auth = useAuthStore()
const route = useRoute()
const router = useRouter()
const confirm = useConfirm()
const toast = useToast()

const canEdit = computed(() => SENDERS.includes(auth.role))

// 篩選條件以網址為準，網址的頁碼從 1 開始
const filter = ref(parseQuery(route.query))
const statusInput = ref(null)
const keywordInput = ref('')

const result = ref({ items: [], totalItems: 0 })
const loading = ref(false)
const loadError = ref(null)
const changingId = ref(null)
/** 開啟中的對話框：{ type: 'form' | 'preview', id }，新增時 id 為 null。 */
const dialog = ref(null)

let latestRequest = 0

watch(
  () => route.query,
  (query) => {
    // 離開畫面時網址也會改變，不需要再讀取
    if (route.name !== 'templates') return
    filter.value = parseQuery(query)
    statusInput.value = filter.value.status
    keywordInput.value = filter.value.keyword
    load()
  },
  { immediate: true },
)

/** 網址可能被手動修改，不合法的值改用預設值。 */
function parseQuery({ status, keyword, page }) {
  const pageNumber = /^\d{1,7}$/.test(page) ? Number(page) : 1
  return {
    status: typeof status === 'string' && Object.hasOwn(TEMPLATE_STATUSES, status) ? status : null,
    keyword: typeof keyword === 'string' ? keyword.trim().slice(0, MAX_KEYWORD_LENGTH) : '',
    page: pageNumber >= 1 && pageNumber <= MAX_PAGE ? pageNumber : 1,
  }
}

function toQuery({ status, keyword, page }) {
  return {
    ...(status && { status }),
    ...(keyword && { keyword }),
    ...(page > 1 && { page: String(page) }),
  }
}

async function load() {
  const current = ++latestRequest
  const { status, keyword, page } = filter.value
  loading.value = true
  loadError.value = null
  try {
    const loaded = await listTemplates({ status, keyword, page: page - 1, size: PAGE_SIZE })
    // 較晚回來的舊回應不可覆蓋新結果
    if (current !== latestRequest) return
    const lastPage = Math.max(1, Math.ceil(loaded.totalItems / PAGE_SIZE))
    if (page > lastPage && route.name === 'templates') {
      // 改變網址後會再讀取一次，期間維持讀取中，不顯示成沒有資料
      router.replace({ query: toQuery({ ...filter.value, page: lastPage }) })
      return
    }
    result.value = loaded
  } catch (error) {
    if (current !== latestRequest) return
    loadError.value = errorMessage(error)
  }
  loading.value = false
}

function search() {
  const query = toQuery({ status: statusInput.value, keyword: keywordInput.value.trim(), page: 1 })
  router.push({ query })
}

function changePage({ page }) {
  router.push({ query: toQuery({ ...filter.value, page: page + 1 }) })
}

async function changeStatus(template, action, message) {
  if (changingId.value !== null) return
  changingId.value = template.id
  try {
    await action(template.id)
    toast.add({ severity: 'success', summary: message, life: 3000 })
  } catch (error) {
    toast.add({ severity: 'error', summary: errorMessage(error), life: 5000 })
  } finally {
    changingId.value = null
  }
  // 失敗時也重新讀取，因為狀態可能已被他人改變
  await load()
}

function activate(template) {
  changeStatus(template, activateTemplate, '模板已啟用')
}

function confirmArchive(template) {
  confirm.require({
    header: '封存模板',
    message: `確定要封存「${template.name}」？封存後無法復原，也不能再用於發送。名稱仍會被占用，若要重複使用這個名稱，請先改名再封存。`,
    icon: 'pi pi-exclamation-triangle',
    defaultFocus: 'reject',
    acceptProps: { label: '封存', severity: 'danger' },
    rejectProps: { label: '取消', severity: 'secondary', outlined: true },
    accept: () => changeStatus(template, archiveTemplate, '模板已封存'),
  })
}

function onSaved() {
  const created = dialog.value.id === null
  dialog.value = null
  toast.add({ severity: 'success', summary: created ? '草稿已建立' : '模板已更新', life: 3000 })
  load()
}
</script>

<template>
  <h1>模板管理</h1>
  <div class="toolbar">
    <form class="filters" role="search" @submit.prevent="search">
      <Select
        v-model="statusInput"
        :options="STATUS_OPTIONS"
        option-label="label"
        option-value="value"
        placeholder="全部狀態"
        aria-label="狀態"
        class="status"
        @change="search"
      />
      <InputText
        id="keyword"
        v-model="keywordInput"
        :maxlength="MAX_KEYWORD_LENGTH"
        placeholder="搜尋名稱"
        aria-label="搜尋名稱"
      />
      <Button type="submit" label="搜尋" icon="pi pi-search" severity="secondary" />
    </form>
    <Button
      v-if="canEdit"
      label="新增模板"
      icon="pi pi-plus"
      @click="dialog = { type: 'form', id: null }"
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
    :first="(filter.page - 1) * PAGE_SIZE"
    :total-records="result.totalItems"
    data-key="id"
    lazy
    paginator
    :always-show-paginator="false"
    table-style="table-layout: fixed"
    @page="changePage"
  >
    <template #empty>{{ loading ? '載入中…' : '沒有模板' }}</template>
    <Column header="名稱" style="width: 22%">
      <template #body="{ data }">
        <span class="name">{{ data.name }}</span>
      </template>
    </Column>
    <Column header="內容">
      <template #body="{ data }">
        <span class="summary">{{ data.content }}</span>
      </template>
    </Column>
    <Column header="狀態" style="width: 6rem">
      <template #body="{ data }">
        <Tag
          :value="TEMPLATE_STATUSES[data.status].label"
          :severity="TEMPLATE_STATUSES[data.status].severity"
        />
      </template>
    </Column>
    <Column header="更新時間" style="width: 11rem">
      <template #body="{ data }">{{ formatDateTime(data.updatedAt) }}</template>
    </Column>
    <Column header="操作" style="width: 16rem">
      <template #body="{ data }">
        <div class="actions">
          <Button
            label="預覽"
            size="small"
            text
            @click="dialog = { type: 'preview', id: data.id }"
          />
          <template v-if="canEdit && data.status !== ARCHIVED">
            <Button
              label="修改"
              size="small"
              text
              @click="dialog = { type: 'form', id: data.id }"
            />
            <Button
              v-if="data.status === DRAFT"
              label="啟用"
              size="small"
              text
              :disabled="changingId !== null"
              @click="activate(data)"
            />
            <Button
              label="封存"
              size="small"
              text
              severity="danger"
              :disabled="changingId !== null"
              @click="confirmArchive(data)"
            />
          </template>
        </div>
      </template>
    </Column>
  </DataTable>

  <TemplateFormDialog
    v-if="dialog?.type === 'form'"
    :id="dialog.id"
    @close="dialog = null"
    @saved="onSaved"
    @outdated="load"
  />
  <TemplatePreviewDialog v-if="dialog?.type === 'preview'" :id="dialog.id" @close="dialog = null" />
</template>

<style scoped>
.toolbar,
.filters {
  display: flex;
  gap: 0.75rem;
}

.toolbar {
  justify-content: space-between;
  margin-bottom: 1rem;
}

.status {
  width: 9rem;
}

.failure {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 1rem;
}

.name {
  overflow-wrap: anywhere;
}

.summary {
  display: -webkit-box;
  overflow: hidden;
  overflow-wrap: anywhere;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
}

.actions {
  display: flex;
}
</style>
