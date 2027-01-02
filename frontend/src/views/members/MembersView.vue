<script setup>
import { ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import Button from 'primevue/button'
import Column from 'primevue/column'
import DataTable from 'primevue/datatable'
import Message from 'primevue/message'
import Select from 'primevue/select'
import Tag from 'primevue/tag'
import { disableMember, enableMember, listMembers } from '@/api/members'
import { useConfirmDialog } from '@/composables/useConfirmDialog'
import { isUnknownOutcome } from '@/composables/useIdempotencyKey'
import { useAuthStore } from '@/stores/auth'
import { useUnresolvedMembersStore } from '@/stores/unresolvedMembers'
import { errorMessage } from '@/utils/errors'
import { ACTIVE, MEMBER_STATUSES } from '@/utils/members'
import { ROLE_LABELS } from '@/utils/roles'
import { formatDateTime } from '@/utils/time'
import CreateMemberDialog from './CreateMemberDialog.vue'
import EditMemberDialog from './EditMemberDialog.vue'
import ResetPasswordDialog from './ResetPasswordDialog.vue'
import { useMemberToast } from './useMemberToast'

const PAGE_SIZE = 20
const MAX_PAGE = 1_000_001
const STATUS_OPTIONS = [
  { value: null, label: '全部狀態' },
  ...Object.entries(MEMBER_STATUSES).map(([value, { label }]) => ({ value, label })),
]

const auth = useAuthStore()
const route = useRoute()
const router = useRouter()
const confirm = useConfirmDialog()
const notify = useMemberToast()
const unresolvedMembers = useUnresolvedMembersStore()

// 篩選條件以網址為準，網址的頁碼從 1 開始
const filter = ref(parseQuery(route.query))
const statusInput = ref(null)

const result = ref({ items: [], totalItems: 0 })
const loading = ref(false)
const loadError = ref(null)
const changing = ref(false)
/** 開啟中的對話框：{ type: 'create' | 'edit' | 'password', member }。 */
const dialog = ref(null)

let latestRequest = 0

watch(
  () => route.query,
  (query) => {
    // 離開畫面時網址也會改變，不需要再讀取
    if (route.name !== 'members') return
    filter.value = parseQuery(query)
    statusInput.value = filter.value.status
    load()
  },
  { immediate: true },
)

// 新增送出後離開又回到這個畫面，才得知會員已存在：保留篩選與頁碼，只重新讀取
watch(() => unresolvedMembers.lateChange, load)

/** 網址可能被手動修改，不合法的值改用預設值。 */
function parseQuery({ status, page }) {
  const pageNumber = /^\d{1,7}$/.test(page) ? Number(page) : 1
  return {
    status: typeof status === 'string' && Object.hasOwn(MEMBER_STATUSES, status) ? status : null,
    page: pageNumber >= 1 && pageNumber <= MAX_PAGE ? pageNumber : 1,
  }
}

function toQuery({ status, page }) {
  return { ...(status && { status }), ...(page > 1 && { page: String(page) }) }
}

async function load() {
  const current = ++latestRequest
  const { status, page } = filter.value
  loading.value = true
  loadError.value = null
  try {
    const loaded = await listMembers({ status, page: page - 1, size: PAGE_SIZE })
    // 較晚回來的舊回應不可覆蓋新結果
    if (current !== latestRequest) return
    const lastPage = Math.max(1, Math.ceil(loaded.totalItems / PAGE_SIZE))
    if (page > lastPage && route.name === 'members') {
      // 改變網址後會再讀取一次，期間維持讀取中，不顯示成沒有資料
      router.replace({ query: toQuery({ status, page: lastPage }) })
      return
    }
    result.value = loaded
    loaded.items.forEach(auth.syncName)
  } catch (error) {
    if (current !== latestRequest) return
    loadError.value = errorMessage(error)
    // 已被降級時會回到總覽，以 toast 說明原因
    if (error.code === 'FORBIDDEN') notify('error', '無法讀取會員列表', errorMessage(error))
  }
  loading.value = false
}

/** 新的會員在最前面，因此清除篩選並回到第 1 頁。 */
async function showNewest() {
  const before = route.fullPath
  await router.push({ query: {} })
  // 網址沒變時不會觸發讀取
  if (route.name === 'members' && route.fullPath === before) load()
}

async function changeStatus(member, action, message) {
  if (changing.value) return
  changing.value = true
  try {
    await action(member.id)
    notify('success', message)
  } catch (error) {
    if (isUnknownOutcome(error)) {
      notify('warn', '沒有收到回應', '操作可能已生效，請以重新讀取後的狀態為準。')
    } else if (error.code === 'INVALID_STATE') {
      notify('error', '會員的狀態可能已被他人改變', '請以重新讀取後的狀態為準。')
    } else {
      notify('error', errorMessage(error))
    }
    // 權限不足時 client 會重新讀取角色，不必再被拒絕一次
    if (error.code === 'FORBIDDEN') return
  } finally {
    changing.value = false
  }
  if (route.name === 'members') await load()
}

function confirmDisable(member) {
  confirm.open({
    header: '停用會員',
    message: `確定要停用「${member.name}」？該會員會立即被登出，重新啟用前無法登入。`,
    acceptLabel: '停用',
    rejectLabel: '取消',
    accept: () => changeStatus(member, disableMember, '會員已停用'),
  })
}

function onCreated() {
  dialog.value = null
  showNewest()
}

function onFound() {
  dialog.value = null
  notify(
    'warn',
    '列表中已有這個 Email 的會員',
    '剛才沒有收到回應，但會員可能已建立，請確認列表的資料。若該會員無法登入，可重設密碼。',
  )
}

function onSaved() {
  dialog.value = null
  load()
}
</script>

<template>
  <h1>會員管理</h1>
  <div class="toolbar">
    <Select
      v-model="statusInput"
      :options="STATUS_OPTIONS"
      option-label="label"
      option-value="value"
      placeholder="全部狀態"
      aria-label="狀態"
      class="status"
      @change="router.push({ query: toQuery({ status: statusInput, page: 1 }) })"
    />
    <Button label="新增會員" icon="pi pi-plus" @click="dialog = { type: 'create' }" />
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
    @page="router.push({ query: toQuery({ ...filter, page: $event.page + 1 }) })"
  >
    <template #empty>{{ loading ? '載入中…' : '沒有會員' }}</template>
    <Column header="姓名" style="width: 15%">
      <template #body="{ data }">
        <span class="text">{{ data.name }}</span>
      </template>
    </Column>
    <Column header="Email">
      <template #body="{ data }">
        <span class="text">{{ data.email }}</span>
      </template>
    </Column>
    <Column header="角色" style="width: 6.5rem">
      <template #body="{ data }">{{ ROLE_LABELS[data.role] }}</template>
    </Column>
    <Column header="狀態" style="width: 6rem">
      <template #body="{ data }">
        <Tag
          :value="MEMBER_STATUSES[data.status].label"
          :severity="MEMBER_STATUSES[data.status].severity"
        />
      </template>
    </Column>
    <Column header="建立時間" style="width: 10.5rem">
      <template #body="{ data }">{{ formatDateTime(data.createdAt) }}</template>
    </Column>
    <Column header="操作" style="width: 14.5rem">
      <template #body="{ data }">
        <div class="actions">
          <Button
            label="修改"
            size="small"
            text
            :disabled="changing || loading"
            @click="dialog = { type: 'edit', member: data }"
          />
          <template v-if="data.id !== auth.user?.id">
            <Button
              label="重設密碼"
              size="small"
              text
              :disabled="changing || loading"
              @click="dialog = { type: 'password', member: data }"
            />
            <Button
              v-if="data.status === ACTIVE"
              label="停用"
              size="small"
              text
              severity="danger"
              :disabled="changing || loading"
              @click="confirmDisable(data)"
            />
            <Button
              v-else
              label="啟用"
              size="small"
              text
              :disabled="changing || loading"
              @click="changeStatus(data, enableMember, '會員已啟用')"
            />
          </template>
        </div>
        <small v-if="data.id === auth.user?.id" class="self">
          這是您的帳號，不可停用。修改密碼請用右上角的選單。
        </small>
      </template>
    </Column>
  </DataTable>

  <CreateMemberDialog
    v-if="dialog?.type === 'create'"
    @close="dialog = null"
    @created="onCreated"
    @found="onFound"
    @outdated="showNewest"
  />
  <EditMemberDialog
    v-else-if="dialog?.type === 'edit'"
    :id="dialog.member.id"
    @close="dialog = null"
    @saved="onSaved"
    @outdated="load"
  />
  <ResetPasswordDialog
    v-else-if="dialog?.type === 'password'"
    :member="dialog.member"
    @close="dialog = null"
    @outdated="load"
  />
</template>

<style scoped>
.toolbar {
  display: flex;
  justify-content: space-between;
  gap: 0.75rem;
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

.text {
  overflow-wrap: anywhere;
}

.actions {
  display: flex;
}

.self {
  color: var(--p-text-muted-color);
}
</style>
