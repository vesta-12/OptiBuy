<script setup lang="ts">
import type { AdminProduct } from '~/utils/api-types-admin'
import type { Page } from '~/utils/api-types-supplier'
import { formatDate } from '~/utils/format'
import { adminProductName } from '~/utils/product-name'
import type { AdminProductApi } from '~/utils/product-api'

/**
 * Queue of products created by suppliers and not yet reviewed (D-32, F-OPS-01, F-OPS-04): oldest first. For each
 * product the operator decides: «Отдельный товар» (`verify`) or «Привязать к существующему» (`merge`, in
 * <OProductMergeDialog>). Until then cafes see neither the product nor its offers. The server is the authority:
 * a stale version or an archived product comes back as a code and the queue is reloaded.
 */
const props = defineProps<{
  api: Pick<AdminProductApi, 'list' | 'verify' | 'merge'>
  categoryName?: (id: string) => string | null
  debounceMs?: number
}>()

const PAGE_SIZE = 20

const { t } = useI18n()
const { toast } = useToast()
const { handle } = useErrorHandling()

const pageIndex = ref(0)
const list = shallowRef<Page<AdminProduct> | null>(null)
const pending = ref(false)
const failed = ref(false)
let ticket = 0

const load = async (): Promise<void> => {
  ticket += 1
  const mine = ticket
  pending.value = true
  failed.value = false
  try {
    const page = await props.api.list({ reviewStatus: 'UNREVIEWED', sort: 'createdAt', page: pageIndex.value, size: PAGE_SIZE })
    if (mine === ticket) {
      list.value = page
    }
  }
  catch {
    if (mine === ticket) {
      list.value = null
      failed.value = true
    }
  }
  finally {
    if (mine === ticket) {
      pending.value = false
    }
  }
}
watch(pageIndex, () => {
  void load()
}, { immediate: true })

const items = computed(() => list.value?.items ?? [])
const total = computed(() => list.value?.totalElements ?? 0)
const loadingFirst = computed(() => pending.value && list.value === null)

/** After a decision the page can end up empty: step back instead of showing a blank page. */
const reload = async (): Promise<void> => {
  await load()
  if (list.value && list.value.items.length === 0 && pageIndex.value > 0) {
    pageIndex.value -= 1
  }
}

const categoryOf = (product: AdminProduct): string => props.categoryName?.(product.categoryId) ?? ''
const originLabel = (product: AdminProduct): string => t(product.origin.kind === 'SUPPLIER' ? 'admin.moderation.origin.SUPPLIER' : 'admin.moderation.origin.OPERATOR')
// D-34: the brand is part of the name shown as the title, so the subtitle keeps only the category.
const subtitle = (product: AdminProduct): string => categoryOf(product)

/* ------------------------------------------------------------------ verify */

const verifying = ref<string | null>(null)
const verify = async (product: AdminProduct) => {
  if (verifying.value) {
    return
  }
  verifying.value = product.id
  try {
    await props.api.verify(product.id)
    toast({ title: t('admin.moderation.verify.toast', { name: adminProductName(product) }), tone: 'success' })
    await reload()
  }
  catch (error) {
    handle(error, { messages: { ARCHIVED_REFERENCE: t('admin.moderation.verify.archived') } })
    await reload()
  }
  finally {
    verifying.value = null
  }
}

/* ------------------------------------------------------------------ merge */

const mergeOpen = ref(false)
const mergeSource = ref<AdminProduct | null>(null)
const openMerge = (product: AdminProduct) => {
  mergeSource.value = product
  mergeOpen.value = true
}
const onMerged = async (result: { source: AdminProduct, target: AdminProduct, movedOffers: number }) => {
  toast({
    title: t('admin.moderation.merge.toast', { from: adminProductName(result.source), to: adminProductName(result.target), count: result.movedOffers }),
    tone: 'success',
  })
  await reload()
}
</script>

<template>
  <div class="flex min-w-0 flex-col gap-5">
    <OAlert tone="info">
      {{ $t('admin.moderation.note') }}
    </OAlert>

    <div
      v-if="loadingFirst"
      class="flex flex-col gap-3"
      aria-busy="true"
    >
      <OSkeleton
        v-for="index in 3"
        :key="index"
        shape="block"
        height="7rem"
      />
      <p
        class="sr-only"
        role="status"
      >
        {{ $t('common.loading') }}
      </p>
    </div>

    <OAlert
      v-else-if="failed"
      tone="error"
      :title="$t('admin.common.errorTitle')"
    >
      {{ $t('admin.moderation.errorText') }}
      <template #actions>
        <OButton
          variant="secondary"
          size="sm"
          icon-left="refresh"
          @click="load()"
        >
          {{ $t('admin.common.retry') }}
        </OButton>
      </template>
    </OAlert>

    <OEmptyState
      v-else-if="items.length === 0"
      kind="no-data"
      icon="checkcircle"
      :title="$t('admin.moderation.empty.title')"
      :description="$t('admin.moderation.empty.description')"
    />

    <template v-else>
      <p
        class="text-sm text-muted"
        role="status"
      >
        {{ $t('admin.moderation.count', { count: total }) }}
      </p>
      <ul class="flex flex-col gap-3">
        <li
          v-for="product in items"
          :key="product.id"
          class="min-w-0"
        >
          <OCard as="article">
            <div class="flex min-w-0 items-start gap-3">
              <span class="flex size-16 shrink-0 items-center justify-center overflow-hidden rounded-field border border-line bg-canvas text-muted">
                <img
                  v-if="product.imageUrl"
                  :src="product.imageUrl"
                  :alt="$t('admin.moderation.photoAlt', { name: adminProductName(product) })"
                  loading="lazy"
                  class="size-full object-cover"
                >
                <OIcon
                  v-else
                  name="package"
                  :size="24"
                />
              </span>
              <div class="flex min-w-0 flex-1 flex-col gap-1">
                <h3 class="text-sm font-semibold wrap-break-word text-ink">
                  {{ adminProductName(product) }}
                </h3>
                <p
                  v-if="subtitle(product)"
                  class="text-xs wrap-break-word text-muted"
                >
                  {{ subtitle(product) }}
                </p>
                <div class="flex flex-wrap items-center gap-1.5">
                  <OBadge
                    tone="neutral"
                    icon="store"
                    size="sm"
                  >
                    {{ originLabel(product) }}
                  </OBadge>
                  <OBadge
                    :tone="product.offersCount > 0 ? 'info' : 'neutral'"
                    icon="basket"
                    size="sm"
                  >
                    {{ $t('admin.moderation.offers', { count: product.offersCount }) }}
                  </OBadge>
                  <span class="text-xs text-muted">{{ $t('admin.moderation.created', { date: formatDate(product.createdAt) }) }}</span>
                </div>
              </div>
            </div>
            <template #footer>
              <OButton
                size="sm"
                icon-left="check"
                :loading="verifying === product.id"
                :disabled="verifying !== null && verifying !== product.id"
                :aria-label="$t('admin.moderation.verify.for', { name: adminProductName(product) })"
                @click="verify(product)"
              >
                {{ $t('admin.moderation.verify.action') }}
              </OButton>
              <OButton
                size="sm"
                variant="secondary"
                icon-left="compare"
                :aria-label="$t('admin.moderation.merge.for', { name: adminProductName(product) })"
                @click="openMerge(product)"
              >
                {{ $t('admin.moderation.merge.action') }}
              </OButton>
            </template>
          </OCard>
        </li>
      </ul>
      <OPagination
        v-if="total > PAGE_SIZE"
        :page="pageIndex"
        :size="PAGE_SIZE"
        :total-elements="total"
        @update:page="pageIndex = $event"
      />
    </template>

    <OProductMergeDialog
      v-model:open="mergeOpen"
      :source="mergeSource"
      :api="props.api"
      :category-name="props.categoryName"
      :debounce-ms="props.debounceMs"
      @merged="onMerged"
      @stale="reload"
    />
  </div>
</template>
