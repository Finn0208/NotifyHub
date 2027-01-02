<script setup>
import { computed, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import Message from 'primevue/message'
import { getQuota, topUp } from '@/api/quota'
import BalanceTiles from '@/components/BalanceTiles.vue'
import SectionContent from '@/components/SectionContent.vue'
import SubmissionNotice from '@/components/SubmissionNotice.vue'
import { useSection } from '@/composables/useSection'
import { useSubmission } from '@/composables/useSubmission'
import { useAuthStore } from '@/stores/auth'
import { toFormErrors } from '@/utils/errors'
import { ADMIN } from '@/utils/roles'
import QuotaTransactions from './QuotaTransactions.vue'
import TopUpForm from './TopUpForm.vue'

const auth = useAuthStore()
const isAdmin = computed(() => auth.role === ADMIN)

const form = ref(null)
const transactions = ref(null)
const errors = ref({ fields: {}, form: null })
/** 加值成功後還沒讀到新的餘額，讀取失敗時要說明加值已完成。 */
const toppedUp = ref(false)

const balance = useSection(getQuota)
balance.load()
watch(
  () => balance.data,
  (quota) => {
    if (quota) toppedUp.value = false
  },
)

// 放在這個畫面而不是表單：途中被降級時表單會消失，提示仍要保留
const submission = useSubmission({
  kind: 'topUp',
  texts: {
    item: '加值',
    done: '入帳',
    submit: '加值',
    mayExist: '上一筆加值可能已入帳',
    sendAnother: '繼續會另外加值一次。',
    unknownToast: '加值可能已入帳',
    rejectedToast: '加值失敗，沒有入帳',
    listName: '異動明細',
    listPath: '/quota',
  },
  send: topUp,
  successSummary: ({ points }) => `已加值 ${points.toLocaleString('en-US')} 點`,
  onSuccess: () => {
    form.value?.reset()
    toppedUp.value = true
    balance.load()
    transactions.value.showTopUp()
  },
  // 不清空表單與篩選，使用者可能已經在輸入下一筆
  onLateSuccess: () => {
    toppedUp.value = true
    balance.load()
    transactions.value.reloadAfterTopUp()
  },
  onUncertain: () => {
    balance.load()
    transactions.value.reload()
  },
  onRejected: (error) => {
    errors.value = toFormErrors(error, ['points', 'note'])
  },
})

function submit(body) {
  errors.value = { fields: {}, form: null }
  submission.submit(body)
}
</script>

<template>
  <h1>額度</h1>
  <section>
    <SectionContent
      v-slot="{ data }"
      :section="balance"
      :error-prefix="toppedUp ? '已加值，但餘額讀取失敗，請勿重複加值。' : ''"
      @retry="balance.load()"
    >
      <BalanceTiles :quota="data" />
    </SectionContent>
  </section>

  <section v-if="isAdmin || errors.form || submission.hasPrevious()" class="top-up">
    <h2>加值</h2>
    <TopUpForm
      v-if="isAdmin"
      ref="form"
      :submitting="submission.submitting"
      :errors="errors.fields"
      @submit="submit"
    />
    <SubmissionNotice v-if="isAdmin" :submission="submission" />
    <Message v-else-if="submission.hasPrevious()" severity="warn">
      {{ submission.texts.mayExist }}，請查看<RouterLink to="/quota">異動明細</RouterLink>。
    </Message>
    <Message v-if="errors.form" severity="error">{{ errors.form }}</Message>
  </section>

  <section>
    <QuotaTransactions ref="transactions" />
  </section>
</template>

<style scoped>
section {
  margin-bottom: 1.5rem;
  padding: 1.25rem;
  border: 1px solid var(--p-surface-200);
  border-radius: 0.5rem;
  background: var(--p-surface-0);
}

.top-up {
  display: flex;
  flex-direction: column;
  gap: 1rem;
}

h2 {
  margin: 0;
  font-size: 1.125rem;
}
</style>
