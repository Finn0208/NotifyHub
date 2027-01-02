<script setup>
import { computed, ref } from 'vue'
import Button from 'primevue/button'
import InputText from 'primevue/inputtext'
import FormField from '@/components/FormField.vue'
import { MAX_TOP_UP } from '@/utils/quota'

const props = defineProps({
  submitting: { type: Boolean, required: true },
  /** 後端標示在欄位的錯誤。 */
  errors: { type: Object, required: true },
})
const emit = defineEmits(['submit'])

const points = ref('')
const note = ref('')
const pointsProblem = ref(null)
const pointsError = computed(() => pointsProblem.value ?? props.errors.points)

function submit() {
  if (props.submitting) return
  const text = points.value.trim()
  const number = Number(text)
  pointsProblem.value =
    /^\d+$/.test(text) && number >= 1 && number <= MAX_TOP_UP
      ? null
      : `請輸入 1 至 ${MAX_TOP_UP.toLocaleString('en-US')} 的整數`
  if (pointsProblem.value) return
  // 與後端相同：去除前後空白，空白視為未填，重試時才會是相同內容
  const trimmed = note.value.trim()
  emit('submit', { points: number, ...(trimmed && { note: trimmed }) })
}

function reset() {
  points.value = ''
  note.value = ''
  pointsProblem.value = null
}

defineExpose({ reset })
</script>

<template>
  <form id="top-up" class="form" autocomplete="off" @submit.prevent="submit">
    <FormField id="points" label="加值點數" :error="pointsError">
      <InputText
        id="points"
        v-model="points"
        inputmode="numeric"
        maxlength="7"
        :invalid="!!pointsError"
        :disabled="submitting"
      />
    </FormField>
    <FormField id="note" label="備註（選填）" :error="errors.note" class="note">
      <InputText
        id="note"
        v-model="note"
        maxlength="200"
        :invalid="!!errors.note"
        :disabled="submitting"
      />
    </FormField>
    <Button
      type="submit"
      label="加值"
      icon="pi pi-plus"
      class="submit"
      :loading="submitting"
      :disabled="submitting"
    />
  </form>
</template>

<style scoped>
.form {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  gap: 1rem;
}

.note {
  flex: 1;
  min-width: 14rem;
}

.submit {
  /* 與輸入框對齊，標籤高度加上間距 */
  margin-top: 1.875rem;
}
</style>
