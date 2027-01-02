<script setup>
import Button from 'primevue/button'
import Message from 'primevue/message'
import { errorMessage } from '@/utils/errors'

defineProps({
  /** useSection 的回傳值。 */
  section: { type: Object, required: true },
  /** 顯示在錯誤原因之前，例如「已加值，但餘額讀取失敗。」 */
  errorPrefix: { type: String, default: '' },
})
const emit = defineEmits(['retry'])
</script>

<template>
  <div v-if="section.error" class="failure">
    <Message severity="error">{{ errorPrefix }}{{ errorMessage(section.error) }}</Message>
    <Button
      type="button"
      label="重新讀取"
      icon="pi pi-refresh"
      severity="secondary"
      size="small"
      @click="emit('retry')"
    />
  </div>
  <p v-else-if="section.loading" class="loading">載入中…</p>
  <slot v-else-if="section.data" :data="section.data" />
</template>

<style scoped>
.failure {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 0.75rem;
}

.loading {
  margin: 0;
  color: var(--p-text-muted-color);
}
</style>
