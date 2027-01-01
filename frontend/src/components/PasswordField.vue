<script setup>
import Password from 'primevue/password'
import FormField from './FormField.vue'

defineProps({
  id: { type: String, required: true },
  label: { type: String, required: true },
  autocomplete: { type: String, required: true },
  error: { type: String, default: null },
  hint: { type: String, default: null },
})

const password = defineModel({ type: String, required: true })
</script>

<template>
  <FormField :id="id" :label="label" :error="error" :hint="hint">
    <Password
      v-model="password"
      :input-id="id"
      :input-props="{ autocomplete }"
      :feedback="false"
      :invalid="!!error"
      toggle-mask
      fluid
      required
    />
  </FormField>
</template>
