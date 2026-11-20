<script setup lang="ts">
/**
 * «Сохранить корзину» / «Переименовать» (D-33): a purchase is saved under the user's own title (1–80
 * characters). `submit` returns a Promise so the button shows its loading state until the server answers.
 */
const open = defineModel<boolean>('open', { default: false })

const props = withDefaults(defineProps<{
  initialTitle: string
  /** `rename` changes the wording of the heading and the button only. */
  mode?: 'save' | 'rename'
  submit: (title: string) => Promise<void>
}>(), { mode: 'save' })

const { t } = useI18n()
const title = ref(props.initialTitle)
const touched = ref(false)

watch(open, (isOpen) => {
  if (isOpen) {
    title.value = props.initialTitle
    touched.value = false
  }
})

const trimmed = computed(() => title.value.trim())
const error = computed(() => {
  if (!touched.value) {
    return undefined
  }
  if (trimmed.value.length === 0) {
    return t('purchasePages.saved.dialog.required')
  }
  return trimmed.value.length > 80 ? t('purchasePages.saved.dialog.tooLong') : undefined
})

const confirm = async (): Promise<void> => {
  touched.value = true
  if (trimmed.value.length === 0 || trimmed.value.length > 80) {
    return
  }
  await props.submit(trimmed.value)
  open.value = false
}
</script>

<template>
  <ODialog
    v-model:open="open"
    size="sm"
    :title="props.mode === 'save' ? $t('purchasePages.saved.dialog.saveTitle') : $t('purchasePages.saved.dialog.renameTitle')"
    :description="$t('purchasePages.saved.dialog.description')"
  >
    <form
      class="flex flex-col gap-3"
      @submit.prevent="confirm"
    >
      <OInput
        v-model="title"
        :label="$t('purchasePages.saved.dialog.label')"
        :error="error"
        required
        @blur="touched = true"
      />
    </form>
    <template #footer>
      <OButton
        variant="ghost"
        @click="open = false"
      >
        {{ $t('purchasePages.saved.dialog.cancel') }}
      </OButton>
      <OButton @click="confirm">
        {{ props.mode === 'save' ? $t('purchasePages.saved.dialog.save') : $t('purchasePages.saved.dialog.rename') }}
      </OButton>
    </template>
  </ODialog>
</template>
