<script setup>
import { onBeforeUnmount, reactive, ref } from 'vue'
import Button from 'primevue/button'
import Dialog from 'primevue/dialog'
import InputText from 'primevue/inputtext'
import Message from 'primevue/message'
import Select from 'primevue/select'
import { createMember, listMembers } from '@/api/members'
import FormField from '@/components/FormField.vue'
import PasswordField from '@/components/PasswordField.vue'
import { useConfirmDialog } from '@/composables/useConfirmDialog'
import { isUnknownOutcome } from '@/composables/useIdempotencyKey'
import { errorMessage, toFormErrors } from '@/utils/errors'
import { normalizeEmail, ROLE_OPTIONS } from '@/utils/members'
import { newPasswordErrors, PASSWORD_HINT } from '@/utils/password'
import { OPERATOR } from '@/utils/roles'
import { useMemberToast } from './useMemberToast'

const props = defineProps({
  /**
   * 沒有收到回應、可能已建立的會員：正規化的 email 對應使用者是否已確認。
   * 由列表畫面保存，關閉表單後再開啟仍能說明。
   */
  unresolved: { type: Map, required: true },
})
/** outdated：可能已建立會員，列表需要回到第 1 頁重新讀取。 */
const emit = defineEmits(['close', 'created', 'found', 'outdated'])

const notify = useMemberToast()
const confirm = useConfirmDialog()

const form = reactive({ email: '', name: '', role: OPERATOR, password: '' })
const confirmation = ref('')
const errors = ref({ fields: {}, form: null })
const submitting = ref(false)
/** 沒有收到回應後查詢列表的進度：'checking'、'failed' 或 'notFound'。 */
const lookup = ref(null)
let uncertainEmail = null
let left = false

onBeforeUnmount(() => {
  left = true
  form.password = ''
  confirmation.value = ''
})

const blocked = () => submitting.value || lookup.value === 'checking' || lookup.value === 'failed'

function submit() {
  if (blocked()) return
  const invalid = newPasswordErrors('password', form.password, confirmation.value)
  errors.value = { fields: invalid ?? {}, form: null }
  if (invalid) return

  // 相同的 email 不會重複建立，換了 email 才可能多建立一位
  const email = normalizeEmail(form.email)
  const others = [...props.unresolved].filter(([key, known]) => key !== email && !known)
  if (others.length === 0) {
    send()
    return
  }
  const names = others.map(([key]) => key).join('、')
  confirm.open({
    header: '上一位會員可能已建立',
    message: `${names} 可能已建立，請先查看會員列表。繼續會另外建立一位會員。確定要送出？`,
    acceptLabel: '另外建立',
    rejectLabel: '返回',
    accept: () => {
      others.forEach(([key]) => props.unresolved.set(key, true))
      send()
    },
  })
}

async function send() {
  const email = normalizeEmail(form.email)
  submitting.value = true
  lookup.value = null
  try {
    await createMember(form)
    props.unresolved.delete(email)
    notify('success', '會員已建立')
    emit('created')
  } catch (error) {
    handleError(error, email)
  } finally {
    submitting.value = false
  }
}

function handleError(error, email) {
  if (isUnknownOutcome(error)) {
    props.unresolved.set(email, false)
    uncertainEmail = email
    if (left) notify('warn', '會員可能已建立', '沒有收到回應，請查看會員列表。')
    else check()
    return
  }
  const maybeCreated = error.code === 'DUPLICATE_EMAIL' && props.unresolved.has(email)
  const message = maybeCreated
    ? '此 Email 已被使用，可能是剛才已建立，請查看會員列表。若該會員無法登入，可重設密碼。'
    : errorMessage(error)
  if (left || error.code === 'FORBIDDEN') notify('error', '新增會員失敗', message)
  if (maybeCreated) {
    props.unresolved.set(email, true)
    emit('outdated')
  }
  errors.value =
    error.code === 'DUPLICATE_EMAIL'
      ? { fields: { email: message }, form: null }
      : toFormErrors(error, Object.keys(form))
}

/** 新的會員在最前面，因此只需要比對第 1 頁。不自動重送，由使用者決定。 */
async function check() {
  lookup.value = 'checking'
  emit('outdated')
  try {
    const { items } = await listMembers({ page: 0, size: 20 })
    if (left) return
    if (items.some((member) => normalizeEmail(member.email) === uncertainEmail)) {
      props.unresolved.delete(uncertainEmail)
      emit('found')
    } else {
      lookup.value = 'notFound'
    }
  } catch {
    lookup.value = 'failed'
  }
}

function requestClose() {
  // 確認視窗開啟時按 Esc，這個對話框也會收到
  if (!submitting.value && !confirm.isOpen()) emit('close')
}
</script>

<template>
  <Dialog
    visible
    header="新增會員"
    modal
    :closable="!submitting"
    :close-on-escape="!submitting"
    :draggable="false"
    :style="{ width: '30rem' }"
    @update:visible="requestClose"
  >
    <form id="create-member" class="form" autocomplete="off" @submit.prevent="submit">
      <Message v-if="lookup === 'checking'" severity="warn">
        沒有收到回應，會員可能已建立。正在查看會員列表…
      </Message>
      <Message v-else-if="lookup === 'failed'" severity="warn">
        <p class="notice">
          沒有收到回應，會員可能已建立，但會員列表讀取失敗。確認之前不能再次送出。
        </p>
        <Button label="重新確認" icon="pi pi-refresh" size="small" @click="check" />
      </Message>
      <Message v-else-if="lookup === 'notFound'" severity="warn">
        沒有收到回應，目前列表中沒有這個 Email。請稍候並重新確認，或以相同的 Email
        再次送出，不會重複建立。
      </Message>
      <Message v-if="errors.form" severity="error">{{ errors.form }}</Message>

      <FormField id="email" label="Email" :error="errors.fields.email">
        <InputText
          id="email"
          v-model="form.email"
          autocomplete="off"
          maxlength="254"
          :disabled="submitting"
          :invalid="!!errors.fields.email"
          required
        />
      </FormField>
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
      <FormField id="role" label="角色" :error="errors.fields.role">
        <Select
          v-model="form.role"
          label-id="role"
          :options="ROLE_OPTIONS"
          option-label="label"
          option-value="value"
          :disabled="submitting"
        />
      </FormField>
      <PasswordField
        id="password"
        v-model="form.password"
        label="初始密碼"
        autocomplete="new-password"
        :hint="`${PASSWORD_HINT}。系統不會寄信通知，請自行告知該會員。`"
        :error="errors.fields.password"
      />
      <PasswordField
        id="confirmation"
        v-model="confirmation"
        label="再次輸入密碼"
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
        <Button type="submit" label="新增" :loading="submitting" :disabled="blocked()" />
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

.notice {
  margin: 0 0 0.5rem;
}

.buttons {
  display: flex;
  justify-content: flex-end;
  gap: 0.75rem;
}
</style>
