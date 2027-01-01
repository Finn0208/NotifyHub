<script setup>
import { ENCODINGS } from '@/utils/templates'

defineProps({
  /** 後端回傳的預覽結果，內容與則數都不由前端計算。 */
  result: { type: Object, required: true },
})
</script>

<template>
  <section aria-label="預覽結果">
    <p class="content">{{ result.content }}</p>
    <dl class="numbers">
      <div>
        <dt>編碼</dt>
        <dd>{{ ENCODINGS[result.encoding] ?? result.encoding }}</dd>
      </div>
      <div>
        <dt>字數</dt>
        <dd>{{ result.length }}</dd>
      </div>
      <div>
        <dt>計費則數</dt>
        <dd>{{ result.segments }}</dd>
      </div>
    </dl>
  </section>
</template>

<style scoped>
.content {
  margin: 0;
  padding: 0.75rem;
  border-radius: 0.5rem;
  background: var(--p-primary-50);
  overflow-wrap: anywhere;
  white-space: pre-wrap;
}

.numbers {
  display: flex;
  gap: 2rem;
  margin: 1rem 0 0;
}

dt {
  color: var(--p-text-muted-color);
  font-size: 0.875rem;
}

dd {
  margin: 0;
  font-size: 1.25rem;
}
</style>
