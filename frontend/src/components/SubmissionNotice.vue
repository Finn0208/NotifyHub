<script setup>
import { RouterLink } from 'vue-router'
import Button from 'primevue/button'
import Message from 'primevue/message'

defineProps({
  /**
   * useSubmission 的回傳值，texts 含 item（訊息、批次）、submit（按鈕名稱）、
   * mayExist（上一則可能已建立）、listName 與 listPath。
   */
  submission: { type: Object, required: true },
})
</script>

<template>
  <Message v-if="submission.notice === 'unknown'" severity="warn">
    沒有收到回應，{{ submission.texts.item }}可能已建立。請保持相同內容再按一次「{{
      submission.texts.submit
    }}」，不會重複建立；若要離開或修改內容，請先查看<RouterLink :to="submission.texts.listPath">{{
      submission.texts.listName
    }}</RouterLink
    >。
  </Message>
  <Message v-else-if="submission.notice === 'conflict'" severity="warn">
    這次請求與先前送出的內容不同，沒有建立新的{{ submission.texts.item }}。請先查看<RouterLink
      :to="submission.texts.listPath"
      >{{ submission.texts.listName }}</RouterLink
    >，確認先前的{{ submission.texts.item }}是否已建立。
  </Message>
  <Message v-else-if="submission.hasPrevious()" severity="warn">
    {{ submission.texts.mayExist }}，請先查看<RouterLink :to="submission.texts.listPath">{{
      submission.texts.listName
    }}</RouterLink
    >。
    <Button type="button" label="我已查看" size="small" text @click="submission.acknowledge()" />
  </Message>
</template>
