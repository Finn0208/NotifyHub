<script setup>
import { computed, reactive, ref } from 'vue'
import Button from 'primevue/button'
import Dialog from 'primevue/dialog'
import InputText from 'primevue/inputtext'
import Message from 'primevue/message'
import Textarea from 'primevue/textarea'
import { createTemplate, getTemplate, updateTemplate } from '@/api/templates'
import FormField from '@/components/FormField.vue'
import { useConfirmDialog } from '@/composables/useConfirmDialog'
import { useAuthStore } from '@/stores/auth'
import { errorMessage, toFormErrors } from '@/utils/errors'
import { SENDERS } from '@/utils/roles'
import { ACTIVE, ARCHIVED } from '@/utils/templates'

const CONTENT_HINT = '變數寫成 {{name}}，名稱限英文字母、數字、底線，且以字母開頭。'

const props = defineProps({
  /** 新增時為 null。 */
  id: { type: Number, default: null },
})
/** outdated：發現模板已被他人改變，列表需要重新讀取。 */
const emit = defineEmits(['close', 'saved', 'outdated'])

const auth = useAuthStore()
const confirm = useConfirmDialog()

const form = reactive({ name: '', content: '' })
/** 後端目前的內容，用來判斷是否有未儲存的修改，以及儲存時要帶的 version。 */
const saved = ref(props.id === null ? { name: '', content: '' } : null)
/** 每次版本衝突並重新載入後，保留使用者當時輸入的內容供複製，舊的在前。 */
const drafts = ref([])
const errors = ref({ fields: {}, form: null })
const loading = ref(false)
const loadError = ref(null)
const submitting = ref(false)
const conflict = ref(false)
const archived = ref(false)

const canEdit = computed(() => SENDERS.includes(auth.role))
const readonly = computed(() => archived.value || !canEdit.value)
const dirty = computed(() => !!saved.value && !sameContent(form, saved.value))

if (props.id !== null) load()

function sameContent(a, b) {
  return a.name === b.name && a.content === b.content
}

/** 開啟時讀取最新內容，不使用列表的舊資料；版本衝突後也以此重新載入。 */
async function load() {
  if (loading.value) return
  loading.value = true
  loadError.value = null
  try {
    const latest = await getTemplate(props.id)
    if (conflict.value || latest.status === ARCHIVED) emit('outdated')
    if (latest.status === ARCHIVED) {
      archived.value = true
      // 已有輸入時留在原本的欄位供複製
      if (!saved.value) Object.assign(form, { name: latest.name, content: latest.content })
      saved.value ??= latest
    } else {
      if (dirty.value) keepDraft(latest)
      saved.value = latest
      Object.assign(form, { name: latest.name, content: latest.content })
    }
    conflict.value = false
    errors.value = { fields: {}, form: null }
  } catch (error) {
    loadError.value = errorMessage(error)
  } finally {
    loading.value = false
  }
}

/** 與最新內容或已保留的內容相同時，不需要再保留一份。 */
function keepDraft(latest) {
  if ([latest, ...drafts.value].some((kept) => sameContent(form, kept))) return
  drafts.value.push({ ...form })
}

async function submit() {
  if (submitting.value || loading.value || conflict.value || readonly.value) return
  submitting.value = true
  errors.value = { fields: {}, form: null }
  try {
    if (props.id === null) await createTemplate(form)
    else await updateTemplate(props.id, { ...form, version: saved.value.version })
    emit('saved')
  } catch (error) {
    handleSaveError(error)
  } finally {
    submitting.value = false
  }
}

function handleSaveError(error) {
  if (error.code === 'VERSION_CONFLICT') {
    conflict.value = true
  } else if (error.code === 'INVALID_STATE') {
    // 修改時只有已封存會回 INVALID_STATE
    archived.value = true
    emit('outdated')
  } else if (error.code === 'DUPLICATE_NAME') {
    errors.value = { fields: { name: errorMessage(error) }, form: null }
  } else {
    errors.value = toFormErrors(error, ['name', 'content'])
  }
}

function requestClose() {
  // 確認視窗開啟時按 Esc，這個對話框也會收到
  if (submitting.value || confirm.isOpen()) return
  if (!dirty.value && drafts.value.length === 0) {
    emit('close')
    return
  }
  confirm.open({
    header: '放棄未儲存的內容',
    message: '輸入的內容尚未儲存，關閉後無法復原。確定要關閉？',
    acceptLabel: '放棄並關閉',
    rejectLabel: '繼續編輯',
    accept: () => emit('close'),
  })
}
</script>

<template>
  <Dialog
    visible
    :header="id === null ? '新增模板' : '修改模板'"
    modal
    :closable="!submitting"
    :close-on-escape="!submitting"
    :draggable="false"
    :style="{ width: '40rem' }"
    @update:visible="requestClose"
  >
    <form class="form" @submit.prevent="submit">
      <Message v-if="!canEdit" severity="warn">
        您已沒有修改模板的權限，無法儲存。輸入的內容仍可複製。
      </Message>
      <Message v-else-if="archived" severity="warn">
        模板已封存，不可修改。輸入的內容仍可複製。
      </Message>
      <Message v-else-if="conflict" severity="warn">
        <p class="notice">
          模板已被他人修改，請重新載入最新內容。您輸入的內容會保留在下方，不會遺失。
        </p>
        <Button
          label="重新載入"
          icon="pi pi-refresh"
          size="small"
          :loading="loading"
          @click="load"
        />
      </Message>
      <Message v-else-if="errors.form" severity="error">{{ errors.form }}</Message>

      <Message v-if="loadError" severity="error">{{ loadError }}</Message>
      <Button
        v-if="loadError && !saved"
        label="重試"
        icon="pi pi-refresh"
        severity="secondary"
        :loading="loading"
        @click="load"
      />
      <p v-else-if="!saved">載入中…</p>

      <template v-if="saved">
        <Message v-if="saved.status === ACTIVE && !readonly && !conflict" severity="info">
          這個模板啟用中：之後的發送會使用新內容，已建立的訊息不受影響。
        </Message>
        <FormField id="name" label="名稱" :error="errors.fields.name">
          <InputText
            id="name"
            v-model="form.name"
            maxlength="100"
            autocomplete="off"
            :readonly="readonly"
            :invalid="!!errors.fields.name"
            required
          />
        </FormField>
        <FormField id="content" label="內容" :error="errors.fields.content" :hint="CONTENT_HINT">
          <Textarea
            id="content"
            v-model="form.content"
            rows="6"
            maxlength="1000"
            :readonly="readonly"
            :invalid="!!errors.fields.content"
            required
          />
        </FormField>

        <section v-if="drafts.length > 0" class="draft" aria-label="您先前輸入的內容">
          <p class="notice">
            上方已換成最新內容。以下是您先前輸入、尚未儲存的內容，可複製需要的部分：
          </p>
          <template v-for="(draft, index) in drafts" :key="index">
            <FormField :id="`draftName${index + 1}`" :label="`第 ${index + 1} 次輸入的名稱`">
              <InputText :id="`draftName${index + 1}`" :model-value="draft.name" readonly />
            </FormField>
            <FormField :id="`draftContent${index + 1}`" :label="`第 ${index + 1} 次輸入的內容`">
              <Textarea
                :id="`draftContent${index + 1}`"
                :model-value="draft.content"
                rows="4"
                readonly
              />
            </FormField>
          </template>
        </section>
      </template>

      <div class="buttons">
        <Button
          label="關閉"
          severity="secondary"
          outlined
          :disabled="submitting"
          @click="requestClose"
        />
        <Button
          type="submit"
          :label="id === null ? '存成草稿' : '儲存'"
          :loading="submitting"
          :disabled="!saved || loading || conflict || readonly"
        />
      </div>
    </form>
  </Dialog>
</template>

<style scoped>
.form,
.draft {
  display: flex;
  flex-direction: column;
  gap: 1rem;
}

.draft {
  padding: 1rem;
  border-radius: 0.5rem;
  background: var(--p-surface-100);
}

.notice {
  margin: 0;
}

.notice + button {
  margin-top: 0.5rem;
}

.buttons {
  display: flex;
  justify-content: flex-end;
  gap: 0.75rem;
}
</style>
