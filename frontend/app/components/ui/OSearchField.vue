<script setup lang="ts">
import { useDebounceFn } from '@vueuse/core'
import {
  ComboboxAnchor,
  ComboboxContent,
  ComboboxInput,
  ComboboxItem,
  ComboboxPortal,
  ComboboxRoot,
  ComboboxViewport,
} from 'reka-ui'
import { fieldSurface, joinIds, splitFieldAttrs, type SearchItem } from '~/utils/forms'
import { cn } from '~/utils/variants'

/**
 * Catalogue search on Reka `Combobox*` (search icon, clear button, results panel like the UI kit
 * `.search-results`). It never searches by itself: it emits a debounced (250 ms) `search` with the
 * trimmed query and shows the `items` the parent passes back — internal catalogue only, no internet.
 * `select` fires with the chosen item (the input then shows its label). With `actionLabel`, an
 * extra row appears when nothing is found and emits `action` (C-03: «Добавить свою позицию»).
 */
defineOptions({ inheritAttrs: false })

const ACTION_VALUE = '__action__'
const SEARCH_DEBOUNCE_MS = 250

const props = withDefaults(defineProps<{
  items: SearchItem[]
  loading?: boolean
  emptyText?: string
  placeholder?: string
  /** Label of the «not found → add your own» row; the row is hidden when omitted. */
  actionLabel?: string
  disabled?: boolean
  invalid?: boolean
  id?: string
  describedBy?: string
  label?: string
  hint?: string
  error?: string
}>(), {
  emptyText: undefined,
  placeholder: undefined,
  actionLabel: undefined,
  id: undefined,
  describedBy: undefined,
  label: undefined,
  hint: undefined,
  error: undefined,
})

const emit = defineEmits<{
  search: [query: string]
  select: [item: SearchItem]
  action: [query: string]
}>()

const query = ref('')
const open = ref(false)
// True between a keystroke and the debounced `search` emit: results are not known yet.
const pending = ref(false)

const hasQuery = computed(() => query.value.trim().length > 0)
const panelOpen = computed(() => open.value && hasQuery.value)
const searching = computed(() => props.loading || pending.value)
const showLoading = computed(() => searching.value && props.items.length === 0)
const showEmpty = computed(() => !searching.value && props.items.length === 0)

const emitSearch = useDebounceFn((value: string) => {
  pending.value = false
  emit('search', value)
}, SEARCH_DEBOUNCE_MS)

const onInput = (event: Event) => {
  const value = (event.target as HTMLInputElement).value.trim()
  pending.value = value.length > 0
  emitSearch(value)
}

const onSelect = (item: SearchItem) => {
  query.value = item.label
  pending.value = false
  emit('select', item)
}

const onAction = () => emit('action', query.value.trim())

const clear = (inputId: string) => {
  query.value = ''
  open.value = false
  pending.value = false
  emitSearch('')
  document.getElementById(inputId)?.focus()
}

// New results replace the old list: move the highlight to the first row so Enter picks it.
const combobox = useTemplateRef<{ highlightFirstItem?: () => void }>('combobox')
watch(() => props.items, async () => {
  if (!panelOpen.value) {
    return
  }
  await nextTick()
  combobox.value?.highlightFirstItem?.()
})

const surface = (invalid: boolean) => cn(
  fieldSurface({ invalid: invalid || props.invalid, disabled: props.disabled }),
  invalid || props.invalid ? '' : 'bg-canvas',
)
const rowClass = 'flex cursor-pointer items-center gap-3 rounded-lg px-3 py-2.5 text-sm text-ink outline-hidden select-none data-highlighted:bg-mint'
</script>

<template>
  <OFieldShell
    v-bind="splitFieldAttrs($attrs).root"
    :id="props.id"
    v-slot="shell"
    :label="props.label"
    :hint="props.hint"
    :error="props.error"
  >
    <ComboboxRoot
      ref="combobox"
      ignore-filter
      open-on-click
      :open="panelOpen"
      :disabled="props.disabled"
      :reset-search-term-on-blur="false"
      :reset-search-term-on-select="false"
      @update:open="open = $event"
    >
      <ComboboxAnchor :class="surface(shell.invalid)">
        <OIcon
          name="search"
          :size="18"
          class="text-muted"
        />
        <ComboboxInput
          v-bind="splitFieldAttrs($attrs).control"
          :id="shell.id"
          v-model="query"
          :placeholder="props.placeholder"
          :aria-invalid="shell.invalid || props.invalid ? 'true' : undefined"
          :aria-describedby="joinIds(shell.describedBy, props.describedBy)"
          class="min-w-0 flex-1 bg-transparent py-2.5 text-sm text-ink outline-hidden placeholder:text-muted [&::-webkit-search-cancel-button]:appearance-none"
          @input="onInput"
        />
        <OIcon
          v-if="props.loading"
          name="loader"
          :size="16"
          class="animate-spin text-muted"
        />
        <button
          v-else-if="query"
          type="button"
          :aria-label="$t('common.clear')"
          class="-mr-2 inline-flex size-8 shrink-0 items-center justify-center rounded-full text-muted hover:bg-tint hover:text-ink"
          @click="clear(shell.id)"
        >
          <OIcon
            name="x"
            :size="16"
          />
        </button>
      </ComboboxAnchor>
      <ComboboxPortal>
        <ComboboxContent
          position="popper"
          :side-offset="6"
          :aria-busy="props.loading ? 'true' : undefined"
          class="z-50 max-h-(--reka-combobox-content-available-height) w-(--reka-combobox-trigger-width) overflow-hidden rounded-field border border-line bg-surface shadow-lift"
        >
          <ComboboxViewport class="max-h-72 overflow-y-auto p-1">
            <ComboboxItem
              v-for="item in props.items"
              :key="item.value"
              :value="item.value"
              :class="rowClass"
              @select="onSelect(item)"
            >
              <OIcon
                v-if="item.icon"
                :name="item.icon"
                :size="18"
                class="text-action"
              />
              <span class="min-w-0 flex-1">
                <span class="block truncate">{{ item.label }}</span>
                <span
                  v-if="item.description"
                  class="block truncate text-xs text-muted"
                >{{ item.description }}</span>
              </span>
              <OIcon
                name="arrow"
                :size="16"
                class="text-muted"
              />
            </ComboboxItem>
            <p
              v-if="showLoading"
              class="px-3 py-3 text-xs text-muted"
            >
              {{ $t('common.loading') }}
            </p>
            <template v-else-if="showEmpty">
              <p class="px-3 py-3 text-xs text-muted">
                {{ props.emptyText ?? $t('forms.search.empty') }}
              </p>
              <ComboboxItem
                v-if="props.actionLabel"
                :value="ACTION_VALUE"
                :class="rowClass"
                @select="onAction"
              >
                <OIcon
                  name="plus"
                  :size="18"
                  class="text-action"
                />
                <span class="min-w-0 flex-1 truncate">{{ props.actionLabel }}</span>
              </ComboboxItem>
            </template>
          </ComboboxViewport>
        </ComboboxContent>
      </ComboboxPortal>
    </ComboboxRoot>
  </OFieldShell>
</template>
