import { reactive, ref } from 'vue'
import { fromPickerDate, taipeiInstant } from '@/utils/time'

/** 預約時間的輸入，由 ScheduleField 顯示。 */
export function useSchedule() {
  const enabled = ref(false)
  const date = ref(null)
  const time = ref('')

  /** 已勾選預約但還沒選完。是否過期由後端判斷：沒收到回應後重試時，預約時間可能剛過，仍要能取回原結果。 */
  const isIncomplete = () => enabled.value && (!fromPickerDate(date.value) || !time.value)

  /** 請求要帶的欄位，沒有預約時為空物件。 */
  const toRequest = () =>
    enabled.value ? { scheduledAt: taipeiInstant(fromPickerDate(date.value), time.value) } : {}

  function reset() {
    enabled.value = false
    date.value = null
    time.value = ''
  }

  return reactive({ enabled, date, time, isIncomplete, toRequest, reset })
}
