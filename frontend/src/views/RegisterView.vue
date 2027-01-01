<script setup>
import { reactive, ref } from 'vue'
import { RouterLink, useRouter } from 'vue-router'
import Button from 'primevue/button'
import InputText from 'primevue/inputtext'
import Message from 'primevue/message'
import FormField from '@/components/FormField.vue'
import PasswordField from '@/components/PasswordField.vue'
import PublicLayout from '@/layouts/PublicLayout.vue'
import { useAuthStore } from '@/stores/auth'
import { errorMessage, toFormErrors } from '@/utils/errors'

const auth = useAuthStore()
const router = useRouter()

const form = reactive({ organizationName: '', name: '', email: '', password: '' })
const confirmation = ref('')
const errors = ref({ fields: {}, form: null })
const submitting = ref(false)

async function submit() {
  if (submitting.value) return
  errors.value = { fields: {}, form: null }
  if (form.password !== confirmation.value) {
    errors.value.fields = { confirmation: '兩次輸入的密碼不同' }
    return
  }
  submitting.value = true
  try {
    const loggedIn = await auth.register({ ...form })
    await router.replace(loggedIn ? '/' : { name: 'login' })
  } catch (error) {
    errors.value =
      error.code === 'DUPLICATE_EMAIL'
        ? { fields: { email: errorMessage(error) }, form: null }
        : toFormErrors(error, Object.keys(form))
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <PublicLayout title="註冊企業">
    <form @submit.prevent="submit">
      <Message v-if="errors.form" severity="error">{{ errors.form }}</Message>
      <FormField id="organizationName" label="企業名稱" :error="errors.fields.organizationName">
        <InputText
          id="organizationName"
          v-model="form.organizationName"
          autocomplete="organization"
          maxlength="100"
          :invalid="!!errors.fields.organizationName"
          required
        />
      </FormField>
      <FormField id="name" label="姓名" :error="errors.fields.name">
        <InputText
          id="name"
          v-model="form.name"
          autocomplete="name"
          maxlength="100"
          :invalid="!!errors.fields.name"
          required
        />
      </FormField>
      <FormField id="email" label="Email" :error="errors.fields.email">
        <InputText
          id="email"
          v-model="form.email"
          autocomplete="username"
          :invalid="!!errors.fields.email"
          required
        />
      </FormField>
      <PasswordField
        id="password"
        v-model="form.password"
        label="密碼"
        autocomplete="new-password"
        hint="至少 12 個字元"
        :error="errors.fields.password"
      />
      <PasswordField
        id="confirmation"
        v-model="confirmation"
        label="再次輸入密碼"
        autocomplete="new-password"
        :error="errors.fields.confirmation"
      />
      <Button type="submit" label="註冊" :loading="submitting" />
    </form>
    <p>已經有帳號？<RouterLink :to="{ name: 'login' }">登入</RouterLink></p>
  </PublicLayout>
</template>
