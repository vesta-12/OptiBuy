<script setup lang="ts">
import type { PurchaseSummary } from '~/utils/api-types-purchases'
import { canCheckout, hasUnavailable, toMoneyValue, unavailableLines } from '~/utils/cart-view'
import { formatMoney } from '~/utils/format'
import { productDisplayName } from '~/utils/product-name'

/**
 * Корзина (D-33, F-CRT-01…03): the offers the cafe put in, grouped by supplier — one group is one
 * delivery. Quantities are in sale units and editable here; «Оформить заказ» opens the checkout preview.
 * The tab «Сохранённые» lists purchases saved under a title. The cart belongs to the branch chosen in the
 * switcher. Nothing is sent to a supplier from this page.
 */
definePageMeta({ layout: 'cafe' })

const { t } = useI18n()
const route = useRoute()
const router = useRouter()
const branches = useBranches()
const cart = useCart()
const { toast } = useToast()
const { handle } = useErrorHandling()
const { repeat, busy: repeating } = useRepeatPurchase()
const saved = useSavedPurchases()

useHead({ title: () => t('cart.meta.title') })

const tab = computed<string>({
  get: () => (route.query.tab === 'saved' ? 'saved' : 'cart'),
  set: (value) => {
    void router.replace({ query: value === 'saved' ? { tab: 'saved' } : {} })
  },
})

onMounted(() => {
  cart.load(true).catch(error => handle(error))
})

useTour('cart', { ready: () => cart.cart.value !== null && cart.cart.value.groups.length > 0 })

const current = computed(() => cart.cart.value)
const groups = computed(() => current.value?.groups ?? [])
const blocked = computed(() => unavailableLines(current.value))
const isEmpty = computed(() => (current.value?.lines.length ?? 0) === 0)
const checkoutPossible = computed(() => canCheckout(current.value))
const unknownDeliveries = computed(() => groups.value.filter(group => group.delivery.kind === 'UNKNOWN').length)
const branchName = computed(() => current.value?.branch.name ?? branches.current.value?.name ?? '')

const tabs = computed(() => [
  { value: 'cart', label: t('cart.tabs.cart'), count: cart.linesCount.value || undefined },
  { value: 'saved', label: t('cart.tabs.saved'), count: saved.totalElements.value || undefined },
])

const setQuantity = (offerId: string, quantity: number): void => {
  void cart.setQuantity(offerId, quantity)
}
const setLocked = (offerId: string, locked: boolean): void => {
  void cart.setLocked(offerId, locked)
}
const setPickup = (supplierId: string, pickup: boolean): void => {
  void cart.setPickup(supplierId, pickup)
}
const removeLine = (offerId: string): void => {
  void cart.remove(offerId)
}

const goCheckout = async (): Promise<void> => {
  // Quantities still waiting for their pause must reach the server before the preview is built.
  await cart.flush()
  await navigateTo('/cart/checkout')
}

const clearOpen = ref(false)
const clearing = ref(false)
const clearAll = async (): Promise<void> => {
  clearing.value = true
  try {
    if (await cart.clear()) {
      toast({ title: t('cart.clear.done'), tone: 'success' })
    }
  }
  finally {
    clearing.value = false
    clearOpen.value = false
  }
}

const totalText = computed(() => {
  const total = current.value?.totals.total
  return total ? formatMoney(toMoneyValue(total)) : null
})

/* ---------------------------------------------------------------- saved */

const renameTarget = ref<PurchaseSummary | null>(null)
const renameOpen = computed({
  get: () => renameTarget.value !== null,
  set: (value) => {
    if (!value) {
      renameTarget.value = null
    }
  },
})
const rename = async (title: string): Promise<void> => {
  const target = renameTarget.value
  if (!target) {
    return
  }
  try {
    await saved.rename(target.id, title)
    toast({ title: t('purchasePages.saved.renamed'), tone: 'success' })
  }
  catch (error) {
    handle(error)
  }
}
const unsave = async (purchase: PurchaseSummary): Promise<void> => {
  try {
    await saved.unsave(purchase.id)
    toast({ title: t('purchasePages.saved.removed'), tone: 'success' })
  }
  catch (error) {
    handle(error)
  }
}
</script>

<template>
  <div>
    <OPageHeader
      :title="$t('cart.title')"
      :eyebrow="branchName || undefined"
    >
      <template #actions>
        <OButton
          to="/purchases"
          variant="secondary"
          icon-left="clipboard"
        >
          {{ $t('cart.history') }}
        </OButton>
      </template>
    </OPageHeader>

    <OTabs
      v-model="tab"
      :items="tabs"
      :label="$t('cart.tabs.label')"
    >
      <template #panel-cart>
        <div
          v-if="cart.loading.value && !current"
          class="flex flex-col gap-4"
          aria-busy="true"
        >
          <p
            class="sr-only"
            role="status"
          >
            {{ $t('common.loading') }}
          </p>
          <OSkeleton
            shape="block"
            height="12rem"
          />
          <OSkeleton
            shape="block"
            height="10rem"
          />
        </div>

        <OAlert
          v-else-if="cart.failed.value && !current"
          tone="error"
          :title="$t('cart.error.title')"
        >
          {{ $t('cart.error.text') }}
          <template #actions>
            <OButton
              size="sm"
              variant="secondary"
              icon-left="refresh"
              @click="cart.load(true)"
            >
              {{ $t('purchasePages.retry') }}
            </OButton>
          </template>
        </OAlert>

        <OEmptyState
          v-else-if="isEmpty"
          kind="no-data"
          icon="basket"
          :title="$t('cart.empty.title')"
          :description="$t('cart.empty.text', { branch: branchName })"
        >
          <template #actions>
            <OButton
              to="/catalog"
              icon-left="grid"
            >
              {{ $t('cart.empty.action') }}
            </OButton>
          </template>
        </OEmptyState>

        <div
          v-else-if="current"
          class="@container grid gap-6 @3xl:grid-cols-[minmax(0,1fr)_20rem] @3xl:items-start"
        >
          <div
            class="flex min-w-0 flex-col gap-4"
            data-tour="cart-groups"
          >
            <OAlert
              v-if="blocked.length > 0"
              tone="warn"
              :title="$t('cart.unavailable.title')"
            >
              {{ $t('cart.unavailable.text') }}
              <ul class="mt-2 flex flex-col gap-1.5">
                <li
                  v-for="line in blocked"
                  :key="line.offerId"
                  class="flex flex-wrap items-center justify-between gap-2 text-sm"
                >
                  <span class="min-w-0">
                    <span class="font-semibold text-ink">{{ productDisplayName(line.product.name, line.product.brand) }}</span>
                    <span class="text-muted"> · {{ line.supplier.name }}</span>
                  </span>
                  <OButton
                    size="sm"
                    variant="secondary"
                    icon-left="trash"
                    :aria-label="$t('cart.line.removeFor', { name: productDisplayName(line.product.name, line.product.brand) })"
                    @click="removeLine(line.offerId)"
                  >
                    {{ $t('cart.line.remove') }}
                  </OButton>
                </li>
              </ul>
            </OAlert>

            <p class="text-sm text-muted">
              {{ $t('cart.counts', { lines: current.totals.linesCount, deliveries: current.totals.deliveriesCount }) }}
            </p>

            <OCartGroup
              v-for="group in groups"
              :key="group.supplier.id"
              :group="group"
              :quantity-of="cart.quantityOf"
              :readonly="!cart.canEdit.value"
              @update:quantity="setQuantity"
              @update:locked="setLocked"
              @update:pickup="setPickup"
              @remove="removeLine"
            />
          </div>

          <aside
            class="@3xl:sticky @3xl:top-4"
            :aria-label="$t('cart.summary.title')"
          >
            <OCartSummary
              :totals="current.totals"
              :lines-count="current.totals.linesCount"
              :deliveries-count="current.totals.deliveriesCount"
              :unknown-deliveries="unknownDeliveries"
            >
              <template #action>
                <OButton
                  v-if="cart.canEdit.value"
                  block
                  size="lg"
                  icon-right="arrow"
                  :disabled="!checkoutPossible"
                  data-tour="checkout"
                  @click="goCheckout"
                >
                  {{ $t('cart.checkout') }}
                </OButton>
                <p
                  v-if="hasUnavailable(current)"
                  class="text-xs text-warn"
                >
                  {{ $t('cart.unavailable.blocks') }}
                </p>
                <OButton
                  v-if="cart.canEdit.value"
                  variant="ghost"
                  block
                  icon-left="trash"
                  @click="clearOpen = true"
                >
                  {{ $t('cart.clear.button') }}
                </OButton>
              </template>
            </OCartSummary>
          </aside>
        </div>
      </template>

      <template #panel-saved>
        <div class="flex flex-col gap-4">
          <OInput
            v-model="saved.q.value"
            type="search"
            icon-left="search"
            :label="$t('purchasePages.saved.search')"
            class="max-w-md"
          />

          <div
            v-if="saved.pending.value && saved.items.value.length === 0 && !saved.error.value"
            aria-busy="true"
          >
            <p
              class="sr-only"
              role="status"
            >
              {{ $t('common.loading') }}
            </p>
            <OSkeleton
              shape="block"
              height="10rem"
            />
          </div>
          <OAlert
            v-else-if="saved.error.value"
            tone="error"
            :title="$t('purchasePages.list.error.title')"
          >
            <template #actions>
              <OButton
                size="sm"
                variant="secondary"
                icon-left="refresh"
                @click="saved.refresh()"
              >
                {{ $t('purchasePages.retry') }}
              </OButton>
            </template>
          </OAlert>
          <OEmptyState
            v-else-if="saved.items.value.length === 0"
            :kind="saved.q.value ? 'nothing-found' : 'no-data'"
            icon="bookmark"
            :title="saved.q.value ? $t('purchasePages.list.nothingFound.title') : $t('purchasePages.saved.empty.title')"
            :description="saved.q.value ? $t('purchasePages.list.nothingFound.text') : $t('purchasePages.saved.empty.text')"
          />
          <template v-else>
            <ul
              class="grid grid-cols-[minmax(0,1fr)] gap-4 @3xl:grid-cols-2"
              :aria-busy="saved.pending.value"
            >
              <li
                v-for="purchase in saved.items.value"
                :key="purchase.id"
                class="flex min-w-0"
              >
                <OPurchaseCard
                  :purchase="purchase"
                  mode="saved"
                  :can-edit="cart.canEdit.value"
                  :repeating="repeating"
                  @repeat="repeat(purchase.id)"
                  @rename="renameTarget = purchase"
                  @unsave="unsave(purchase)"
                />
              </li>
            </ul>
            <OPagination
              v-if="saved.totalElements.value > SAVED_PAGE_SIZE"
              :page="saved.page.value"
              :size="SAVED_PAGE_SIZE"
              :total-elements="saved.totalElements.value"
              @update:page="saved.page.value = $event"
            />
          </template>
        </div>
      </template>
    </OTabs>

    <OSaveCartDialog
      v-model:open="renameOpen"
      mode="rename"
      :initial-title="renameTarget?.saved?.title ?? ''"
      :submit="rename"
    />

    <ODialog
      v-model:open="clearOpen"
      size="sm"
      :title="$t('cart.clear.title')"
      :description="$t('cart.clear.text')"
    >
      <template #footer>
        <OButton
          variant="ghost"
          @click="clearOpen = false"
        >
          {{ $t('cart.cancel') }}
        </OButton>
        <OButton
          variant="danger"
          :loading="clearing"
          @click="clearAll"
        >
          {{ $t('cart.clear.confirm') }}
        </OButton>
      </template>
    </ODialog>

    <OMobileAction v-if="tab === 'cart' && current && !isEmpty && cart.canEdit.value">
      <OButton
        block
        icon-right="arrow"
        :disabled="!checkoutPossible"
        @click="goCheckout"
      >
        {{ totalText ? $t('cart.checkoutWithTotal', { total: totalText }) : $t('cart.checkout') }}
      </OButton>
    </OMobileAction>
  </div>
</template>
