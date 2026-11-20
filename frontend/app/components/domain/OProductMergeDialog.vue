<script setup lang="ts">
import { useDebounceFn } from '@vueuse/core'
import { toApiError } from '~/utils/api-client'
import type { AdminProduct, ProductMergeResult } from '~/utils/api-types-admin'
import { SEARCH_MIN_CHARS, type AdminProductApi } from '~/utils/product-api'
import { adminProductName, sameBrand } from '~/utils/product-name'

/**
 * «Привязать к существующему» (D-32, F-OPS-04): the operator looks for a VERIFIED product, picks it and merges the
 * product under review into it — the offers move to the picked product and become visible to cafes. `merge` is not
 * idempotent: it carries the `version` of the source and answers with codes that are shown here as words.
 */
const props = withDefaults(defineProps<{
  source: AdminProduct | null
  api: Pick<AdminProductApi, 'list' | 'merge'>
  categoryName?: (id: string) => string | null
  debounceMs?: number
}>(), {
  categoryName: () => null,
  debounceMs: 350,
})

const open = defineModel<boolean>('open', { default: false })

const emit = defineEmits<{
  merged: [result: ProductMergeResult]
  /** The product changed under the operator (or is gone): the queue must be reloaded. */
  stale: []
}>()

const { t, te } = useI18n()

const query = ref('')
const results = shallowRef<AdminProduct[] | null>(null)
const searching = ref(false)
const searchFailed = ref(false)
const selected = ref<AdminProduct | null>(null)
const merging = ref(false)
const errorText = ref<string | null>(null)
let ticket = 0

const trimmed = computed(() => query.value.trim())
const tooShort = computed(() => trimmed.value.length > 0 && trimmed.value.length < SEARCH_MIN_CHARS)

const runSearch = async (text: string) => {
  ticket += 1
  const mine = ticket
  if (text.length < SEARCH_MIN_CHARS) {
    results.value = null
    searching.value = false
    searchFailed.value = false
    return
  }
  searching.value = true
  searchFailed.value = false
  try {
    const page = await props.api.list({ q: text, reviewStatus: 'VERIFIED', size: 8, sort: 'name' })
    if (mine === ticket) {
      // The product under review is never offered as its own target.
      results.value = page.items.filter(item => item.id !== props.source?.id)
    }
  }
  catch {
    if (mine === ticket) {
      results.value = null
      searchFailed.value = true
    }
  }
  finally {
    if (mine === ticket) {
      searching.value = false
    }
  }
}
const debounced = useDebounceFn((text: string) => runSearch(text), () => props.debounceMs)
watch(trimmed, (text) => {
  if (text.length < SEARCH_MIN_CHARS) {
    void runSearch(text)
  }
  else {
    void debounced(text)
  }
})

// Every opening starts clean: another product, another search.
watch(open, (isOpen) => {
  if (isOpen) {
    query.value = ''
    results.value = null
    selected.value = null
    errorText.value = null
    searchFailed.value = false
    ticket += 1
  }
})

const STALE_CODES = ['CONCURRENT_MODIFICATION', 'ARCHIVED_REFERENCE', 'NOT_FOUND']

const messageFor = (code: string, status: number): string => {
  if (te(`admin.moderation.merge.errors.${code}`)) {
    return t(`admin.moderation.merge.errors.${code}`)
  }
  return status === 0 ? t('errors.network') : t('admin.moderation.merge.errors.UNKNOWN')
}

const merge = async () => {
  if (!props.source || !selected.value || merging.value) {
    return
  }
  merging.value = true
  errorText.value = null
  try {
    const result = await props.api.merge(props.source.id, selected.value.id, props.source.version)
    open.value = false
    emit('merged', result)
  }
  catch (raised) {
    const error = toApiError(raised)
    errorText.value = messageFor(error.code, error.status)
    if (STALE_CODES.includes(error.code)) {
      emit('stale')
    }
  }
  finally {
    merging.value = false
  }
}

// D-34: the brand is part of the name; the details line keeps the category.
const details = (product: AdminProduct): string => props.categoryName(product.categoryId) ?? ''

/** Different brands are different products: the operator is warned, the server still decides (`BRAND_MISMATCH`). */
const brandsDiffer = computed(() => Boolean(props.source && selected.value) && !sameBrand(props.source?.brand, selected.value?.brand))
const brandText = (brand: string | null | undefined): string => brand?.trim() || t('admin.moderation.merge.noBrand')
</script>

<template>
  <ODialog
    v-model:open="open"
    size="lg"
    :title="$t('admin.moderation.merge.title')"
    :description="props.source ? $t('admin.moderation.merge.description', { name: adminProductName(props.source) }) : undefined"
  >
    <div class="flex min-w-0 flex-col gap-4">
      <OInput
        v-model="query"
        type="search"
        icon-left="search"
        clearable
        autocomplete="off"
        :label="$t('admin.moderation.merge.search')"
        :placeholder="$t('admin.moderation.merge.searchPlaceholder')"
        :hint="tooShort ? $t('admin.moderation.merge.tooShort', { min: SEARCH_MIN_CHARS }) : $t('admin.moderation.merge.searchHint')"
      />

      <div
        aria-live="polite"
        class="flex min-w-0 flex-col gap-2"
      >
        <div
          v-if="searching && results === null"
          class="flex flex-col gap-2"
          aria-busy="true"
        >
          <OSkeleton
            v-for="index in 3"
            :key="index"
            shape="block"
            height="3.5rem"
          />
          <p
            class="sr-only"
            role="status"
          >
            {{ $t('common.loading') }}
          </p>
        </div>
        <OAlert
          v-else-if="searchFailed"
          tone="error"
          :title="$t('admin.common.errorTitle')"
        >
          {{ $t('admin.moderation.merge.searchFailed') }}
          <template #actions>
            <OButton
              variant="secondary"
              size="sm"
              icon-left="refresh"
              @click="runSearch(trimmed)"
            >
              {{ $t('admin.common.retry') }}
            </OButton>
          </template>
        </OAlert>
        <template v-else-if="results !== null">
          <p
            v-if="results.length === 0"
            class="text-sm text-muted"
          >
            {{ $t('admin.moderation.merge.nothingFound', { query: trimmed }) }}
          </p>
          <ul
            v-else
            class="flex flex-col gap-2"
            :aria-label="$t('admin.moderation.merge.results')"
          >
            <li
              v-for="product in results"
              :key="product.id"
            >
              <button
                type="button"
                :aria-pressed="selected?.id === product.id"
                :class="[
                  'flex w-full min-w-0 items-center gap-3 rounded-field border p-2.5 text-left transition-colors duration-short focus-visible:outline-2 focus-visible:outline-focus',
                  selected?.id === product.id ? 'border-action bg-tint' : 'border-line bg-surface hover:bg-tint',
                ]"
                @click="selected = product"
              >
                <span class="flex size-10 shrink-0 items-center justify-center overflow-hidden rounded-field border border-line bg-canvas text-muted">
                  <img
                    v-if="product.imageUrl"
                    :src="product.imageUrl"
                    alt=""
                    loading="lazy"
                    class="size-full object-cover"
                  >
                  <OIcon
                    v-else
                    name="package"
                    :size="18"
                  />
                </span>
                <span class="flex min-w-0 flex-1 flex-col">
                  <span class="text-sm font-semibold wrap-break-word text-ink">{{ adminProductName(product) }}</span>
                  <span
                    v-if="details(product)"
                    class="text-xs wrap-break-word text-muted"
                  >{{ details(product) }}</span>
                </span>
                <OIcon
                  v-if="selected?.id === product.id"
                  name="checkcircle"
                  :size="18"
                  class="shrink-0 text-action"
                />
              </button>
            </li>
          </ul>
        </template>
      </div>

      <OAlert
        v-if="selected"
        tone="info"
      >
        {{ $t('admin.moderation.merge.effect', { from: props.source ? adminProductName(props.source) : '', to: adminProductName(selected), count: props.source?.offersCount ?? 0 }) }}
      </OAlert>
      <dl
        v-if="selected && props.source"
        data-testid="merge-brands"
        class="grid grid-cols-1 gap-2 rounded-field border border-line bg-canvas p-3 text-sm sm:grid-cols-2"
      >
        <div class="min-w-0">
          <dt class="text-xs text-muted">
            {{ $t('admin.moderation.merge.brandFrom') }}
          </dt>
          <dd class="font-semibold wrap-break-word text-ink">
            {{ brandText(props.source.brand) }}
          </dd>
        </div>
        <div class="min-w-0">
          <dt class="text-xs text-muted">
            {{ $t('admin.moderation.merge.brandTo') }}
          </dt>
          <dd class="font-semibold wrap-break-word text-ink">
            {{ brandText(selected.brand) }}
          </dd>
        </div>
      </dl>
      <OAlert
        v-if="brandsDiffer"
        tone="warn"
        data-testid="merge-brand-warning"
      >
        {{ $t('admin.moderation.merge.brandMismatch') }}
      </OAlert>
      <OAlert
        v-if="errorText"
        tone="error"
        :title="$t('admin.moderation.merge.failedTitle')"
      >
        {{ errorText }}
      </OAlert>
    </div>
    <template #footer>
      <OButton
        variant="secondary"
        @click="open = false"
      >
        {{ $t('admin.common.cancel') }}
      </OButton>
      <OButton
        icon-left="compare"
        :disabled="!selected"
        :loading="merging"
        @click="merge"
      >
        {{ $t('admin.moderation.merge.submit') }}
      </OButton>
    </template>
  </ODialog>
</template>
