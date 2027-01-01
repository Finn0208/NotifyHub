<script setup>
import { computed, ref } from 'vue'
import { RouterView, useRoute, useRouter } from 'vue-router'
import Button from 'primevue/button'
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
</script>

<template>
  <Toast />
  <main v-if="auth.loadFailure" class="status">
    <Message severity="error" :closable="false">{{ errorMessage(auth.loadFailure.error) }}</Message>
    <Button label="重試" icon="pi pi-refresh" :loading="retrying" @click="retry" />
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
</style>
