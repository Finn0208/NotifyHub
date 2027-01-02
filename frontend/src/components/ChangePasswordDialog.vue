<script setup>
import { ref } from 'vue'
import Button from 'primevue/button'
import Dialog from 'primevue/dialog'
import Message from 'primevue/message'
import { useToast } from 'primevue/usetoast'
import PasswordField from './PasswordField.vue'
import { useAuthStore } from '@/stores/auth'
import { toFormErrors } from '@/utils/errors'
import { newPasswordErrors, PASSWORD_HINT } from '@/utils/password'

const visible = defineModel('visible', { type: Boolean, required: true })

const auth = useAuthStore()
const toast = useToast()

const currentPassword = ref('')
const newPassword = ref('')
const confirmation = ref('')
const errors = ref({ fields: {}, form: null })
const submitting = ref(false)

function reset() {
  currentPassword.value = ''
  newPassword.value = ''
  confirmation.value = ''
  errors.value = { fields: {}, form: null }
}

async function submit() {
  if (submitting.value) return
  const invalid = newPasswordErrors('newPassword', newPassword.value, confirmation.value)
  errors.value = { fields: invalid ?? {}, form: null }
  if (invalid) return
  submitting.value = true
  try {
    const renewed = await auth.changePassword(currentPassword.value, newPassword.value)
    visible.value = false
    if (renewed) toast.add({ severity: 'success', summary: '密碼已更新', life: 3000 })
  } catch (error) {
    errors.value = toFormErrors(error, ['currentPassword', 'newPassword'])
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <Dialog
    v-model:visible="visible"
    header="修改密碼"
    modal
    :closable="!submitting"
    :close-on-escape="!submitting"
    :draggable="false"
    :style="{ width: '26rem' }"
    @hide="reset"
  >
    <form class="form" @submit.prevent="submit">
      <Message v-if="errors.form" severity="error">{{ errors.form }}</Message>
      <PasswordField
        id="currentPassword"
        v-model="currentPassword"
        label="目前密碼"
        autocomplete="current-password"
        :error="errors.fields.currentPassword"
      />
      <PasswordField
        id="newPassword"
        v-model="newPassword"
        label="新密碼"
        autocomplete="new-password"
        :hint="PASSWORD_HINT"
        :error="errors.fields.newPassword"
      />
      <PasswordField
        id="confirmation"
        v-model="confirmation"
        label="再次輸入新密碼"
        autocomplete="new-password"
        :error="errors.fields.confirmation"
      />
      <Button type="submit" label="更新密碼" :loading="submitting" />
    </form>
  </Dialog>
</template>

<style scoped>
.form {
  display: flex;
  flex-direction: column;
  gap: 1rem;
}
</style>
