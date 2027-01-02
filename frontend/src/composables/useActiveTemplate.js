import { reactive, ref, watch } from 'vue'
import { getTemplate, listTemplates } from '@/api/templates'
import { errorMessage } from '@/utils/errors'
import { ACTIVE } from '@/utils/templates'

const PAGE_SIZE = 100

/** 發送畫面選擇的模板：列出所有啟用中的模板，選取後再讀取最新的內容與變數。 */
export function useActiveTemplate() {
  const templates = ref([])
  const templatesLoading = ref(false)
  const templatesError = ref(null)

  const templateId = ref(null)
  const template = ref(null)
  const templateError = ref(null)

  let latest = 0

  watch(
    templateId,
    () => {
      template.value = null
      loadTemplate()
    },
    { flush: 'sync' },
  )

  async function loadTemplates() {
    templatesLoading.value = true
    templatesError.value = null
    try {
      const loaded = new Map()
      for (let page = 0; ; page++) {
        const { items, totalItems } = await listTemplates({ status: ACTIVE, page, size: PAGE_SIZE })
        items.forEach((item) => loaded.set(item.id, item))
        if (items.length === 0 || (page + 1) * PAGE_SIZE >= totalItems) break
      }
      templates.value = [...loaded.values()]
      if (!loaded.has(templateId.value)) templateId.value = null
    } catch (error) {
      templatesError.value = errorMessage(error)
    } finally {
      templatesLoading.value = false
    }
  }

  /** 讀取最新的內容與變數，不使用選單的舊內容。 */
  async function loadTemplate() {
    const current = ++latest
    templateError.value = null
    if (templateId.value === null) return
    try {
      const loaded = await getTemplate(templateId.value)
      if (current === latest) template.value = loaded
    } catch (error) {
      if (current === latest) templateError.value = errorMessage(error)
    }
  }

  loadTemplates()

  return reactive({
    templates,
    templatesLoading,
    templatesError,
    templateId,
    template,
    templateError,
    loadTemplates,
    loadTemplate,
  })
}
