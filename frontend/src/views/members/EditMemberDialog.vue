<script setup>
import { computed, onBeforeUnmount, reactive, ref } from 'vue'
import Button from 'primevue/button'
import Dialog from 'primevue/dialog'
import InputText from 'primevue/inputtext'
import Message from 'primevue/message'
import Select from 'primevue/select'
import { getMember, updateMember } from '@/api/members'
import FormField from '@/components/FormField.vue'
import { isUnknownOutcome } from '@/composables/useIdempotencyKey'
import { useAuthStore } from '@/stores/auth'
import { errorMessage, toFormErrors } from '@/utils/errors'
import { ROLE_OPTIONS } from '@/utils/members'
import { PREVIOUS_UNKNOWN, useMemberToast } from './useMemberToast'

const props = defineProps({ id: { type: Number, required: true } })
/** outdated：會員可能已改變，列表需要重新讀取。 */
const emit = defineEmits(['close', 'saved', 'outdated'])

const auth = useAuthStore()
const notify = useMemberToast()
const isSelf = computed(() => auth.user?.id === props.id)

const form = reactive({ name: '', role: null })
const email = ref(null)
const errors = ref({ fields: {}, form: null })
const loading = ref(false)
const loadError = ref(null)
const submitting = ref(false)
/** 沒有收到回應，修改可能已儲存。之後被拒絕也無法證明先前沒有儲存，因此直到成功前都保留提示。 */
const uncertain = ref(false)
let left = false
onBeforeUnmount(() => (left = true))

load()

/** 開啟時讀取最新內容，不使用列表的舊資料。 */
async function load() {
  loading.value = true
  loadError.value = null
  try {
    const member = await getMember(props.id)
    Object.assign(form, { name: member.name, role: member.role })
    email.value = member.email
  } catch (error) {
    loadError.value = errorMessage(error)
    if (error.code === 'FORBIDDEN') notify('error', '無法修改會員', errorMessage(error))
    if (error.code === 'NOT_FOUND') emit('outdated')
  } finally {
    loading.value = false
  }
}

async function submit() {
  if (submitting.value || email.value === null) return
  submitting.value = true
  errors.value = { fields: {}, form: null }
  try {
    const member = await updateMember(props.id, form)
    auth.syncName(member)
    notify('success', '會員已更新')
    emit('saved')
  } catch (error) {
    handleError(error)
  } finally {
    submitting.value = false
  }
}

function handleError(error) {
  const unknown = isUnknownOutcome(error)
  if (unknown) uncertain.value = true
  else errors.value = toFormErrors(error, Object.keys(form))
  if (left || error.code === 'FORBIDDEN') {
    if (unknown) notify('warn', '會員可能已更新', '沒有收到回應，請查看會員列表。')
    else if (uncertain.value) {
      notify('warn', '會員可能已更新', `${errorMessage(error)}${PREVIOUS_UNKNOWN}`)
    } else notify('error', '修改會員失敗', errorMessage(error))
  }
  if (unknown || error.code === 'NOT_FOUND') emit('outdated')
}
</script>

<template>
  <Dialog
    visible
    header="修改會員"
    modal
    :closable="!submitting"
    :close-on-escape="!submitting"
    :draggable="false"
    :style="{ width: '30rem' }"
    @update:visible="emit('close')"
  >
    <form id="edit-member" class="form" autocomplete="off" @submit.prevent="submit">
      <template v-if="loadError">
        <Message severity="error">{{ loadError }}</Message>
        <Button
          type="button"
          label="重試"
          icon="pi pi-refresh"
          severity="secondary"
          @click="load"
        />
      </template>
      <p v-else-if="loading">載入中…</p>
      <template v-else>
        <Message v-if="uncertain" severity="warn">
          沒有收到回應，修改可能已儲存。列表已重新讀取，也可以再儲存一次，結果相同。
        </Message>
        <Message v-if="errors.form" severity="error">{{ errors.form }}</Message>
        <p class="email">{{ email }}</p>
        <FormField id="name" label="姓名" :error="errors.fields.name">
          <InputText
            id="name"
            v-model="form.name"
            autocomplete="off"
            maxlength="100"
            :disabled="submitting"
            :invalid="!!errors.fields.name"
            required
          />
        </FormField>
        <FormField
          id="role"
          label="角色"
          :error="errors.fields.role"
          :hint="
            isSelf
              ? '不可修改自己的角色，以確保企業至少有一位管理員。'
              : '角色變更立即生效，該會員不需重新登入。'
          "
        >
          <Select
            v-model="form.role"
            label-id="role"
            :options="ROLE_OPTIONS"
            option-label="label"
            option-value="value"
            :disabled="submitting || isSelf"
          />
        </FormField>
      </template>
      <div class="buttons">
        <Button
          type="button"
          label="關閉"
          severity="secondary"
          outlined
          :disabled="submitting"
          @click="emit('close')"
        />
        <Button type="submit" label="儲存" :loading="submitting" :disabled="email === null" />
      </div>
    </form>
  </Dialog>
</template>

<style scoped>
.form {
  display: flex;
  flex-direction: column;
  gap: 1rem;
}

.email {
  margin: 0;
  color: var(--p-text-muted-color);
  overflow-wrap: anywhere;
}

.buttons {
  display: flex;
  justify-content: flex-end;
  gap: 0.75rem;
}
</style>
