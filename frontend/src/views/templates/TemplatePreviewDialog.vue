<script setup>
import { ref, watch } from 'vue'
import Button from 'primevue/button'
import Dialog from 'primevue/dialog'
import InputText from 'primevue/inputtext'
import Message from 'primevue/message'
import { getTemplate, previewTemplate } from '@/api/templates'
import FormField from '@/components/FormField.vue'
import { errorMessage, toFormErrors } from '@/utils/errors'

const ENCODINGS = { GSM7: 'GSM-7', UCS2: 'UCS-2' }

const props = defineProps({
  id: { type: Number, required: true },
})
defineEmits(['close'])

const template = ref(null)
const loadError = ref(null)
const loading = ref(false)
const values = ref({})
const result = ref(null)
const errors = ref({ fields: {}, form: null })
const submitting = ref(false)

let latestRequest = 0

load()

// 變數改變後，舊結果與還沒回來的回應都不再適用
watch(
  values,
  () => {
    latestRequest++
    result.value = null
    submitting.value = false
  },
  { deep: true, flush: 'sync' },
)

async function load() {
  loading.value = true
  loadError.value = null
  try {
    const loaded = await getTemplate(props.id)
    values.value = Object.fromEntries(loaded.variables.map((name) => [name, '']))
    template.value = loaded
    // 沒有變數時不需要輸入，直接顯示結果
    if (loaded.variables.length === 0) submit()
  } catch (error) {
    loadError.value = errorMessage(error)
  } finally {
    loading.value = false
  }
}

async function submit() {
  if (submitting.value) return
  const current = ++latestRequest
  submitting.value = true
  result.value = null
  errors.value = { fields: {}, form: null }
  try {
    const preview = await previewTemplate(props.id, values.value)
    if (current === latestRequest) result.value = preview
  } catch (error) {
    if (current !== latestRequest) return
    errors.value = toFormErrors(
      error,
      template.value.variables.map((name) => `variables.${name}`),
    )
  } finally {
    if (current === latestRequest) submitting.value = false
  }
}
</script>

<template>
  <Dialog
    visible
    header="預覽模板"
    modal
    :draggable="false"
    :style="{ width: '36rem' }"
    @update:visible="$emit('close')"
  >
    <div v-if="loadError" class="form">
      <Message severity="error">{{ loadError }}</Message>
      <Button
        label="重試"
        icon="pi pi-refresh"
        severity="secondary"
        :loading="loading"
        @click="load"
      />
    </div>
    <p v-else-if="!template">載入中…</p>
    <form v-else class="form" @submit.prevent="submit">
      <strong class="text">{{ template.name }}</strong>
      <p class="text box">{{ template.content }}</p>
      <Message v-if="errors.form" severity="error">{{ errors.form }}</Message>
      <FormField
        v-for="name in template.variables"
        :id="`variables.${name}`"
        :key="name"
        :label="name"
        :error="errors.fields[`variables.${name}`]"
      >
        <InputText
          :id="`variables.${name}`"
          v-model="values[name]"
          autocomplete="off"
          :invalid="!!errors.fields[`variables.${name}`]"
        />
      </FormField>
      <Button type="submit" label="預覽" icon="pi pi-eye" :loading="submitting" />
      <section v-if="result" aria-label="預覽結果">
        <p class="text box result">{{ result.content }}</p>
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
    </form>
  </Dialog>
</template>

<style scoped>
.form {
  display: flex;
  flex-direction: column;
  gap: 1rem;
}

.text {
  margin: 0;
  overflow-wrap: anywhere;
  white-space: pre-wrap;
}

.box {
  padding: 0.75rem;
  border-radius: 0.5rem;
  background: var(--p-surface-100);
}

.result {
  background: var(--p-primary-50);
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
