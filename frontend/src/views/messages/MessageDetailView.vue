<script setup>
import { computed, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import Button from 'primevue/button'
import Message from 'primevue/message'
import Tag from 'primevue/tag'
import Timeline from 'primevue/timeline'
import { useToast } from 'primevue/usetoast'
import { cancelMessage, getMessage, retryMessage } from '@/api/messages'
import { getTemplate } from '@/api/templates'
import { useConfirmDialog } from '@/composables/useConfirmDialog'
import { isUnknownOutcome } from '@/composables/useIdempotencyKey'
import { usePolling } from '@/composables/usePolling'
import { useAuthStore } from '@/stores/auth'
import { errorMessage } from '@/utils/errors'
import {
  ATTEMPT_RESULTS,
  MESSAGE_STATUSES,
  canCancel,
  canRetry,
  failureReason,
  isWaitingTooLong,
  shouldAutoRefresh,
} from '@/utils/messages'
import { SENDERS } from '@/utils/roles'
import { ENCODINGS } from '@/utils/templates'
import { formatDateTimeWithSeconds } from '@/utils/time'

const auth = useAuthStore()
const route = useRoute()
const confirm = useConfirmDialog()
const toast = useToast()

const message = ref(null)
const templateName = ref(null)
const loadError = ref(null)
const notFound = ref(false)
/** 取消或重試失敗的原因。 */
const actionError = ref(null)
/** 進行中的操作：'cancel' 或 'retry'。 */
const acting = ref(null)
/** 操作失敗後畫面的狀態可能已過時，重新讀取成功前不可再操作。 */
const stale = ref(false)

const canOperate = computed(() => SENDERS.includes(auth.role))
const disabled = computed(() => acting.value !== null || stale.value)
const times = computed(() => [
  ['建立時間', message.value.createdAt],
  ['預約時間', message.value.scheduledAt],
  ['送出時間', message.value.sentAt],
  ['完成時間', message.value.completedAt],
])

const polling = usePolling(load, () => {
  if (notFound.value) return false
  if (stale.value) return true
  // 第一次讀取失敗時由使用者重試
  return !!message.value && shouldAutoRefresh(message.value)
})

watch(
  () => route.params.id,
  () => {
    if (route.name !== 'message-detail') return
    message.value = null
    templateName.value = null
    notFound.value = false
    actionError.value = null
    acting.value = null
    stale.value = false
    polling.refresh()
  },
  { immediate: true },
)

async function load(isCurrent) {
  try {
    const loaded = await getMessage(route.params.id)
    if (!isCurrent()) return
    show(loaded)
  } catch (error) {
    if (!isCurrent()) return
    notFound.value = error.code === 'NOT_FOUND'
    loadError.value = errorMessage(error)
  }
}

function show(loaded) {
  message.value = loaded
  notFound.value = false
  loadError.value = null
  stale.value = false
  if (templateName.value === null) loadTemplateName(loaded)
}

async function loadTemplateName({ id, templateId }) {
  templateName.value = `#${templateId}`
  try {
    const template = await getTemplate(templateId)
    if (message.value?.id === id) templateName.value = template.name
  } catch {
    // 只是輔助資訊，讀取失敗時顯示編號
  }
}

async function act(name, action, { done, rejected }) {
  if (disabled.value) return
  const { id } = message.value
  const isHere = () => route.name === 'message-detail' && message.value?.id === id
  acting.value = name
  actionError.value = null
  polling.pause()
  try {
    const updated = await action(id)
    if (!isHere()) return
    show(updated)
    acting.value = null
    polling.resume()
    toast.add({ severity: 'success', summary: done, life: 3000 })
  } catch (error) {
    // 登入失效時會轉到登入頁
    if (!isHere() || error.code === 'UNAUTHENTICATED') return
    if (error.code === 'INVALID_STATE') actionError.value = rejected
    else if (isUnknownOutcome(error)) {
      actionError.value = '沒有收到回應，操作可能已經成功。請以重新讀取後的狀態為準。'
    } else actionError.value = errorMessage(error)
    stale.value = true
    acting.value = null
    await polling.refresh()
  }
}

function confirmCancel() {
  confirm.open({
    header: '取消訊息',
    message: '確定要取消這則訊息？取消後不會發送，預扣的點數會退還，且無法復原。',
    acceptLabel: '取消訊息',
    rejectLabel: '返回',
    accept: () =>
      act('cancel', cancelMessage, {
        done: '訊息已取消',
        rejected: '訊息的狀態已改變，無法取消。',
      }),
  })
}

function retry() {
  act('retry', retryMessage, {
    done: '已重新排入發送',
    rejected: '訊息的狀態已改變，無法重試。',
  })
}
</script>

<template>
  <div class="heading">
    <h1>訊息詳情</h1>
    <Button
      label="重新整理"
      icon="pi pi-refresh"
      severity="secondary"
      outlined
      size="small"
      :disabled="acting !== null"
      @click="polling.refresh()"
    />
    <small v-if="polling.active.value" class="muted">每 5 秒自動更新</small>
  </div>

  <Message v-if="actionError" severity="warn" class="notice">{{ actionError }}</Message>
  <Message v-if="loadError" severity="error" class="notice">
    {{ loadError }}<template v-if="message">以下可能不是最新狀態。</template>
  </Message>
  <p v-if="!message && !loadError">載入中…</p>

  <template v-if="message && !notFound">
    <Message v-if="isWaitingTooLong(message)" severity="info" class="notice">
      送出已超過 10 分鐘仍沒有送達結果，已停止自動更新。請按「重新整理」查看最新狀態。
    </Message>
    <section class="card" aria-label="訊息">
      <div class="status">
        <Tag
          :value="MESSAGE_STATUSES[message.status].label"
          :severity="MESSAGE_STATUSES[message.status].severity"
        />
        <template v-if="canOperate">
          <Button
            v-if="canCancel(message)"
            label="取消發送"
            severity="danger"
            outlined
            size="small"
            :loading="acting === 'cancel'"
            :disabled="disabled"
            @click="confirmCancel"
          />
          <template v-if="canRetry(message)">
            <Button
              label="重試"
              size="small"
              :loading="acting === 'retry'"
              :disabled="disabled"
              @click="retry"
            />
            <small class="muted">重試會重新預扣 {{ message.segments }} 點</small>
          </template>
        </template>
      </div>
      <p class="content">{{ message.content }}</p>
      <dl>
        <div>
          <dt>編號</dt>
          <dd>{{ message.id }}</dd>
        </div>
        <div>
          <dt>號碼</dt>
          <dd>{{ message.phone }}</dd>
        </div>
        <div>
          <dt>模板</dt>
          <dd>{{ templateName }}</dd>
        </div>
        <div>
          <dt>編碼／計費則數</dt>
          <dd>{{ ENCODINGS[message.encoding] ?? message.encoding }}／{{ message.segments }}</dd>
        </div>
        <div v-if="message.lastErrorCode">
          <dt>最近一次失敗原因</dt>
          <dd>{{ failureReason(message.lastErrorCode) }}</dd>
        </div>
        <div v-for="[label, time] in times" :key="label">
          <dt>{{ label }}</dt>
          <dd>{{ time ? formatDateTimeWithSeconds(time) : '—' }}</dd>
        </div>
      </dl>
    </section>

    <section class="card" aria-label="嘗試紀錄">
      <h2>嘗試紀錄（{{ message.attemptCount }} 次）</h2>
      <p v-if="message.attempts.length === 0" class="muted">尚未嘗試發送</p>
      <Timeline v-else :value="message.attempts" data-key="attemptNo" class="timeline">
        <template #content="{ item }">
          <div class="attempt">
            <strong>第 {{ item.attemptNo }} 次</strong>
            <Tag
              :value="ATTEMPT_RESULTS[item.result].label"
              :severity="ATTEMPT_RESULTS[item.result].severity"
            />
            <span v-if="item.errorCode">{{ failureReason(item.errorCode) }}</span>
          </div>
          <small class="muted">
            {{ formatDateTimeWithSeconds(item.startedAt) }} 開始<template v-if="item.finishedAt"
              >，{{ formatDateTimeWithSeconds(item.finishedAt) }} 結束</template
            >
          </small>
        </template>
      </Timeline>
    </section>
  </template>
</template>

<style scoped>
.heading,
.status,
.attempt {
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

.content {
  padding: 0.75rem;
  border-radius: 0.5rem;
  background: var(--p-surface-100);
  overflow-wrap: anywhere;
  white-space: pre-wrap;
}

dl {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(13rem, 1fr));
  gap: 1rem;
  margin: 0;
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

h2 {
  margin: 0 0 1rem;
  font-size: 1.125rem;
}

/* 沒有使用時間軸左側的欄位 */
.timeline :deep(.p-timeline-event-opposite) {
  display: none;
}
</style>
