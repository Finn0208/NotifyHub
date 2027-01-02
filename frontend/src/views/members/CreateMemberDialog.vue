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
import { useUnresolvedMembersStore } from '@/stores/unresolvedMembers'
import { errorMessage, toFormErrors } from '@/utils/errors'
import { normalizeEmail, ROLE_OPTIONS } from '@/utils/members'
import { newPasswordErrors, PASSWORD_HINT } from '@/utils/password'
import { OPERATOR } from '@/utils/roles'
import { PREVIOUS_UNKNOWN, useMemberToast } from './useMemberToast'

/** outdated：可能已建立會員，列表需要回到第 1 頁重新讀取。 */
const emit = defineEmits(['close', 'created', 'found', 'outdated'])

const notify = useMemberToast()
const confirm = useConfirmDialog()
const unresolved = useUnresolvedMembersStore()

const form = reactive({ email: '', name: '', role: OPERATOR, password: '' })
const confirmation = ref('')
const errors = ref({ fields: {}, form: null })
const submitting = ref(false)
/**
 * 沒有收到回應後查詢列表的進度：'checking'、'failed' 或 'notFound'。
 * 'rejected'：再送一次被拒絕，但無法證明先前沒有建立。
 */
const lookup = ref(null)
let uncertainEmail = null
/** 正在等待回應的送出：{ id, email, session }。 */
let pending = null
let left = false

onBeforeUnmount(() => {
  left = true
  // 還沒收到回應就離開，先視為可能已建立，收到明確的結果才移除
  if (pending) unresolved.add(pending.id, pending.email, pending.session)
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
  const others = unresolved.othersThan(email)
  if (others.length === 0) {
    send()
    return
  }
  confirm.open({
    header: '上一位會員可能已建立',
    message: `${others.join('、')} 可能已建立，請先查看會員列表。繼續會另外建立一位會員。確定要送出？`,
    acceptLabel: '另外建立',
    rejectLabel: '返回',
    accept: () => {
      others.forEach(unresolved.acknowledge)
      send()
    },
  })
}

async function send() {
  const request = {
    id: Symbol(),
    email: normalizeEmail(form.email),
    session: unresolved.currentSession(),
  }
  pending = request
  submitting.value = true
  lookup.value = null
  try {
    await createMember(form)
    pending = null
    unresolved.resolve(request.email)
    const notified = notify('success', '會員已建立')
    if (!left) emit('created')
    else if (notified) unresolved.notifyLateChange()
  } catch (error) {
    pending = null
    handleError(error, request)
  } finally {
    submitting.value = false
  }
}

function handleError(error, { id, email, session }) {
  if (isUnknownOutcome(error)) {
    unresolved.add(id, email, session)
    uncertainEmail = email
    if (left) notify('warn', '會員可能已建立', '沒有收到回應，請查看會員列表。')
    else check()
    return
  }
  unresolved.remove(id)
  // 先前以相同的 Email 送出而沒有收到回應，這次被拒絕也不代表先前沒有建立
  const uncertain = unresolved.has(email)
  const duplicate = error.code === 'DUPLICATE_EMAIL'
  const message =
    uncertain && duplicate
      ? '此 Email 已被使用，可能是剛才已建立，請查看會員列表。若該會員無法登入，可重設密碼。'
      : errorMessage(error)
  if (left || error.code === 'FORBIDDEN') {
    if (!uncertain) notify('error', '新增會員失敗', message)
    else if (duplicate) {
      if (notify('warn', '會員可能已建立', message)) unresolved.notifyLateChange()
    } else notify('warn', '會員可能已建立', `${message}${PREVIOUS_UNKNOWN}`)
  }
  if (uncertain && duplicate) {
    unresolved.acknowledge(email)
    emit('outdated')
  } else if (uncertain) {
    lookup.value = 'rejected'
  }
  errors.value = duplicate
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
      unresolved.resolve(uncertainEmail)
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
      <Message v-else-if="lookup === 'rejected'" severity="warn">
        先前沒有收到回應，會員可能已建立，請查看會員列表。以相同的 Email 再次送出，不會重複建立。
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
