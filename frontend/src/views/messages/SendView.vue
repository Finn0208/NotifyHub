<script setup>
import { computed, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import Button from 'primevue/button'
import InputText from 'primevue/inputtext'
import Message from 'primevue/message'
import { sendMessage } from '@/api/messages'
import { previewTemplate } from '@/api/templates'
import FormField from '@/components/FormField.vue'
import MockRules from '@/components/MockRules.vue'
import PreviewResult from '@/components/PreviewResult.vue'
import ScheduleField from '@/components/ScheduleField.vue'
import SubmissionNotice from '@/components/SubmissionNotice.vue'
import TemplateSelect from '@/components/TemplateSelect.vue'
import { useActiveTemplate } from '@/composables/useActiveTemplate'
import { useSchedule } from '@/composables/useSchedule'
import { useSubmission } from '@/composables/useSubmission'
import { toFormErrors } from '@/utils/errors'

const router = useRouter()
const active = useActiveTemplate()
const schedule = useSchedule()
const submission = useSubmission({
  kind: 'message',
  texts: {
    item: '訊息',
    done: '建立',
    submit: '發送',
    mayExist: '上一則可能已建立',
    sendAnother: '繼續會另外建立一則新的訊息並扣點。',
    unknownToast: '訊息可能已建立',
    rejectedToast: '發送失敗，沒有建立',
    listName: '訊息紀錄',
    listPath: '/messages',
  },
  send: sendMessage,
  successSummary: (result, body) => (body.scheduledAt ? '已預約發送' : '訊息已建立'),
  onSuccess: ({ id }) => {
    reset()
    return router.push(`/messages/${id}`)
  },
  onRejected: showErrors,
})

const phone = ref('')
/** 以變數名稱為鍵，切換模板時保留同名變數的值。 */
const values = ref({})
const errors = ref({ fields: {}, form: null })
const preview = ref(null)
const previewing = ref(false)

const variableNames = computed(() => active.template?.variables ?? [])

let latestPreview = 0

watch(
  () => active.templateId,
  () => (errors.value = { fields: {}, form: null }),
  { flush: 'sync' },
)
watch(
  variableNames,
  (names) => {
    for (const name of names) values.value[name] ??= ''
  },
  { flush: 'sync' },
)

// 內容改變後，舊的預覽與還沒回來的回應都不再適用
watch(
  [() => active.template, values],
  () => {
    latestPreview++
    preview.value = null
    previewing.value = false
  },
  { deep: true, flush: 'sync' },
)

const variables = () =>
  Object.fromEntries(variableNames.value.map((name) => [name, values.value[name]]))

const variableFields = () => variableNames.value.map((name) => `variables.${name}`)

async function showPreview() {
  if (previewing.value || !active.template) return
  const current = ++latestPreview
  previewing.value = true
  preview.value = null
  errors.value = { fields: {}, form: null }
  try {
    const result = await previewTemplate(active.template.id, variables())
    if (current === latestPreview) preview.value = result
  } catch (error) {
    if (current === latestPreview) errors.value = toFormErrors(error, variableFields())
  } finally {
    if (current === latestPreview) previewing.value = false
  }
}

function submit() {
  if (submission.submitting || !active.template) return
  errors.value = { fields: {}, form: null }
  if (schedule.isIncomplete()) {
    errors.value.fields.scheduledAt = '請選擇預約的日期與時間'
    return
  }
  submission.submit({
    templateId: active.template.id,
    phone: phone.value.trim(),
    variables: variables(),
    ...schedule.toRequest(),
  })
}

async function showErrors(error) {
  if (error.code === 'INVALID_STATE') {
    // 選取的模板消失時會清除錯誤，因此更新選單後才顯示原因
    await active.loadTemplates()
    errors.value = { fields: {}, form: '這個模板已不是啟用中，請重新選擇。' }
    return
  }
  // 模板可能剛被修改而多了變數，先更新欄位才能標示
  const known = variableFields()
  if (error.errors.some(({ field }) => field.startsWith('variables.') && !known.includes(field))) {
    await active.loadTemplate()
  }
  errors.value = toFormErrors(error, ['phone', 'scheduledAt', ...variableFields()])
}

/** 成功後清除，避免回到這個畫面時再送出同一則。 */
function reset() {
  active.templateId = null
  phone.value = ''
  values.value = {}
  schedule.reset()
  errors.value = { fields: {}, form: null }
}
</script>

<template>
  <h1>單筆發送</h1>
  <div class="columns">
    <form class="form" @submit.prevent="submit">
      <SubmissionNotice :submission="submission" />
      <Message v-if="errors.form" severity="error">{{ errors.form }}</Message>

      <TemplateSelect v-model="active.templateId" :source="active" />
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

      <ScheduleField
        v-model:enabled="schedule.enabled"
        v-model:date="schedule.date"
        v-model:time="schedule.time"
        :error="errors.fields.scheduledAt"
      />
      <div class="buttons">
        <Button
          type="button"
          label="預覽"
          icon="pi pi-eye"
          severity="secondary"
          :loading="previewing"
          :disabled="!active.template"
          @click="showPreview"
        />
        <Button
          type="submit"
          :label="schedule.enabled ? '預約發送' : '發送'"
          icon="pi pi-send"
          :loading="submission.submitting"
          :disabled="!active.template || submission.submitting"
        />
      </div>
      <PreviewResult v-if="preview" :result="preview" />
    </form>

    <MockRules />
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

.buttons {
  display: flex;
  align-items: center;
  gap: 0.75rem;
}
</style>
