<script setup>
defineProps({ title: { type: String, required: true } })
</script>

<template>
  <main class="page">
    <section class="card">
      <p class="brand">NotifyHub</p>
      <h1>{{ title }}</h1>
      <slot />
    </section>
  </main>
</template>

<style scoped>
.page {
  display: grid;
  place-items: center;
  min-height: 100vh;
  padding: 2rem;
}

.card {
  width: 100%;
  max-width: 26rem;
  padding: 2rem;
  border: 1px solid var(--p-surface-200);
  border-radius: 0.75rem;
  background: var(--p-surface-0);
}

.brand {
  margin: 0;
  color: var(--p-primary-700);
  font-weight: 700;
}

h1 {
  margin: 0.25rem 0 1.5rem;
  font-size: 1.5rem;
}

.card :deep(form) {
  display: flex;
  flex-direction: column;
  gap: 1rem;
}
</style>
