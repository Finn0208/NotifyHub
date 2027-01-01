<script setup>
import { computed, ref } from 'vue'
import { RouterLink, RouterView, useRoute } from 'vue-router'
import Button from 'primevue/button'
import Menu from 'primevue/menu'
import ChangePasswordDialog from '@/components/ChangePasswordDialog.vue'
import { useAuthStore } from '@/stores/auth'
import { ROLE_LABELS } from '@/utils/roles'
import { menuFor } from './menu'

const auth = useAuthStore()
const route = useRoute()
const menu = computed(() => menuFor(auth.role))

const userMenu = ref(null)
const passwordDialogVisible = ref(false)
const userMenuItems = [
  {
    label: '修改密碼',
    icon: 'pi pi-key',
    command: () => {
      passwordDialogVisible.value = true
    },
  },
]
</script>

<template>
  <!-- 登出後到轉往登入頁之前，user 會先變成 null -->
  <div v-if="auth.user" class="layout">
    <aside class="sidebar">
      <p class="brand">NotifyHub</p>
      <nav aria-label="主選單">
        <RouterLink
          v-for="item in menu"
          :key="item.path"
          :to="item.path"
          class="link"
          :class="{ active: route.meta.menu === item.path }"
          exact-active-class="active"
        >
          <i :class="item.icon" aria-hidden="true" />
          <span>{{ item.title }}</span>
        </RouterLink>
      </nav>
    </aside>
    <div class="body">
      <header class="header">
        <strong class="organization">{{ auth.user.organizationName }}</strong>
        <Button
          class="user"
          severity="secondary"
          text
          aria-haspopup="true"
          @click="userMenu.toggle($event)"
        >
          <span class="name">{{ auth.user.name }}</span>
          <span class="role">{{ ROLE_LABELS[auth.role] }}</span>
          <i class="pi pi-angle-down" aria-hidden="true" />
        </Button>
        <Menu ref="userMenu" :model="userMenuItems" popup />
        <Button
          label="登出"
          icon="pi pi-sign-out"
          severity="secondary"
          outlined
          @click="auth.logout()"
        />
      </header>
      <main class="content">
        <RouterView />
      </main>
    </div>
    <ChangePasswordDialog v-model:visible="passwordDialogVisible" />
  </div>
</template>

<style scoped>
.layout {
  display: flex;
  min-height: 100vh;
}

.sidebar {
  position: sticky;
  top: 0;
  flex: 0 0 14rem;
  height: 100vh;
  padding: 1rem 0.75rem;
  overflow-y: auto;
  background: var(--p-surface-900);
  color: var(--p-surface-0);
}

.brand {
  margin: 0.25rem 0.75rem 1.25rem;
  font-size: 1.25rem;
  font-weight: 700;
}

.link {
  display: flex;
  align-items: center;
  gap: 0.75rem;
  margin-bottom: 0.25rem;
  padding: 0.625rem 0.75rem;
  border-radius: 0.5rem;
  color: var(--p-surface-300);
  text-decoration: none;
}

.link:hover {
  background: var(--p-surface-800);
  color: var(--p-surface-0);
}

.link.active {
  background: var(--p-primary-700);
  color: var(--p-surface-0);
}

.body {
  flex: 1;
  min-width: 0;
}

.header {
  display: flex;
  align-items: center;
  gap: 0.75rem;
  padding: 0.75rem 1.5rem;
  border-bottom: 1px solid var(--p-surface-200);
  background: var(--p-surface-0);
}

.organization,
.name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.organization {
  flex: 1;
}

.name {
  max-width: 12rem;
}

.role {
  padding: 0.125rem 0.5rem;
  border-radius: 1rem;
  background: var(--p-surface-100);
  font-size: 0.8125rem;
}

.content {
  padding: 1.5rem;
}

.content :deep(h1) {
  margin: 0 0 1rem;
  font-size: 1.5rem;
}
</style>
