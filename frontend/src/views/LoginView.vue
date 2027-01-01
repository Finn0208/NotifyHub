<script setup>
import { ref } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import Button from 'primevue/button'
import InputText from 'primevue/inputtext'
import Message from 'primevue/message'
import FormField from '@/components/FormField.vue'
import PasswordField from '@/components/PasswordField.vue'
import PublicLayout from '@/layouts/PublicLayout.vue'
import { useAuthStore } from '@/stores/auth'
import { toFormErrors } from '@/utils/errors'
import { safeRedirect } from '@/utils/redirect'

const auth = useAuthStore()
const route = useRoute()
const router = useRouter()

const email = ref('')
const password = ref('')
const errors = ref({ fields: {}, form: null })
const submitting = ref(false)

async function submit() {
  if (submitting.value) return
  submitting.value = true
  errors.value = { fields: {}, form: null }
  try {
    await auth.login(email.value, password.value)
    await router.replace(safeRedirect(route.query.redirect))
  } catch (error) {
    errors.value = toFormErrors(error, ['email', 'password'])
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <PublicLayout title="登入">
    <form @submit.prevent="submit">
      <Message v-if="errors.form" severity="error">{{ errors.form }}</Message>
      <Message v-else-if="auth.notice" severity="info">{{ auth.notice }}</Message>
      <FormField id="email" label="Email" :error="errors.fields.email">
        <InputText
          id="email"
          v-model="email"
          autocomplete="username"
          :invalid="!!errors.fields.email"
          required
        />
      </FormField>
      <PasswordField
        id="password"
        v-model="password"
        label="密碼"
        autocomplete="current-password"
        :error="errors.fields.password"
      />
      <Button type="submit" label="登入" :loading="submitting" />
    </form>
    <p>還沒有帳號？<RouterLink :to="{ name: 'register' }">註冊企業</RouterLink></p>
  </PublicLayout>
</template>
