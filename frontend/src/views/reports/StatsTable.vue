<script setup>
import Column from 'primevue/column'
import DataTable from 'primevue/datatable'
import { COUNT_FIELDS, formatRate } from '@/utils/reports'

const PAGE_SIZE = 20

defineProps({
  items: { type: Array, required: true },
  /** 第一欄的標題，以及它在資料中的欄位名稱。 */
  header: { type: String, required: true },
  field: { type: String, required: true },
  rowKey: { type: String, required: true },
  empty: { type: String, default: '沒有資料' },
})
</script>

<template>
  <DataTable
    :value="items"
    :data-key="rowKey"
    :rows="PAGE_SIZE"
    size="small"
    paginator
    :always-show-paginator="false"
  >
    <template #empty>{{ empty }}</template>
    <Column :header="header" class="first">
      <template #body="{ data }">
        <span class="name">{{ data[field] }}</span>
      </template>
    </Column>
    <Column v-for="(label, name) in COUNT_FIELDS" :key="name" :header="label" class="number">
      <template #body="{ data }">{{ data[name].toLocaleString('en-US') }}</template>
    </Column>
    <Column header="送達率" class="number">
      <template #body="{ data }">{{ formatRate(data.deliveryRate) }}</template>
    </Column>
    <Column header="扣點" class="number">
      <template #body="{ data }">{{ data.points.toLocaleString('en-US') }}</template>
    </Column>
  </DataTable>
</template>

<style scoped>
.name {
  overflow-wrap: anywhere;
}

/* 名稱很長時只有名稱換行，其他欄位不可被擠壓 */
:deep(.first) {
  min-width: 10rem;
}

:deep(.number) {
  white-space: nowrap;
  font-variant-numeric: tabular-nums;
}
</style>
