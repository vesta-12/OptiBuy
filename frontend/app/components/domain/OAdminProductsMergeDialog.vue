<script setup lang="ts">
import { toApiError } from '~/utils/api-client'
import type { AdminProduct } from '~/utils/api-types-admin'
import { brandsDiffer, mergeProducts, unitsDiffer, type AdminApi, type MergeItemResult } from '~/utils/admin-api'
import { adminProductName, sameBrand } from '~/utils/product-name'

/**
 * Merges SEVERAL selected products into one chosen card (D-34, F-OPS-04). The operator picks the main card (it keeps
 * its identity; the offers of the others move to it), sees how many offers each product has, and — when the brands
 * differ — must confirm it explicitly (`allowBrandMismatch`). Products with another base unit are explained: the
 * server refuses them (`UNIT_MISMATCH`). The calls run one after another, the result is shown per product.
 */
const open = defineModel<boolean>('open', { default: false })

const props = defineProps<{
  products: AdminProduct[]
  api: Pick<AdminApi, 'products'>
}>()

const emit = defineEmits<{ done: [] }>()

const { t, te } = useI18n()

const mainId = ref<string | null>(null)
const confirmed = ref(false)
const running = ref(false)
const progress = ref(0)
const results = ref<MergeItemResult[] | null>(null)

watch(open, (isOpen) => {
  if (isOpen) {
    // The card with the most offers is the natural main one.
    mainId.value = [...props.products].sort((a, b) => b.offersCount - a.offersCount)[0]?.id ?? null
    confirmed.value = false
    results.value = null
    progress.value = 0
  }
  else if (results.value) {
    emit('done')
  }
})

const main = computed(() => props.products.find(item => item.id === mainId.value) ?? null)
const others = computed(() => props.products.filter(item => item.id !== mainId.value))
const brandMismatch = computed(() => brandsDiffer(props.products, sameBrand))
const unitMismatch = computed(() => unitsDiffer(props.products))
const wrongUnit = computed(() => (main.value ? others.value.filter(item => item.baseUnit !== main.value!.baseUnit) : []))
const canRun = computed(() => Boolean(main.value) && others.value.length > 0 && (!brandMismatch.value || confirmed.value) && !running.value && results.value === null)
const totalOffers = computed(() => others.value.reduce((sum, item) => sum + item.offersCount, 0))
const brandText = (brand: string | null): string => brand?.trim() || t('admin.moderation.merge.noBrand')

const run = async () => {
  if (!main.value || !canRun.value) {
    return
  }
  running.value = true
  progress.value = 0
  try {
    results.value = await mergeProducts(
      props.api.products.merge,
      main.value,
      others.value.map(item => ({ id: item.id, version: item.version })),
      { allowBrandMismatch: brandMismatch.value && confirmed.value, onProgress: (done) => { progress.value = done } },
      (raised) => {
        const error = toApiError(raised)
        return { code: error.code, status: error.status }
      },
    )
  }
  finally {
    running.value = false
  }
}

const nameOf = (id: string): string => {
  const found = props.products.find(item => item.id === id)
  return found ? adminProductName(found) : id
}
const errorText = (item: Extract<MergeItemResult, { ok: false }>): string => {
  if (item.status === 0) {
    return t('errors.network')
  }
  return te(`admin.catalog.merge.errors.${item.code}`) ? t(`admin.catalog.merge.errors.${item.code}`) : t('admin.catalog.merge.errors.UNKNOWN')
}
const failedCount = computed(() => results.value?.filter(item => !item.ok).length ?? 0)
</script>

<template>
  <ODialog
    v-model:open="open"
    size="lg"
    :title="$t('admin.catalog.merge.title')"
    :description="results ? undefined : $t('admin.catalog.merge.description', { count: props.products.length })"
  >
    <div
      v-if="results"
      class="flex min-w-0 flex-col gap-3"
      data-testid="merge-results"
    >
      <OAlert
        :tone="failedCount === 0 ? 'success' : 'warn'"
        role="status"
      >
        {{ failedCount === 0 ? $t('admin.catalog.merge.allDone') : $t('admin.catalog.merge.someFailed', { failed: failedCount, total: results.length }) }}
      </OAlert>
      <ul class="flex flex-col gap-2">
        <li
          v-for="item in results"
          :key="item.productId"
          class="flex min-w-0 items-start gap-2 text-sm"
        >
          <OIcon
            :name="item.ok ? 'checkcircle' : 'circlealert'"
            :size="18"
            :class="item.ok ? 'shrink-0 text-success' : 'shrink-0 text-error'"
          />
          <span class="min-w-0 wrap-break-word">
            <strong>{{ nameOf(item.productId) }}</strong>:
            <template v-if="item.ok">{{ $t('admin.catalog.merge.moved', { count: item.movedOffers }) }}</template>
            <template v-else>{{ errorText(item) }}</template>
          </span>
        </li>
      </ul>
    </div>
    <div
      v-else
      class="flex min-w-0 flex-col gap-4"
    >
      <fieldset class="flex min-w-0 flex-col gap-2">
        <legend class="mb-1 text-sm font-semibold text-ink">
          {{ $t('admin.catalog.merge.pickMain') }}
        </legend>
        <button
          v-for="product in props.products"
          :key="product.id"
          type="button"
          :aria-pressed="mainId === product.id"
          :class="[
            'flex w-full min-w-0 flex-col gap-1 rounded-field border p-3 text-left transition-colors duration-short focus-visible:outline-2 focus-visible:outline-focus',
            mainId === product.id ? 'border-action bg-tint' : 'border-line bg-surface hover:bg-tint',
          ]"
          @click="mainId = product.id"
        >
          <span class="flex min-w-0 items-center gap-2">
            <OIcon
              v-if="mainId === product.id"
              name="checkcircle"
              :size="18"
              class="shrink-0 text-action"
            />
            <span class="min-w-0 text-sm font-semibold wrap-break-word text-ink">{{ adminProductName(product) }}</span>
          </span>
          <span class="flex flex-wrap gap-1.5">
            <OBadge
              size="sm"
              icon="basket"
              :tone="product.offersCount > 0 ? 'info' : 'neutral'"
            >{{ $t('admin.moderation.offers', { count: product.offersCount }) }}</OBadge>
            <OBadge size="sm">{{ $t('admin.catalog.merge.brand', { brand: brandText(product.brand) }) }}</OBadge>
            <OBadge size="sm">{{ $t(`admin.catalog.units.${product.baseUnit}`) }}</OBadge>
          </span>
        </button>
      </fieldset>

      <OAlert
        v-if="main"
        tone="info"
      >
        {{ $t('admin.catalog.merge.effect', { to: adminProductName(main), count: others.length, offers: totalOffers }) }}
      </OAlert>
      <OAlert
        v-if="unitMismatch && wrongUnit.length"
        tone="warn"
        data-testid="merge-unit-warning"
      >
        {{ $t('admin.catalog.merge.unitMismatch', { names: wrongUnit.map(adminProductName).join(', ') }) }}
      </OAlert>
      <div
        v-if="brandMismatch"
        class="flex min-w-0 flex-col gap-3"
      >
        <OAlert
          tone="warn"
          data-testid="merge-brand-warning"
        >
          {{ $t('admin.catalog.merge.brandMismatch') }}
        </OAlert>
        <OCheckbox
          v-model="confirmed"
          :label="$t('admin.catalog.merge.confirmBrands')"
        />
      </div>
      <p
        v-if="running"
        class="text-sm text-muted"
        role="status"
      >
        {{ $t('admin.catalog.merge.progress', { done: progress, total: others.length }) }}
      </p>
    </div>
    <template #footer>
      <template v-if="results">
        <OButton @click="open = false">
          {{ $t('admin.accountForm.done') }}
        </OButton>
      </template>
      <template v-else>
        <OButton
          variant="secondary"
          @click="open = false"
        >
          {{ $t('admin.common.cancel') }}
        </OButton>
        <OButton
          icon-left="compare"
          :disabled="!canRun"
          :loading="running"
          @click="run"
        >
          {{ $t('admin.catalog.merge.submit', { count: others.length }) }}
        </OButton>
      </template>
    </template>
  </ODialog>
</template>
