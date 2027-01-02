<script setup>
const MOCK_RULES = [
  ['0001', '號碼無效，直接失敗'],
  ['0002', '每次都逾時，重試用完後失敗（約 12 分鐘）'],
  ['0003', '前兩次供應商無法使用，第三次成功（約 2 分半）'],
  ['0004', '供應商接受，但回報未送達'],
  ['其他', '供應商接受並送達（約 1 分鐘）'],
]
</script>

<template>
  <aside class="rules" aria-label="模擬供應商規則">
    <h2>模擬供應商</h2>
    <p>不會發送真實簡訊，結果由號碼末四碼決定：</p>
    <dl>
      <template v-for="[digits, outcome] in MOCK_RULES" :key="digits">
        <dt>{{ digits }}</dt>
        <dd>{{ outcome }}</dd>
      </template>
    </dl>
  </aside>
</template>

<style scoped>
.rules {
  flex: 0 0 20rem;
  padding: 1rem 1.25rem;
  border: 1px solid var(--p-surface-200);
  border-radius: 0.5rem;
  background: var(--p-surface-0);
}

.rules h2 {
  margin: 0;
  font-size: 1.125rem;
}

dl {
  display: grid;
  grid-template-columns: auto 1fr;
  gap: 0.5rem 1rem;
  margin: 0;
}

dt {
  font-weight: 700;
}

dd {
  margin: 0;
}
</style>
