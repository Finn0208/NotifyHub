<script setup>
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import Button from 'primevue/button'
import Message from 'primevue/message'
import Tag from 'primevue/tag'
import { useToast } from 'primevue/usetoast'
import { cancelBatch, getBatch } from '@/api/batches'
import { getTemplate } from '@/api/templates'
import { useConfirmDialog } from '@/composables/useConfirmDialog'
import { isUnknownOutcome } from '@/composables/useIdempotencyKey'
import { usePolling } from '@/composables/usePolling'
import { useAuthStore } from '@/stores/auth'
import { useMessageFilterStore } from '@/stores/messageFilter'
import {
  cancellableCount,
  isBatchWaitingTooLong,
  receiptWaitSince,
  shouldAutoRefreshBatch,
  totalOf,
} from '@/utils/batches'
import { errorMessage } from '@/utils/errors'
import { MESSAGE_STATUSES } from '@/utils/messages'
import { SENDERS } from '@/utils/roles'
import { formatDateTimeWithSeconds } from '@/utils/time'

const auth = useAuthStore()
const messageFilter = useMessageFilterStore()
const route = useRoute()
const confirm = useConfirmDialog()
const toast = useToast()

const batch = ref(null)
const templateName = ref(null)
/** 開始等送達結果的時間，見 utils/batches.js。 */
const waitingSince = ref(null)
const loadError = ref(null)
const notFound = ref(false)
/** 取消失敗的原因。 */
const actionError = ref(null)
const cancelling = ref(false)
/** 取消失敗後畫面的狀態可能已過時，重新讀取成功前不可再操作。 */
const stale = ref(false)

const canCancel = computed(
  () => SENDERS.includes(auth.role) && batch.value && cancellableCount(batch.value) > 0,
)
const disabled = computed(() => cancelling.value || stale.value)

const polling = usePolling(load, () => {
  if (notFound.value) return false
  if (stale.value) return true
  // 第一次讀取失敗時由使用者重試
  return !!batch.value && shouldAutoRefreshBatch(batch.value, waitingSince.value)
})

watch(
  () => route.params.id,
  () => {
    if (route.name !== 'batch-detail') return
    batch.value = null
    templateName.value = null
    waitingSince.value = null
    notFound.value = false
    actionError.value = null
    cancelling.value = false
    stale.value = false
    polling.refresh()
  },
  { immediate: true },
)

async function load(isCurrent) {
  try {
    const loaded = await getBatch(route.params.id)
    if (!isCurrent()) return
    show(loaded)
  } catch (error) {
    if (!isCurrent()) return
    notFound.value = error.code === 'NOT_FOUND'
    loadError.value = errorMessage(error)
  }
}

function show(loaded) {
  batch.value = loaded
  waitingSince.value = receiptWaitSince(loaded, waitingSince.value)
  notFound.value = false
  loadError.value = null
  stale.value = false
  if (templateName.value === null) loadTemplateName(loaded)
}

async function loadTemplateName({ id, templateId }) {
  templateName.value = `#${templateId}`
  try {
    const template = await getTemplate(templateId)
    if (batch.value?.id === id) templateName.value = template.name
  } catch {
    // 只是輔助資訊，讀取失敗時顯示編號
  }
}

function confirmCancel() {
  if (disabled.value) return
  confirm.open({
    header: '取消批次',
    message:
      '確定要取消這個批次中尚未送出的訊息？取消後會退還預扣的點數，且無法復原。處理中的訊息不受影響，之後若變成等待重試，可以再次取消。',
    acceptLabel: '取消未送出的訊息',
    rejectLabel: '返回',
    accept: cancel,
  })
}

async function cancel() {
  if (disabled.value) return
  const { id } = batch.value
  const isHere = () => route.name === 'batch-detail' && batch.value?.id === id
  cancelling.value = true
  actionError.value = null
  polling.pause()
  try {
    const updated = await cancelBatch(id)
    if (!isHere()) return
    show(updated)
    cancelling.value = false
    polling.resume()
    toast.add({ severity: 'success', summary: '已取消未送出的訊息', life: 3000 })
  } catch (error) {
    // 登入失效時會轉到登入頁
    if (!isHere() || error.code === 'UNAUTHENTICATED') return
    if (error.code === 'INVALID_STATE') actionError.value = '已經沒有可以取消的訊息。'
    else if (isUnknownOutcome(error)) {
      actionError.value = '沒有收到回應，操作可能已經成功。請以重新讀取後的狀態為準。'
    } else actionError.value = errorMessage(error)
    stale.value = true
    cancelling.value = false
    await polling.refresh()
  }
}

const messagesLink = (status) => ({
  path: '/messages',
  query: { ...(status && { status }), batchId: String(batch.value.id) },
})

/** 先前留下的號碼篩選會讓該批的訊息看起來不見了。 */
function clearPhoneFilter() {
  messageFilter.phone = ''
}
</script>

<template>
  <div class="heading">
    <h1>批次詳情</h1>
    <Button
      label="重新整理"
      icon="pi pi-refresh"
      severity="secondary"
      outlined
      size="small"
      :disabled="cancelling"
      @click="polling.refresh()"
    />
    <small v-if="polling.active.value" class="muted">每 5 秒自動更新</small>
  </div>

  <Message v-if="actionError" severity="warn" class="notice">{{ actionError }}</Message>
  <Message v-if="loadError" severity="error" class="notice">
    {{ loadError }}<template v-if="batch">以下可能不是最新狀態。</template>
  </Message>
  <p v-if="!batch && !loadError">載入中…</p>

  <template v-if="batch && !notFound">
    <Message v-if="isBatchWaitingTooLong(batch, waitingSince)" severity="info" class="notice">
      等待送達結果已超過 10 分鐘，已停止自動更新。請按「重新整理」查看最新狀態。
    </Message>
    <section class="card" aria-label="批次">
      <div class="title">
        <h2>{{ batch.name }}</h2>
        <Button
          v-if="canCancel"
          label="取消批次"
          severity="danger"
          outlined
          size="small"
          :loading="cancelling"
          :disabled="disabled"
          @click="confirmCancel"
        />
      </div>
      <dl>
        <div>
          <dt>編號</dt>
          <dd>{{ batch.id }}</dd>
        </div>
        <div>
          <dt>模板</dt>
          <dd>{{ templateName }}</dd>
        </div>
        <div>
          <dt>收件人數</dt>
          <dd>{{ batch.totalCount.toLocaleString('en-US') }}</dd>
        </div>
        <div
          v-for="[label, time] in [
            ['建立時間', batch.createdAt],
            ['預約時間', batch.scheduledAt],
            ['第一次取消的時間', batch.cancelledAt],
          ]"
          :key="label"
        >
          <dt>{{ label }}</dt>
          <dd>{{ time ? formatDateTimeWithSeconds(time) : '—' }}</dd>
        </div>
      </dl>
    </section>

    <section class="card" aria-label="各狀態數量">
      <div class="title">
        <h2>各狀態數量</h2>
        <RouterLink :to="messagesLink()" @click="clearPhoneFilter">查看該批訊息</RouterLink>
      </div>
      <ul>
        <li v-for="({ label, severity }, status) in MESSAGE_STATUSES" :key="status">
          <Tag :value="label" :severity="severity" />
          <RouterLink
            v-if="batch.statusCounts[status] > 0"
            :to="messagesLink(status)"
            :aria-label="`查看${label}的訊息`"
            class="count"
            @click="clearPhoneFilter"
            >{{ batch.statusCounts[status].toLocaleString('en-US') }}</RouterLink
          >
          <span v-else class="count muted">0</span>
        </li>
        <li class="total">
          <span>合計</span>
          <span class="count">{{ totalOf(batch).toLocaleString('en-US') }}</span>
        </li>
      </ul>
    </section>
  </template>
</template>

<style scoped>
.heading,
.title {
  display: flex;
  align-items: center;
  gap: 0.75rem;
}

.heading {
  margin-bottom: 1rem;
}

.heading h1 {
  margin: 0;
}

.title {
  margin-bottom: 1rem;
}

/* 名稱很長時按鈕文字不可換行 */
.title button {
  flex-shrink: 0;
}

.notice {
  margin-bottom: 1rem;
}

.card {
  margin-bottom: 1rem;
  padding: 1.25rem;
  border: 1px solid var(--p-surface-200);
  border-radius: 0.5rem;
  background: var(--p-surface-0);
}

h2 {
  margin: 0;
  font-size: 1.125rem;
  overflow-wrap: anywhere;
}

dl,
ul {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(13rem, 1fr));
  gap: 1rem;
  margin: 0;
}

ul {
  grid-template-columns: repeat(auto-fill, minmax(9rem, 1fr));
  padding: 0;
  list-style: none;
}

li {
  display: flex;
  align-items: center;
  gap: 0.5rem;
}

.count {
  font-variant-numeric: tabular-nums;
}

.total {
  font-weight: 700;
}

dt,
.muted {
  color: var(--p-text-muted-color);
}

dt {
  font-size: 0.875rem;
}

dd {
  margin: 0;
  overflow-wrap: anywhere;
}
</style>
