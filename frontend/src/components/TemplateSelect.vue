<script setup>
import Button from 'primevue/button'
import Message from 'primevue/message'
import Select from 'primevue/select'
import FormField from '@/components/FormField.vue'

defineProps({
  /** useActiveTemplate 的回傳值。 */
  source: { type: Object, required: true },
  error: { type: String, default: null },
  disabled: { type: Boolean, default: false },
})
const templateId = defineModel({ type: Number, default: null })
</script>

<template>
  <div v-if="source.templatesError" class="failure">
    <Message severity="error">{{ source.templatesError }}</Message>
    <Button
      type="button"
      label="重新讀取模板"
      icon="pi pi-refresh"
      severity="secondary"
      :loading="source.templatesLoading"
      @click="source.loadTemplates()"
    />
  </div>
  <FormField id="template" label="模板" :error="error" hint="只列出啟用中的模板">
    <Select
      v-model="templateId"
      label-id="template"
      :options="source.templates"
      option-label="name"
      option-value="id"
      filter
      :loading="source.templatesLoading"
      :disabled="disabled"
      overlay-class="template-options"
      placeholder="選擇模板"
      empty-message="沒有啟用中的模板"
      empty-filter-message="沒有符合的模板"
    />
  </FormField>
  <div v-if="source.templateError" class="failure">
    <Message severity="error">{{ source.templateError }}</Message>
    <Button
      type="button"
      label="重試"
      icon="pi pi-refresh"
      severity="secondary"
      @click="source.loadTemplate()"
    />
  </div>
  <p v-if="source.template" class="content">{{ source.template.content }}</p>
</template>

<style scoped>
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
</style>

<!-- 選單顯示在 body，不受 scoped 樣式影響 -->
<style>
/* 與表單同寬，名稱很長時換行，不可超出畫面 */
.template-options {
  max-width: 40rem;
}

.template-options .p-select-option {
  overflow-wrap: anywhere;
  white-space: normal;
}
</style>
