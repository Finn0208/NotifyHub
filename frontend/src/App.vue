<script setup>
import { computed, ref } from 'vue'
import { RouterView, useRoute, useRouter } from 'vue-router'
import Button from 'primevue/button'
import ConfirmDialog from 'primevue/confirmdialog'
import Message from 'primevue/message'
import Toast from 'primevue/toast'
import { useAuthStore } from '@/stores/auth'
import { errorMessage } from '@/utils/errors'

const auth = useAuthStore()
const route = useRoute()
const router = useRouter()
const ready = computed(() => route.matched.length > 0)
const retrying = ref(false)

async function retry() {
  retrying.value = true
  try {
    // 重新前往原本的畫面，由路由權限檢查再讀取一次 /me
    await router.replace(auth.loadFailure.path)
  } finally {
    retrying.value = false
  }
}

async function logout() {
  auth.logout()
  // 還沒進入任何畫面時 session.js 不會轉頁，因此在這裡前往登入頁
  await router.replace({ name: 'login' })
}
</script>

<template>
  <Toast />
  <!-- 姓名、模板名稱或 Email 可能很長且沒有空格 -->
  <ConfirmDialog :style="{ width: '28rem', overflowWrap: 'anywhere' }" />
  <main v-if="auth.loadFailure" class="status">
    <Message severity="error" :closable="false">{{ errorMessage(auth.loadFailure.error) }}</Message>
    <div class="buttons">
      <Button label="重試" icon="pi pi-refresh" :loading="retrying" @click="retry" />
      <Button label="登出" icon="pi pi-sign-out" severity="secondary" outlined @click="logout" />
    </div>
  </main>
  <RouterView v-else-if="ready" />
  <main v-else class="status">載入中…</main>
</template>

<style scoped>
.status {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 1rem;
  min-height: 100vh;
}

.buttons {
  display: flex;
  gap: 0.75rem;
}
</style>
