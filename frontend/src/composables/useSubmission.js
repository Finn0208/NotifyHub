import { onBeforeUnmount, reactive, ref, watch } from 'vue'
import { useToast } from 'primevue/usetoast'
import { useConfirmDialog } from '@/composables/useConfirmDialog'
import { isUnknownOutcome, useIdempotencyKey } from '@/composables/useIdempotencyKey'
import { useAuthStore } from '@/stores/auth'
import { useUnresolvedSendsStore } from '@/stores/unresolvedSends'
import { errorMessage } from '@/utils/errors'

/**
 * 單筆、批次與加值共用的送出流程：防止連按、沿用 Idempotency-Key、結果不明的提醒，以及送出途中離開畫面。
 * 提示由 SubmissionNotice 顯示。
 *
 * @param {object} options
 * @param {'message' | 'batch' | 'topUp'} options.kind 分開記錄結果不明的發送
 * @param {object} options.texts 見 SubmissionNotice，以及確認視窗與 toast 的文字
 * @param {(body: object, key: string) => Promise<object>} options.send
 * @param {(result: object, body: object) => string} options.successSummary
 * @param {(result: object) => void} options.onSuccess 仍在畫面上時才呼叫
 * @param {() => void} [options.onLateSuccess] 送出後離開又回到這個畫面，才得知先前那一筆成功時呼叫
 * @param {() => void} [options.onUncertain] 可能已經成功，且仍在畫面上時才呼叫
 * @param {(error: Error) => Promise<void> | void} options.onRejected 明確失敗，且仍在畫面上時才呼叫
 */
export function useSubmission({
  kind,
  texts,
  send,
  successSummary,
  onSuccess,
  onLateSuccess = () => {},
  onUncertain = () => {},
  onRejected,
}) {
  const auth = useAuthStore()
  const toast = useToast()
  const confirm = useConfirmDialog()
  const idempotency = useIdempotencyKey()
  const unresolvedSends = useUnresolvedSendsStore()
  const id = Symbol()

  /** 'unknown'：沒有收到回應；'conflict'：IDEMPOTENCY_CONFLICT。 */
  const notice = ref(null)
  const submitting = ref(false)
  let left = false
  /** 正在等待回應時，為送出當下的登入狀態。 */
  let session = null

  onBeforeUnmount(() => {
    left = true
    // 還沒收到回應就離開，先視為結果不明，收到明確的結果才移除
    if (session) unresolvedSends.update(id, kind, session, true)
  })

  watch(
    () => unresolvedSends.lateSuccess,
    (success) => {
      if (success.kind === kind) onLateSuccess()
    },
  )

  const hasPrevious = () => unresolvedSends.has(kind)

  function acknowledge() {
    idempotency.acknowledge()
    unresolvedSends.acknowledge(kind)
  }

  function submit(body) {
    if (!idempotency.needsConfirmation(body, hasPrevious())) {
      request(body)
      return
    }
    confirm.open({
      header: texts.mayExist,
      message: `${texts.mayExist}，請先查看${texts.listName}。${texts.sendAnother}確定要送出？`,
      acceptLabel: '另外送出',
      rejectLabel: '返回',
      accept: () => {
        acknowledge()
        request(body)
      },
    })
  }

  async function request(body) {
    submitting.value = true
    const requested = unresolvedSends.currentSession()
    session = requested
    const canNotify = () => auth.token && unresolvedSends.isCurrent(requested)
    try {
      const result = await send(body, idempotency.keyFor(body))
      session = null
      idempotency.succeeded()
      unresolvedSends.update(id, kind, requested, false)
      if (!canNotify()) return
      toast.add({ severity: 'success', summary: successSummary(result, body), life: 3000 })
      // 送出期間已離開畫面時，不把使用者帶走
      if (left) {
        unresolvedSends.notifyLateSuccess(kind)
        return
      }
      notice.value = null
      await onSuccess(result)
    } catch (error) {
      session = null
      idempotency.failed(error)
      unresolvedSends.update(id, kind, requested, idempotency.hasUnresolved())
      if (!left) {
        await handleError(error)
      } else if (canNotify()) {
        notifyFailure(error)
      }
    } finally {
      submitting.value = false
    }
  }

  /** 已離開畫面，只能以 toast 說明結果。 */
  function notifyFailure(error) {
    if (idempotency.mayHaveSucceeded()) {
      const reason = isUnknownOutcome(error) ? '沒有收到回應' : '無法確認先前的結果'
      toast.add({
        severity: 'warn',
        summary: texts.unknownToast,
        detail: `${reason}，請查看${texts.listName}。`,
        life: 10000,
      })
    } else {
      toast.add({
        severity: 'error',
        summary: texts.rejectedToast,
        detail: errorMessage(error),
        life: 10000,
      })
    }
  }

  async function handleError(error) {
    if (isUnknownOutcome(error)) {
      notice.value = 'unknown'
      onUncertain()
    } else if (error.code === 'IDEMPOTENCY_CONFLICT') {
      notice.value = 'conflict'
      onUncertain()
    } else {
      notice.value = null
      await onRejected(error)
    }
  }

  return reactive({ notice, submitting, texts, hasPrevious, acknowledge, submit })
}
