<script setup lang="ts">
import { toApiError } from '~/utils/api-client'
import type { FileRef } from '~/utils/api-types-supplier'
import { IMAGE_ACCEPT, IMAGE_MAX_BYTES, ImageError, prepareProductImage } from '~/utils/image-compress'

/**
 * Photo of a product (D-32): pick or drop a picture, it is scaled down in the browser (1600 px, WEBP/JPEG),
 * checked (a picture, up to 2 MB), shown as a preview and uploaded with `upload`; the parent gets the `FileRef`
 * through `v-model`. Fetch gives no byte progress, so the upload is shown as a busy state. `busy` tells the parent
 * to hold its «Продолжить» until the file is on the server. The server re-checks type and size by content.
 * Keyboard: «Выбрать фото» is the one focus target (it also carries the field `id`); the drop area is a plain group.
 */
const props = withDefaults(defineProps<{
  modelValue?: FileRef | null
  /** Uploads one prepared file and returns its `FileRef` (`POST /api/organizations/{orgId}/files`). */
  upload: (file: File) => Promise<FileRef>
  /** Replaceable for tests; the default is the real downscale. */
  prepare?: (file: File) => Promise<File>
  id?: string
  describedBy?: string
  invalid?: boolean
  disabled?: boolean
}>(), {
  modelValue: null,
  prepare: prepareProductImage,
  id: undefined,
  describedBy: undefined,
  invalid: false,
  disabled: false,
})

const emit = defineEmits<{
  'update:modelValue': [value: FileRef | null]
  'busy': [value: boolean]
}>()

const { t } = useI18n()

type Phase = 'idle' | 'preparing' | 'uploading'
const phase = ref<Phase>('idle')
const problem = ref<'notImage' | 'tooLarge' | 'failed' | null>(null)
const localPreview = ref<string | null>(null)
const dragDepth = ref(0)
const inputRef = useTemplateRef<HTMLInputElement>('input')
let attempt = 0

const busy = computed(() => phase.value !== 'idle')
watch(busy, value => emit('busy', value))

const previewUrl = computed(() => localPreview.value ?? (props.modelValue ? `/api/files/${props.modelValue.id}/content` : null))
const dragging = computed(() => dragDepth.value > 0 && !props.disabled && !busy.value)
const maxMb = IMAGE_MAX_BYTES / 1024 / 1024

const dropPreview = () => {
  if (localPreview.value) {
    URL.revokeObjectURL(localPreview.value)
    localPreview.value = null
  }
}
onBeforeUnmount(dropPreview)

const handleFile = async (file: File | undefined) => {
  if (!file || props.disabled || busy.value) {
    return
  }
  attempt += 1
  const mine = attempt
  problem.value = null
  phase.value = 'preparing'
  try {
    const prepared = await props.prepare(file)
    if (mine !== attempt) {
      return
    }
    dropPreview()
    localPreview.value = URL.createObjectURL(prepared)
    phase.value = 'uploading'
    const uploaded = await props.upload(prepared)
    if (mine === attempt) {
      emit('update:modelValue', uploaded)
    }
  }
  catch (raised) {
    if (mine !== attempt) {
      return
    }
    if (raised instanceof ImageError) {
      problem.value = raised.problem
    }
    else {
      const { status } = toApiError(raised)
      problem.value = status === 413 ? 'tooLarge' : status === 415 ? 'notImage' : 'failed'
    }
    // The picture that did not reach the server is not the value of the field.
    dropPreview()
  }
  finally {
    if (mine === attempt) {
      phase.value = 'idle'
    }
  }
}

const remove = () => {
  attempt += 1
  phase.value = 'idle'
  problem.value = null
  dropPreview()
  emit('update:modelValue', null)
}

const openPicker = () => inputRef.value?.click()
const onChange = (event: Event) => {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  void handleFile(file)
}
const onDrop = (event: DragEvent) => {
  dragDepth.value = 0
  void handleFile(event.dataTransfer?.files?.[0])
}
const onDragOver = (event: DragEvent) => {
  if (event.dataTransfer) {
    event.dataTransfer.dropEffect = props.disabled || busy.value ? 'none' : 'copy'
  }
}

const problemText = computed(() => {
  switch (problem.value) {
    case 'notImage': return t('supplierCabinet.productImage.errors.notImage')
    case 'tooLarge': return t('supplierCabinet.productImage.errors.tooLarge', { max: maxMb })
    case 'failed': return t('supplierCabinet.productImage.errors.failed')
    default: return null
  }
})
const problemId = useId()
const describedByIds = computed(() => [props.describedBy, problemText.value ? problemId : undefined].filter(Boolean).join(' ') || undefined)
</script>

<template>
  <div class="flex min-w-0 flex-col gap-2">
    <div
      role="group"
      :aria-label="$t('supplierCabinet.productImage.group')"
      :aria-busy="busy"
      :class="[
        'flex min-w-0 flex-col items-center gap-3 rounded-component border-2 border-dashed p-4 text-center transition-colors duration-short',
        dragging ? 'border-action bg-tint' : props.invalid ? 'border-error bg-canvas' : 'border-line-strong bg-canvas',
        props.disabled && 'opacity-50',
      ]"
      @dragenter.prevent="dragDepth += 1"
      @dragleave.prevent="dragDepth = Math.max(0, dragDepth - 1)"
      @dragover.prevent="onDragOver"
      @drop.prevent="onDrop"
    >
      <div
        v-if="previewUrl"
        class="relative size-32 overflow-hidden rounded-field border border-line bg-surface"
      >
        <img
          :src="previewUrl"
          :alt="$t('supplierCabinet.productImage.preview')"
          class="size-full object-cover"
        >
        <div
          v-if="busy"
          class="absolute inset-0 flex items-center justify-center bg-surface/70"
        >
          <OSpinner />
        </div>
      </div>
      <p
        v-if="busy"
        class="text-sm text-muted"
        role="status"
      >
        {{ phase === 'preparing' ? $t('supplierCabinet.productImage.preparing') : $t('supplierCabinet.productImage.uploading') }}
      </p>
      <p
        v-else-if="props.modelValue"
        class="text-xs text-muted"
      >
        {{ $t('supplierCabinet.productImage.ready') }}
      </p>
      <p
        v-else
        class="text-sm text-muted"
      >
        {{ $t('supplierCabinet.productImage.empty') }}
      </p>

      <div class="flex flex-wrap items-center justify-center gap-2">
        <OButton
          :id="props.id"
          variant="secondary"
          size="sm"
          icon-left="upload"
          :loading="busy"
          :disabled="props.disabled"
          :aria-invalid="props.invalid || undefined"
          :aria-describedby="describedByIds"
          @click="openPicker"
        >
          {{ previewUrl ? $t('supplierCabinet.productImage.replace') : $t('supplierCabinet.productImage.choose') }}
        </OButton>
        <OButton
          v-if="previewUrl && !busy"
          variant="ghost"
          size="sm"
          @click="remove"
        >
          {{ $t('supplierCabinet.productImage.remove') }}
        </OButton>
      </div>
      <p class="text-xs text-muted">
        {{ $t('supplierCabinet.productImage.limits', { max: maxMb }) }}
      </p>
      <input
        ref="input"
        type="file"
        class="hidden"
        tabindex="-1"
        :accept="IMAGE_ACCEPT"
        :disabled="props.disabled"
        @change="onChange"
      >
    </div>
    <p
      v-if="problemText"
      :id="problemId"
      class="text-xs text-error"
      role="alert"
    >
      {{ problemText }}
    </p>
  </div>
</template>
