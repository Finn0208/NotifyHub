<script setup>
import { onBeforeUnmount, ref } from 'vue'
import Button from 'primevue/button'
import Dialog from 'primevue/dialog'
import Message from 'primevue/message'
import { resetMemberPassword } from '@/api/members'
import PasswordField from '@/components/PasswordField.vue'
import { useConfirmDialog } from '@/composables/useConfirmDialog'
import { isUnknownOutcome } from '@/composables/useIdempotencyKey'
import { errorMessage, toFormErrors } from '@/utils/errors'
import { DISABLED } from '@/utils/members'
import { newPasswordErrors, PASSWORD_HINT } from '@/utils/password'
import { useMemberToast } from './useMemberToast'

const props = defineProps({ member: { type: Object, required: true } })
/** outdated：會員可能已改變，列表需要重新讀取。 */
const emit = defineEmits(['close', 'outdated'])

const notify = useMemberToast()
const confirm = useConfirmDialog()

const newPassword = ref('')
const confirmation = ref('')
const errors = ref({ fields: {}, form: null })
const submitting = ref(false)
/** 沒有收到回應，密碼可能已更新。列表看不出結果，因此直到成功前都保留提示。 */
const uncertain = ref(false)
let left = false

onBeforeUnmount(() => {
  left = true
  newPassword.value = ''
  confirmation.value = ''
})

function submit() {
  if (submitting.value) return
  const invalid = newPasswordErrors('newPassword', newPassword.value, confirmation.value)
  errors.value = { fields: invalid ?? {}, form: null }
  if (invalid) return
  confirm.open({
    header: '重設密碼',
    message:
      props.member.status === DISABLED
        ? `確定要重設「${props.member.name}」的密碼？該會員目前已停用，重設後仍是停用，須另外啟用才能登入。`
        : `確定要重設「${props.member.name}」的密碼？該會員會立即被登出，須以新密碼重新登入。`,
    acceptLabel: '重設密碼',
    rejectLabel: '取消',
    accept: send,
  })
}

async function send() {
  submitting.value = true
  try {
    await resetMemberPassword(props.member.id, newPassword.value)
    notify('success', '密碼已重設')
    emit('close')
  } catch (error) {
    handleError(error)
  } finally {
    submitting.value = false
  }
}

function handleError(error) {
  const unknown = isUnknownOutcome(error)
  if (unknown) uncertain.value = true
  else errors.value = toFormErrors(error, ['newPassword'])
  if (left || error.code === 'FORBIDDEN') {
    if (uncertain.value) {
      notify('warn', '密碼可能已更新', '無法確認重設的結果，請以新密碼登入確認，或再重設一次。')
    } else {
      notify('error', '重設密碼失敗', errorMessage(error))
    }
  }
  if (error.code === 'NOT_FOUND') emit('outdated')
}

function requestClose() {
  // 確認視窗開啟時按 Esc，這個對話框也會收到
  if (!submitting.value && !confirm.isOpen()) emit('close')
}
</script>

<template>
  <Dialog
    visible
    header="重設密碼"
    modal
    :closable="!submitting"
    :close-on-escape="!submitting"
    :draggable="false"
    :style="{ width: '28rem' }"
    @update:visible="requestClose"
  >
    <form id="reset-password" class="form" autocomplete="off" @submit.prevent="submit">
      <p class="target">{{ member.name }}（{{ member.email }}）</p>
      <Message v-if="uncertain" severity="warn">
        沒有收到回應，密碼可能已更新。可以用相同的密碼再送出一次。
      </Message>
      <Message v-if="errors.form" severity="error">{{ errors.form }}</Message>
      <PasswordField
        id="newPassword"
        v-model="newPassword"
        label="新密碼"
        autocomplete="new-password"
        :hint="`${PASSWORD_HINT}。系統不會寄信通知，請自行告知該會員。`"
        :error="errors.fields.newPassword"
      />
      <PasswordField
        id="confirmation"
        v-model="confirmation"
        label="再次輸入新密碼"
        autocomplete="new-password"
        :error="errors.fields.confirmation"
      />
      <div class="buttons">
        <Button
          type="button"
          label="關閉"
          severity="secondary"
          outlined
          :disabled="submitting"
          @click="requestClose"
        />
        <Button type="submit" label="重設密碼" :loading="submitting" />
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

.target {
  margin: 0;
  overflow-wrap: anywhere;
}

.buttons {
  display: flex;
  justify-content: flex-end;
  gap: 0.75rem;
}
</style>
