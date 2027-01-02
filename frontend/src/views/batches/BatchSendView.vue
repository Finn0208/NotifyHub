<script setup>
import { computed, ref, shallowRef, watch } from 'vue'
import { useRouter } from 'vue-router'
import Button from 'primevue/button'
import InputText from 'primevue/inputtext'
import Message from 'primevue/message'
import Textarea from 'primevue/textarea'
import { createBatch } from '@/api/batches'
import FormField from '@/components/FormField.vue'
import MockRules from '@/components/MockRules.vue'
import ScheduleField from '@/components/ScheduleField.vue'
import SubmissionNotice from '@/components/SubmissionNotice.vue'
import TemplateSelect from '@/components/TemplateSelect.vue'
import { useActiveTemplate } from '@/composables/useActiveTemplate'
import { useSchedule } from '@/composables/useSchedule'
import { useSubmission } from '@/composables/useSubmission'
import { errorMessage, toFormErrors } from '@/utils/errors'
import { matchRecipientErrors, parseRecipients } from '@/utils/recipients'
import RecipientTable from './RecipientTable.vue'

const NOT_CREATED = '整批沒有建立，也沒有扣點。'

const router = useRouter()
const active = useActiveTemplate()
const schedule = useSchedule()
const submission = useSubmission({
  kind: 'batch',
  texts: {
    item: '批次',
    done: '建立',
    submit: '發送',
    mayExist: '上一個批次可能已建立',
    sendAnother: '繼續會另外建立一個新的批次並扣點。',
    unknownToast: '批次可能已建立',
    rejectedToast: '發送失敗，沒有建立',
    listName: '批次紀錄',
    listPath: '/batches',
  },
  send: createBatch,
  successSummary: ({ totalCount, reservedPoints }, body) =>
    `${body.scheduledAt ? '已預約發送' : '批次已建立'}，共 ${totalCount} 位，預扣 ${reservedPoints} 點`,
  onSuccess: ({ id }) => {
    reset()
    return router.push(`/batches/${id}`)
  },
  onRejected: showErrors,
})

const name = ref('')
const text = ref('')
const errors = ref({ fields: {}, form: null })
/** 後端標示的收件人錯誤，格式與 parsed.errors 相同。 */
const rejected = shallowRef(new Map())
/** 最近一次送出的收件人，後端的錯誤以它的位置對應。 */
let sent = []

const variableNames = computed(() => active.template?.variables ?? [])
const columnNames = computed(() => [...new Set(['phone', ...variableNames.value])].join('、'))
const parsed = computed(() => parseRecipients(text.value, variableNames.value))
const recipientErrors = computed(() =>
  parsed.value.errors.size > 0 ? parsed.value.errors : rejected.value,
)
const ready = computed(
  () =>
    active.template &&
    parsed.value.recipients.length > 0 &&
    !parsed.value.problem &&
    parsed.value.errors.size === 0,
)

// 內容或模板改變後位置可能不同，舊的錯誤不可標到別人
watch(
  [text, () => active.template],
  () => {
    rejected.value = new Map()
    errors.value = { fields: {}, form: null }
  },
  { flush: 'sync' },
)

function submit() {
  if (submission.submitting || !ready.value) return
  errors.value = { fields: {}, form: null }
  rejected.value = new Map()
  if (schedule.isIncomplete()) {
    errors.value.fields.scheduledAt = '請選擇預約的日期與時間'
    return
  }
  sent = parsed.value.recipients
  submission.submit({
    name: name.value.trim(),
    templateId: active.template.id,
    recipients: sent.map(({ phone, variables }) => ({ phone, variables })),
    ...schedule.toRequest(),
  })
}

async function showErrors(error) {
  if (error.code === 'INVALID_STATE') {
    // 選取的模板消失時會清除錯誤，因此更新選單後才顯示原因
    await active.loadTemplates()
    errors.value = { fields: {}, form: `這個模板已不是啟用中，請重新選擇。${NOT_CREATED}` }
    return
  }
  const { byRecipient, others } = matchRecipientErrors(error.errors, sent)
  if (byRecipient.size === 0) {
    errors.value = toFormErrors(error, ['name', 'templateId', 'scheduledAt'])
    if (error.code === 'INSUFFICIENT_QUOTA') errors.value.form += NOT_CREATED
    return
  }
  const added = await findAddedVariables(byRecipient)
  if (added.length > 0) {
    errors.value.form = `模板剛增加了變數 ${added.join('、')}，請在貼上的內容補上這些欄位。${NOT_CREATED}`
    return
  }
  const other = others.length > 0 ? errorMessage(error) : ''
  errors.value = {
    fields: {},
    form: `${byRecipient.size} 位收件人的資料有誤，${NOT_CREATED}${other}`,
  }
  rejected.value = byRecipient
}

/** 後端標示了畫面上沒有的變數，代表模板剛被修改，重新讀取後才知道需要哪些欄位。 */
async function findAddedVariables(byRecipient) {
  const before = variableNames.value
  const isUnknown = (field) =>
    field.startsWith('variables.') && !before.includes(field.slice('variables.'.length))
  if (![...byRecipient.values()].some((found) => Object.keys(found).some(isUnknown))) return []
  await active.loadTemplate()
  return variableNames.value.filter((variable) => !before.includes(variable))
}

/** 成功後清除，避免回到這個畫面時再送出同一批。 */
function reset() {
  name.value = ''
  text.value = ''
  active.templateId = null
  schedule.reset()
  errors.value = { fields: {}, form: null }
}
</script>

<template>
  <h1>批次發送</h1>
  <div class="columns">
    <form class="form" autocomplete="off" @submit.prevent="submit">
      <FormField id="name" label="批次名稱" :error="errors.fields.name">
        <InputText
          id="name"
          v-model="name"
          maxlength="100"
          :invalid="!!errors.fields.name"
          :disabled="submission.submitting"
          required
        />
      </FormField>
      <TemplateSelect
        v-model="active.templateId"
        :source="active"
        :error="errors.fields.templateId"
        :disabled="submission.submitting"
      />
      <FormField
        id="recipients"
        label="收件人"
        :error="parsed.problem"
        :hint="`從 Excel 複製後貼上，第一列是欄位名稱，最多 1,000 位。需要的欄位：${columnNames}`"
      >
        <Textarea
          id="recipients"
          v-model="text"
          rows="10"
          autocomplete="off"
          spellcheck="false"
          wrap="off"
          class="paste"
          :invalid="!!parsed.problem"
          :disabled="submission.submitting"
        />
      </FormField>
      <Message v-if="parsed.paddedCount > 0" severity="info">
        已為 {{ parsed.paddedCount.toLocaleString('en-US') }} 筆號碼補上開頭的 0
      </Message>
      <ScheduleField
        v-model:enabled="schedule.enabled"
        v-model:date="schedule.date"
        v-model:time="schedule.time"
        :error="errors.fields.scheduledAt"
        :disabled="submission.submitting"
      />
      <!-- 表單較長，因此提示放在按鈕旁 -->
      <SubmissionNotice :submission="submission" />
      <Message v-if="errors.form" severity="error">{{ errors.form }}</Message>
      <div>
        <Button
          type="submit"
          :label="schedule.enabled ? '預約發送' : '發送'"
          icon="pi pi-send"
          :loading="submission.submitting"
          :disabled="!ready || submission.submitting"
        />
      </div>
    </form>
    <MockRules />
  </div>
  <RecipientTable
    v-if="parsed.recipients.length > 0"
    :recipients="parsed.recipients"
    :errors="recipientErrors"
    :variable-names="variableNames"
  />
</template>

<style scoped>
.columns {
  display: flex;
  align-items: flex-start;
  gap: 1.5rem;
  margin-bottom: 1.5rem;
}

.form {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: 1rem;
  min-width: 0;
  max-width: 40rem;
}

.paste {
  font-family: monospace;
  resize: vertical;
}
</style>
