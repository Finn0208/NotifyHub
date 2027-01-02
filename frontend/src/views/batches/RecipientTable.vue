<script setup>
import { computed, ref, watch } from 'vue'
import Checkbox from 'primevue/checkbox'
import Column from 'primevue/column'
import DataTable from 'primevue/datatable'

const PAGE_SIZE = 50

const props = defineProps({
  recipients: { type: Array, required: true },
  /** 格式見 utils/recipients.js。 */
  errors: { type: Map, required: true },
  variableNames: { type: Array, required: true },
})

const onlyErrors = ref(true)
const first = ref(0)

const rows = computed(() => {
  const all = props.recipients.map((recipient, index) => ({
    index,
    recipient,
    errors: props.errors.get(index),
  }))
  return onlyErrors.value && props.errors.size > 0 ? all.filter((row) => row.errors) : all
})

// 筆數變少時，原本的頁碼可能已經不存在
watch(rows, () => (first.value = 0))

function describe(errors) {
  return Object.entries(errors ?? {}).map(([field, message]) => {
    if (field === 'row') return message
    return `${field.replace(/^variables\./, '')}：${message}`
  })
}
</script>

<template>
  <section aria-label="收件人">
    <div class="summary">
      <h2>收件人（{{ recipients.length.toLocaleString('en-US') }} 位）</h2>
      <template v-if="errors.size > 0">
        <strong class="error">{{ errors.size.toLocaleString('en-US') }} 位有問題</strong>
        <span class="toggle">
          <Checkbox v-model="onlyErrors" input-id="onlyErrors" binary />
          <label for="onlyErrors">只看有問題的收件人</label>
        </span>
      </template>
    </div>
    <DataTable
      v-model:first="first"
      :value="rows"
      :rows="PAGE_SIZE"
      data-key="index"
      size="small"
      paginator
      :always-show-paginator="false"
    >
      <Column header="位置">
        <template #body="{ data }">
          第 {{ data.index + 1 }} 位（貼上的第 {{ data.recipient.row }} 列）
        </template>
      </Column>
      <Column header="phone">
        <template #body="{ data }">
          <span class="value" :class="{ invalid: data.errors?.phone }">
            {{ data.recipient.phone || '（空白）' }}
          </span>
        </template>
      </Column>
      <Column v-for="name in variableNames" :key="name" :header="`變數 ${name}`">
        <template #body="{ data }">
          <span class="value" :class="{ invalid: data.errors?.[`variables.${name}`] }">
            {{
              data.recipient.variables[name].trim() ? data.recipient.variables[name] : '（空白）'
            }}
          </span>
        </template>
      </Column>
      <Column v-if="errors.size > 0" header="問題">
        <template #body="{ data }">
          <div v-for="text in describe(data.errors)" :key="text" class="error">{{ text }}</div>
        </template>
      </Column>
    </DataTable>
  </section>
</template>

<style scoped>
.summary,
.toggle {
  display: flex;
  align-items: center;
  gap: 0.75rem;
}

.toggle {
  gap: 0.5rem;
}

h2 {
  margin: 0.75rem 0;
  font-size: 1.125rem;
}

.value {
  overflow-wrap: anywhere;
}

.invalid {
  padding: 0.125rem 0.375rem;
  border-radius: 0.25rem;
  background: var(--p-red-50);
  color: var(--p-red-600);
}

.error {
  color: var(--p-red-600);
}
</style>
