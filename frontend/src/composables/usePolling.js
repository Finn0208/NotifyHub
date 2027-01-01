import { onScopeDispose, ref } from 'vue'

const INTERVAL_MS = 5000

/**
 * 前一次讀取完成後隔 5 秒再讀取，不會重疊。分頁在背景時暫停，離開畫面後停止。
 *
 * @param {(isCurrent: () => boolean) => Promise<void>} read 須自行處理錯誤；
 *   isCurrent() 為 false 時結果已過時，不可使用
 * @param {() => boolean} shouldContinue 每次讀取後判斷是否繼續
 */
export function usePolling(read, shouldContinue) {
  const active = ref(false)
  let timer = null
  let latest = 0
  let reading = false
  let paused = false
  let disposed = false

  function schedule() {
    clearTimeout(timer)
    active.value = !disposed && !paused && shouldContinue()
    if (active.value && !document.hidden) timer = setTimeout(refresh, INTERVAL_MS)
  }

  /** 立即讀取，先前還沒回來的讀取作廢。 */
  async function refresh() {
    if (disposed) return
    clearTimeout(timer)
    paused = false
    reading = true
    const current = ++latest
    await read(() => current === latest)
    if (current !== latest) return
    reading = false
    schedule()
  }

  /** 暫停並作廢還沒回來的讀取，避免舊狀態蓋掉操作後的新狀態。 */
  function pause() {
    latest++
    reading = false
    paused = true
    clearTimeout(timer)
  }

  function resume() {
    paused = false
    schedule()
  }

  function onVisibilityChange() {
    if (document.hidden) {
      clearTimeout(timer)
    } else if (!paused && !reading) {
      if (shouldContinue()) refresh()
      else schedule()
    }
  }

  document.addEventListener('visibilitychange', onVisibilityChange)
  onScopeDispose(() => {
    disposed = true
    pause()
    document.removeEventListener('visibilitychange', onVisibilityChange)
  })

  return { active, refresh, pause, resume }
}
