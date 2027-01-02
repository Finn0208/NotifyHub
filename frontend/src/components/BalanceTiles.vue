<script setup>
defineProps({
  /** GET /quota 的回應。 */
  quota: { type: Object, required: true },
})
</script>

<template>
  <dl class="tiles">
    <div>
      <dt>可用點數</dt>
      <dd data-value="available">{{ quota.available.toLocaleString('en-US') }}</dd>
    </div>
    <div>
      <dt>預扣點數</dt>
      <dd data-value="reserved">{{ quota.reserved.toLocaleString('en-US') }}</dd>
    </div>
  </dl>
</template>

<style scoped>
.tiles {
  display: flex;
  flex-wrap: wrap;
  gap: 1rem 3rem;
  margin: 0;
}

dt {
  color: var(--p-text-muted-color);
  font-size: 0.875rem;
}

dd {
  margin: 0.25rem 0 0;
  font-size: 1.75rem;
  font-weight: 600;
}
</style>
