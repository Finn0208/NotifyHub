<script setup>
defineProps({
  id: { type: String, required: true },
  label: { type: String, required: true },
  error: { type: String, default: null },
  hint: { type: String, default: null },
})
</script>

<template>
  <div class="field">
    <label :for="id">{{ label }}</label>
    <slot />
    <small v-if="error" class="error" :data-error="id">{{ error }}</small>
    <small v-else-if="hint" class="hint">{{ hint }}</small>
  </div>
</template>

<style scoped>
.field {
  display: flex;
  flex-direction: column;
  gap: 0.375rem;
}

.error {
  color: var(--p-red-600);
}

.hint {
  color: var(--p-text-muted-color);
}
</style>
