<script setup lang="ts">
/**
 * File PICKER: a drop zone plus a real «Выбрать файл» button. It only selects and validates files
 * in the browser — it never uploads. The parent receives `select` (accepted files) and `reject`
 * (type/size problems) and does the upload itself.
 * Checks here (extension against `accept`, size against `maxSizeMb`) are a convenience for the user;
 * the server re-checks every upload by content (docs/api/07-files.md) and is the only authority.
 * Keyboard: the button is the single focus target; the drop area is a plain group, not a fake button.
 */
type Rejection = { file: File, reason: 'type' | 'size' }

const props = withDefaults(defineProps<{
  /** Same syntax as the input attribute: `.pdf,.jpg,.png`. MIME tokens (`image/*`) are tolerated. */
  accept: string
  maxSizeMb: number
  multiple?: boolean
  label: string
  hint?: string
  disabled?: boolean
}>(), {
  multiple: false,
  hint: undefined,
  disabled: false,
})

const emit = defineEmits<{
  select: [files: File[]]
  reject: [rejections: Rejection[]]
}>()

const { t } = useI18n()

const labelId = useId()
const hintId = useId()
const inputRef = useTemplateRef<HTMLInputElement>('input')

const rejected = ref<Rejection[]>([])
const dragDepth = ref(0)
const dragging = computed(() => dragDepth.value > 0 && !props.disabled)

const acceptTokens = computed(() => props.accept
  .split(',')
  .map(token => token.trim().toLowerCase())
  .filter(Boolean))

const matchesAccept = (file: File) => {
  if (acceptTokens.value.length === 0) {
    return true
  }
  const name = file.name.toLowerCase()
  const mime = file.type.toLowerCase()
  return acceptTokens.value.some((token) => {
    if (token.startsWith('.')) {
      return name.endsWith(token)
    }
    if (token.endsWith('/*')) {
      return mime.startsWith(token.slice(0, -1))
    }
    return token.includes('/') && mime === token
  })
}

const maxBytes = computed(() => props.maxSizeMb * 1024 * 1024)

const handleFiles = (picked: File[]) => {
  // The input already honours `multiple`, a drop does not: keep one file for a single-file zone.
  const files = props.multiple ? picked : picked.slice(0, 1)
  const accepted: File[] = []
  const problems: Rejection[] = []
  for (const file of files) {
    if (!matchesAccept(file)) {
      problems.push({ file, reason: 'type' })
    }
    else if (file.size > maxBytes.value) {
      problems.push({ file, reason: 'size' })
    }
    else {
      accepted.push(file)
    }
  }
  rejected.value = problems
  if (problems.length > 0) {
    emit('reject', problems)
  }
  if (accepted.length > 0) {
    emit('select', accepted)
  }
}

const openPicker = () => inputRef.value?.click()

const onInputChange = (event: Event) => {
  const input = event.target as HTMLInputElement
  handleFiles(Array.from(input.files ?? []))
  // Lets the user pick the same file again after fixing it.
  input.value = ''
}

const onDragEnter = () => {
  dragDepth.value += 1
}
const onDragLeave = () => {
  dragDepth.value = Math.max(0, dragDepth.value - 1)
}
const onDragOver = (event: DragEvent) => {
  if (event.dataTransfer) {
    event.dataTransfer.dropEffect = props.disabled ? 'none' : 'copy'
  }
}
const onDrop = (event: DragEvent) => {
  dragDepth.value = 0
  if (!props.disabled) {
    handleFiles(Array.from(event.dataTransfer?.files ?? []))
  }
}

const typesText = computed(() => acceptTokens.value.join(', '))
const reasonText = (rejection: Rejection) => (rejection.reason === 'type'
  ? t('ui.fileUpload.rejectedType', { name: rejection.file.name, types: typesText.value })
  : t('ui.fileUpload.rejectedSize', { name: rejection.file.name, max: props.maxSizeMb }))
</script>

<template>
  <div class="flex flex-col gap-3">
    <!-- preventDefault on dragover/drop always: otherwise the browser opens a dropped file and leaves the app. -->
    <div
      role="group"
      :aria-labelledby="labelId"
      :aria-describedby="props.hint ? hintId : undefined"
      :class="[
        'flex flex-col items-center gap-3 rounded-component border-2 border-dashed p-6 text-center transition-colors duration-short',
        dragging ? 'border-action bg-tint' : 'border-line-strong bg-canvas',
        props.disabled && 'opacity-50',
      ]"
      @dragenter.prevent="onDragEnter"
      @dragleave.prevent="onDragLeave"
      @dragover.prevent="onDragOver"
      @drop.prevent="onDrop"
    >
      <OIcon
        name="upload"
        tone="mint"
        :size="22"
      />
      <div class="flex max-w-prose flex-col gap-1">
        <p
          :id="labelId"
          class="text-sm font-semibold text-ink"
        >
          {{ props.label }}
        </p>
        <p
          v-if="props.hint"
          :id="hintId"
          class="text-sm text-muted"
        >
          {{ props.hint }}
        </p>
        <p class="text-xs text-muted">
          {{ $t('ui.fileUpload.limits', { types: typesText, max: props.maxSizeMb }) }}
        </p>
      </div>
      <OButton
        variant="secondary"
        icon-left="file"
        :disabled="props.disabled"
        @click="openPicker"
      >
        {{ props.multiple ? $t('ui.fileUpload.chooseMultiple') : $t('ui.fileUpload.choose') }}
      </OButton>
      <input
        ref="input"
        type="file"
        class="hidden"
        tabindex="-1"
        :accept="props.accept"
        :multiple="props.multiple"
        :disabled="props.disabled"
        @change="onInputChange"
      >
    </div>

    <OAlert
      v-if="rejected.length > 0"
      tone="error"
      :title="$t('ui.fileUpload.rejectedTitle')"
    >
      <ul class="flex list-disc flex-col gap-1 pl-4">
        <li
          v-for="(rejection, index) in rejected"
          :key="`${index}-${rejection.file.name}`"
        >
          {{ reasonText(rejection) }}
        </li>
      </ul>
    </OAlert>
  </div>
</template>
