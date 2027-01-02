<script setup>
import Checkbox from 'primevue/checkbox'
import DatePicker from 'primevue/datepicker'
import InputText from 'primevue/inputtext'
import FormField from '@/components/FormField.vue'
import { addDays, taipeiToday, toPickerDate } from '@/utils/time'

const MAX_SCHEDULE_DAYS = 90

defineProps({
  error: { type: String, default: null },
  disabled: { type: Boolean, default: false },
})
const enabled = defineModel('enabled', { type: Boolean, required: true })
const date = defineModel('date', { type: Date, default: null })
const time = defineModel('time', { type: String, required: true })

const today = taipeiToday()
const minDate = toPickerDate(today)
const maxDate = toPickerDate(addDays(today, MAX_SCHEDULE_DAYS))
</script>

<template>
  <div class="row">
    <Checkbox v-model="enabled" input-id="scheduled" binary :disabled="disabled" />
    <label for="scheduled">預約發送</label>
  </div>
  <FormField
    v-if="enabled"
    id="scheduledAt"
    label="預約時間（台北時間）"
    :error="error"
    hint="須在未來，且不超過 90 天"
  >
    <div class="row">
      <DatePicker
        v-model="date"
        input-id="scheduledAt"
        date-format="yy-mm-dd"
        placeholder="日期"
        :min-date="minDate"
        :max-date="maxDate"
        :manual-input="false"
        :invalid="!!error"
        :disabled="disabled"
      />
      <InputText
        id="scheduledTime"
        v-model="time"
        type="time"
        aria-label="預約時間"
        :invalid="!!error"
        :disabled="disabled"
      />
    </div>
  </FormField>
</template>

<style scoped>
.row {
  display: flex;
  align-items: center;
  gap: 0.75rem;
}
</style>
