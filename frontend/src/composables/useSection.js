import { onScopeDispose, reactive, ref, shallowRef } from 'vue'

/**
 * 畫面上獨立讀取的區塊，由 SectionContent 顯示。重新讀取時先清除舊資料，
 * 避免讀取中或失敗時把舊結果當成新條件的結果。
 *
 * @param {(...args: any[]) => Promise<any>} read
 */
export function useSection(read) {
  const data = shallowRef(null)
  const error = ref(null)
  const loading = ref(false)
  let latest = 0

  /** 清除結果，還沒回來的讀取也作廢。 */
  function clear() {
    latest++
    data.value = null
    error.value = null
    loading.value = false
  }

  async function load(...args) {
    clear()
    const current = latest
    loading.value = true
    try {
      const loaded = await read(...args)
      // 較晚回來的舊回應不可覆蓋新結果
      if (current !== latest) return
      data.value = loaded
    } catch (caught) {
      if (current !== latest) return
      error.value = caught
    }
    loading.value = false
  }

  onScopeDispose(clear)

  return reactive({ data, error, loading, load, clear })
}
