<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { RouterLink, useRouter } from 'vue-router'
import Button from 'primevue/button'
import Checkbox from 'primevue/checkbox'
import DatePicker from 'primevue/datepicker'
import InputText from 'primevue/inputtext'
import Message from 'primevue/message'
import Select from 'primevue/select'
import { useToast } from 'primevue/usetoast'
import { sendMessage } from '@/api/messages'
import { getTemplate, listTemplates, previewTemplate } from '@/api/templates'
import FormField from '@/components/FormField.vue'
import PreviewResult from '@/components/PreviewResult.vue'
import { useConfirmDialog } from '@/composables/useConfirmDialog'
import { isUnknownOutcome, useIdempotencyKey } from '@/composables/useIdempotencyKey'
import { useAuthStore } from '@/stores/auth'
import { useUnresolvedSendsStore } from '@/stores/unresolvedSends'
import { errorMessage, toFormErrors } from '@/utils/errors'
import { ACTIVE } from '@/utils/templates'
import { addDays, fromPickerDate, taipeiInstant, taipeiToday, toPickerDate } from '@/utils/time'

const KIND = 'message'
const TEMPLATE_PAGE_SIZE = 100
const MAX_SCHEDULE_DAYS = 90
const MOCK_RULES = [
  ['0001', '號碼無效，直接失敗'],
  ['0002', '每次都逾時，重試用完後失敗（約 12 分鐘）'],
  ['0003', '前兩次供應商無法使用，第三次成功（約 2 分半）'],
  ['0004', '供應商接受，但回報未送達'],
  ['其他', '供應商接受並送達（約 1 分鐘）'],
]

const auth = useAuthStore()
const router = useRouter()
const toast = useToast()
const confirm = useConfirmDialog()
const idempotency = useIdempotencyKey()
const unresolvedSends = useUnresolvedSendsStore()
const sendId = Symbol()

const templates = ref([])
const templatesLoading = ref(false)
const templatesError = ref(null)

const templateId = ref(null)
const template = ref(null)
const templateError = ref(null)
const phone = ref('')
/** 以變數名稱為鍵，切換模板時保留同名變數的值。 */
const values = ref({})
const scheduled = ref(false)
const scheduledDate = ref(null)
const scheduledTime = ref('')

const errors = ref({ fields: {}, form: null })
/** 'unknown'：沒有收到回應；'conflict'：IDEMPOTENCY_CONFLICT。 */
const notice = ref(null)
const submitting = ref(false)
const preview = ref(null)
const previewing = ref(false)

const today = taipeiToday()
const minDate = toPickerDate(today)
const maxDate = toPickerDate(addDays(today, MAX_SCHEDULE_DAYS))

const variableNames = computed(() => template.value?.variables ?? [])

let latestTemplate = 0
let latestPreview = 0
let left = false
/** 正在等待回應時，為送出當下的登入狀態。 */
let session = null

onBeforeUnmount(() => {
  left = true
  // 還沒收到回應就離開，先視為結果不明，收到明確的結果才移除
  if (session) unresolvedSends.update(sendId, KIND, session, true)
})
loadTemplates()

watch(
  templateId,
  () => {
    template.value = null
    errors.value = { fields: {}, form: null }
    loadTemplate()
  },
  { flush: 'sync' },
)

// 內容改變後，舊的預覽與還沒回來的回應都不再適用
watch(
  [template, values],
  () => {
    latestPreview++
    preview.value = null
    previewing.value = false
  },
  { deep: true, flush: 'sync' },
)

async function loadTemplates() {
  templatesLoading.value = true
  templatesError.value = null
  try {
    const loaded = new Map()
    for (let page = 0; ; page++) {
      const { items, totalItems } = await listTemplates({
        status: ACTIVE,
        page,
        size: TEMPLATE_PAGE_SIZE,
      })
      items.forEach((item) => loaded.set(item.id, item))
      if (items.length === 0 || (page + 1) * TEMPLATE_PAGE_SIZE >= totalItems) break
    }
    templates.value = [...loaded.values()]
    if (!loaded.has(templateId.value)) templateId.value = null
  } catch (error) {
    templatesError.value = errorMessage(error)
  } finally {
    templatesLoading.value = false
  }
}

/** 讀取最新的內容與變數，不使用選單的舊內容。 */
async function loadTemplate() {
  const current = ++latestTemplate
  templateError.value = null
  if (templateId.value === null) return
  try {
    const loaded = await getTemplate(templateId.value)
    if (current !== latestTemplate) return
    for (const name of loaded.variables) values.value[name] ??= ''
    template.value = loaded
  } catch (error) {
    if (current === latestTemplate) templateError.value = errorMessage(error)
  }
}

const variables = () =>
  Object.fromEntries(variableNames.value.map((name) => [name, values.value[name]]))

const variableFields = () => variableNames.value.map((name) => `variables.${name}`)

async function showPreview() {
  if (previewing.value || !template.value) return
  const current = ++latestPreview
  previewing.value = true
  preview.value = null
  errors.value = { fields: {}, form: null }
  try {
    const result = await previewTemplate(template.value.id, variables())
    if (current === latestPreview) preview.value = result
  } catch (error) {
    if (current === latestPreview) errors.value = toFormErrors(error, variableFields())
  } finally {
    if (current === latestPreview) previewing.value = false
  }
}

function submit() {
  if (submitting.value || !template.value) return
  errors.value = { fields: {}, form: null }
  const date = fromPickerDate(scheduledDate.value)
  // 是否已過期由後端判斷：沒收到回應後重試時，預約時間可能剛過，仍要能取回原結果
  if (scheduled.value && (!date || !scheduledTime.value)) {
    errors.value.fields.scheduledAt = '請選擇預約的日期與時間'
    return
  }
  const body = {
    templateId: template.value.id,
    phone: phone.value.trim(),
    variables: variables(),
    ...(scheduled.value && { scheduledAt: taipeiInstant(date, scheduledTime.value) }),
  }
  if (!idempotency.needsConfirmation(body, unresolvedSends.has(KIND))) {
    send(body)
    return
  }
  confirm.open({
    header: '上一則可能已建立',
    message: '上一則可能已建立，請先查看訊息紀錄。繼續會另外建立一則新的訊息並扣點。確定要送出？',
    acceptLabel: '另外送出',
    rejectLabel: '返回',
    accept: () => {
      acknowledge()
      send(body)
    },
  })
}

function acknowledge() {
  idempotency.acknowledge()
  unresolvedSends.acknowledge(KIND)
}

async function send(body) {
  submitting.value = true
  const requested = unresolvedSends.currentSession()
  session = requested
  const canNotify = () => auth.token && unresolvedSends.isCurrent(requested)
  try {
    const { id } = await sendMessage(body, idempotency.keyFor(body))
    session = null
    idempotency.succeeded()
    unresolvedSends.update(sendId, KIND, requested, false)
    if (!canNotify()) return
    toast.add({
      severity: 'success',
      summary: body.scheduledAt ? '已預約發送' : '訊息已建立',
      life: 3000,
    })
    // 送出期間已離開畫面時，不把使用者帶走
    if (left) return
    reset()
    await router.push(`/messages/${id}`)
  } catch (error) {
    session = null
    idempotency.failed(error)
    unresolvedSends.update(sendId, KIND, requested, idempotency.hasUnresolved())
    if (!left) {
      await handleError(error)
    } else if (isUnknownOutcome(error) && canNotify()) {
      toast.add({
        severity: 'warn',
        summary: '訊息可能已建立',
        detail: '沒有收到回應，請查看訊息紀錄。',
        life: 10000,
      })
    }
  } finally {
    submitting.value = false
  }
}

async function handleError(error) {
  if (isUnknownOutcome(error)) {
    notice.value = 'unknown'
    return
  }
  if (error.code === 'IDEMPOTENCY_CONFLICT') {
    notice.value = 'conflict'
    return
  }
  notice.value = null
  if (error.code === 'INVALID_STATE') {
    // 選取的模板消失時會清除錯誤，因此更新選單後才顯示原因
    await loadTemplates()
    errors.value = { fields: {}, form: '這個模板已不是啟用中，請重新選擇。' }
    return
  }
  // 模板可能剛被修改而多了變數，先更新欄位才能標示
  const known = variableFields()
  if (error.errors.some(({ field }) => field.startsWith('variables.') && !known.includes(field))) {
    await loadTemplate()
  }
  errors.value = toFormErrors(error, ['phone', 'scheduledAt', ...variableFields()])
}

/** 成功後清除，避免回到這個畫面時再送出同一則。 */
function reset() {
  templateId.value = null
  phone.value = ''
  values.value = {}
  scheduled.value = false
  scheduledDate.value = null
  scheduledTime.value = ''
  notice.value = null
  errors.value = { fields: {}, form: null }
}
</script>

<template>
  <h1>單筆發送</h1>
  <div class="columns">
    <form class="form" @submit.prevent="submit">
      <Message v-if="notice === 'unknown'" severity="warn">
        沒有收到回應，訊息可能已建立。請保持相同內容再按一次「發送」，不會重複建立；若要離開或修改內容，請先查看<RouterLink
          to="/messages"
          >訊息紀錄</RouterLink
        >。
      </Message>
      <Message v-else-if="notice === 'conflict'" severity="warn">
        這次請求與先前送出的內容不同，沒有建立新的訊息。請先查看<RouterLink to="/messages"
          >訊息紀錄</RouterLink
        >，確認先前的訊息是否已建立。
      </Message>
      <Message v-else-if="unresolvedSends.has(KIND)" severity="warn">
        上一則可能已建立，請先查看<RouterLink to="/messages">訊息紀錄</RouterLink>。
        <Button type="button" label="我已查看" size="small" text @click="acknowledge" />
      </Message>
      <Message v-if="errors.form" severity="error">{{ errors.form }}</Message>

      <div v-if="templatesError" class="failure">
        <Message severity="error">{{ templatesError }}</Message>
        <Button
          label="重新讀取模板"
          icon="pi pi-refresh"
          severity="secondary"
          :loading="templatesLoading"
          @click="loadTemplates"
        />
      </div>
      <FormField id="template" label="模板" hint="只列出啟用中的模板">
        <Select
          v-model="templateId"
          label-id="template"
          :options="templates"
          option-label="name"
          option-value="id"
          filter
          :loading="templatesLoading"
          placeholder="選擇模板"
          empty-message="沒有啟用中的模板"
          empty-filter-message="沒有符合的模板"
        />
      </FormField>
      <div v-if="templateError" class="failure">
        <Message severity="error">{{ templateError }}</Message>
        <Button label="重試" icon="pi pi-refresh" severity="secondary" @click="loadTemplate" />
      </div>
      <p v-if="template" class="content">{{ template.content }}</p>

      <FormField
        id="phone"
        label="收件號碼"
        :error="errors.fields.phone"
        hint="台灣手機：09xxxxxxxx 或 +8869xxxxxxxx"
      >
        <InputText
          id="phone"
          v-model="phone"
          maxlength="20"
          autocomplete="off"
          :invalid="!!errors.fields.phone"
          required
        />
      </FormField>
      <FormField
        v-for="name in variableNames"
        :id="`variables.${name}`"
        :key="name"
        :label="`變數 ${name}`"
        :error="errors.fields[`variables.${name}`]"
      >
        <InputText
          :id="`variables.${name}`"
          v-model="values[name]"
          autocomplete="off"
          :invalid="!!errors.fields[`variables.${name}`]"
        />
      </FormField>

      <div class="check">
        <Checkbox v-model="scheduled" input-id="scheduled" binary />
        <label for="scheduled">預約發送</label>
      </div>
      <FormField
        v-if="scheduled"
        id="scheduledAt"
        label="預約時間（台北時間）"
        :error="errors.fields.scheduledAt"
        hint="須在未來，且不超過 90 天"
      >
        <div class="schedule">
          <DatePicker
            v-model="scheduledDate"
            input-id="scheduledAt"
            date-format="yy-mm-dd"
            placeholder="日期"
            :min-date="minDate"
            :max-date="maxDate"
            :manual-input="false"
            :invalid="!!errors.fields.scheduledAt"
          />
          <InputText
            id="scheduledTime"
            v-model="scheduledTime"
            type="time"
            aria-label="預約時間"
            :invalid="!!errors.fields.scheduledAt"
          />
        </div>
      </FormField>

      <div class="buttons">
        <Button
          type="button"
          label="預覽"
          icon="pi pi-eye"
          severity="secondary"
          :loading="previewing"
          :disabled="!template"
          @click="showPreview"
        />
        <Button
          type="submit"
          :label="scheduled ? '預約發送' : '發送'"
          icon="pi pi-send"
          :loading="submitting"
          :disabled="!template || submitting"
        />
      </div>
      <PreviewResult v-if="preview" :result="preview" />
    </form>

    <aside class="rules" aria-label="模擬供應商規則">
      <h2>模擬供應商</h2>
      <p>不會發送真實簡訊，結果由號碼末四碼決定：</p>
      <dl>
        <template v-for="[digits, outcome] in MOCK_RULES" :key="digits">
          <dt>{{ digits }}</dt>
          <dd>{{ outcome }}</dd>
        </template>
      </dl>
    </aside>
  </div>
</template>

<style scoped>
.columns {
  display: flex;
  align-items: flex-start;
  gap: 1.5rem;
}

.form {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: 1rem;
  min-width: 0;
  max-width: 40rem;
}

.content {
  margin: 0;
  padding: 0.75rem;
  border-radius: 0.5rem;
  background: var(--p-surface-100);
  overflow-wrap: anywhere;
  white-space: pre-wrap;
}

.failure {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 0.75rem;
}

.check,
.schedule,
.buttons {
  display: flex;
  align-items: center;
  gap: 0.75rem;
}

.rules {
  flex: 0 0 20rem;
  padding: 1rem 1.25rem;
  border: 1px solid var(--p-surface-200);
  border-radius: 0.5rem;
  background: var(--p-surface-0);
}

.rules h2 {
  margin: 0;
  font-size: 1.125rem;
}

dl {
  display: grid;
  grid-template-columns: auto 1fr;
  gap: 0.5rem 1rem;
  margin: 0;
}

dt {
  font-weight: 700;
}

dd {
  margin: 0;
}
</style>
