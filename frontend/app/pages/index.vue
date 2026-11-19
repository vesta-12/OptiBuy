<script setup lang="ts">
import { cartStatusMeta, formatApiMoney } from '~/utils/procurement-view'
import { useDemoMySuppliers } from '~/mocks/discovery'
import { useDemoSession } from '~/mocks/session'
import { useDemoViewState } from '~/mocks/state'
import { pluralForm } from '~/utils/catalog-view'
import type { PurchaseSummary } from '~/utils/api-types-purchases'

import { formatDate } from '~/utils/format'

/**
 * Cafe home (F-HIS-04; C-01, C-04, C-12). One job: continue the saved draft, start a new purchase
 * or repeat a previous one. A returning user sees the draft ABOVE the brand banner. Repeating a
 * purchase copies only the need — never old prices, availability or confirmations (C-04).
 * `?state=empty` is the first visit, `?state=loading|error` preview the other states.
 */
definePageMeta({ layout: 'cafe' })

const { t } = useI18n()
const route = useRoute()
const { toast } = useToast()
const { can, currentBranch, organization } = useDemoSession()
const carts = useCarts()
const branchStore = useBranches()
const { handle } = useErrorHandling()
const { mine: mySuppliers } = useDemoMySuppliers()
const viewState = useDemoViewState()
// «Мои поставщики» still runs on demo data (D-27): its teaser and onboarding step show on the test stand only.
const demoEnabled = Boolean(useRuntimeConfig().public.devPages)
const categoryStore = useCategories()

useHead({ title: () => t('home.meta.title') })
useTour('cafe-home', { ready: () => viewState.value !== 'loading' && viewState.value !== 'error' })

const canEdit = computed(() => can('PURCHASES_EDIT'))
const isFirstVisit = computed(() => viewState.value === 'empty')
// The need the user continues: the open one changed last, from the real API (F-PRC-01, F-HIS-04).
const draft = carts.latest
const hasDraft = computed(() => !isFirstVisit.value && draft.value !== null)
const cartPath = computed(() => (draft.value ? `/carts/${draft.value.id}` : '/catalog'))
const draftTitle = computed(() => draft.value?.title ?? t('home.draft.untitled'))

onMounted(() => {
  void loadRecentPurchases()
  carts.load(true).catch(error => handle(error, { title: t('home.draft.loadFailed') }))
})

const branchLabel = computed(() => {
  const branch = currentBranch.value
  if (!branch) {
    return ''
  }
  return `${branch.name} · ${branch.zone ?? t('home.branch.noZone')}`
})

// Top-level categories from the real reference (F-REF-01).
const categories = computed(() => categoryStore.tree.value)

// Previous purchases, from the real API (F-HIS-01): the three last ones can be repeated.
const session = useSession()
const purchasesApi = usePurchasesApi()
const canRepeat = computed(() => session.can('PURCHASES_EDIT'))
const { repeat: repeatPurchase, busy: repeating } = useRepeatPurchase()
const recentPurchases = ref<PurchaseSummary[]>([])
const loadRecentPurchases = async (): Promise<void> => {
  if (!session.can('PURCHASES_READ') || session.kind.value !== 'CAFE') {
    return
  }
  try {
    recentPurchases.value = (await purchasesApi.list({ size: 3 })).items
  }
  catch {
    // The widget is a shortcut: when the history cannot be read, it is simply not shown.
    recentPurchases.value = []
  }
}
const hasPurchases = computed(() => recentPurchases.value.length > 0)

const onboarding = computed(() => [
  {
    id: 'branch',
    icon: 'pin' as const,
    to: '/org/branches',
    allowed: can('BRANCHES_MANAGE'),
  },
  {
    id: 'suppliers',
    icon: 'bookmark' as const,
    to: '/my-suppliers',
    allowed: true,
    demoOnly: true,
  },
  {
    id: 'catalog',
    icon: 'grid' as const,
    to: '/catalog',
    allowed: true,
  },
].filter(step => demoEnabled || !('demoOnly' in step)))

const startNewPurchase = async () => {
  try {
    const created = await carts.create({ branchId: branchStore.current.value?.id ?? null })
    toast({
      title: t('home.draft.toast.title'),
      description: t('home.draft.toast.description'),
      tone: 'info',
    })
    await navigateTo(`/carts/${created.id}`)
  }
  catch (error) {
    handle(error, { title: t('home.draft.createFailed') })
  }
}

const retry = () => navigateTo({ path: route.path, query: {} })
</script>

<template>
  <div>
    <OPageHeader
      :eyebrow="$t('home.eyebrow', { name: organization.name })"
      :title="isFirstVisit ? $t('home.titleFirst') : $t('home.title')"
      :description="isFirstVisit ? $t('home.leadFirst') : $t('home.lead')"
    >
      <template
        v-if="currentBranch"
        #actions
      >
        <OButton
          v-if="can('BRANCHES_MANAGE')"
          to="/org/branches"
          variant="secondary"
          size="sm"
          icon-left="pin"
          :aria-label="$t('home.branch.aria', { branch: branchLabel })"
        >
          {{ branchLabel }}
        </OButton>
        <OBadge
          v-else
          icon="pin"
        >
          {{ branchLabel }}
        </OBadge>
      </template>
    </OPageHeader>

    <div class="flex flex-col gap-8 @3xl:gap-10">
      <!-- loading -->
      <div
        v-if="viewState === 'loading'"
        class="flex flex-col gap-8"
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
          height="7rem"
        />
        <OSkeleton
          shape="block"
          height="16rem"
        />
        <div class="grid grid-cols-2 gap-3 @3xl:grid-cols-3 @6xl:grid-cols-6">
          <OSkeleton
            v-for="n in 6"
            :key="n"
            shape="block"
            height="8rem"
          />
        </div>
      </div>

      <!-- error -->
      <OAlert
        v-else-if="viewState === 'error'"
        tone="error"
        :title="$t('home.error.title')"
      >
        {{ $t('home.error.description') }}
        <template #actions>
          <OButton
            size="sm"
            variant="secondary"
            icon-left="refresh"
            @click="retry"
          >
            {{ $t('home.error.retry') }}
          </OButton>
        </template>
      </OAlert>

      <template v-else>
        <!-- current draft (returning user) -->
        <OCard
          v-if="hasDraft"
          as="section"
          aria-labelledby="home-draft-title"
        >
          <div class="flex flex-wrap items-center gap-x-5 gap-y-4">
            <OIcon
              name="basket"
              tone="mint"
              :size="24"
            />
            <div class="min-w-0 flex-1 basis-56">
              <div class="flex flex-wrap items-center gap-x-3 gap-y-1">
                <h2
                  id="home-draft-title"
                  class="text-base font-semibold wrap-break-word text-ink"
                >
                  {{ draftTitle }}
                </h2>
                <OBadge
                  :tone="cartStatusMeta[draft!.status].tone"
                  :icon="cartStatusMeta[draft!.status].icon"
                >
                  {{ $t(`cart.status.${draft!.status}`) }}
                </OBadge>
              </div>
              <p class="mt-1 text-sm text-muted">
                {{ $t(`home.draft.items.${pluralForm(draft!.itemsCount)}`, { count: draft!.itemsCount }) }}
                · {{ $t('home.draft.updatedAt', { date: formatDate(draft!.updatedAt) }) }}
              </p>
            </div>
            <div class="flex flex-wrap items-center gap-2">
              <OButton
                :to="cartPath"
                icon-right="arrow"
                :aria-label="$t('home.draft.continueFor', { name: draftTitle })"
              >
                {{ $t('home.draft.continue') }}
              </OButton>
              <OButton
                v-if="canEdit"
                variant="ghost"
                icon-left="plus"
                @click="startNewPurchase"
              >
                {{ $t('home.draft.new') }}
              </OButton>
            </div>
          </div>
        </OCard>

        <!-- first visit: what to do first -->
        <section
          v-if="isFirstVisit"
          aria-labelledby="home-onboarding-title"
          class="flex flex-col gap-4"
        >
          <div>
            <h2
              id="home-onboarding-title"
              class="text-lg font-semibold text-ink"
            >
              {{ $t('home.onboarding.title') }}
            </h2>
            <p class="mt-1 text-sm text-muted">
              {{ $t('home.onboarding.lead') }}
            </p>
          </div>
          <ol class="grid gap-3 @3xl:grid-cols-3">
            <li
              v-for="(step, index) in onboarding"
              :key="step.id"
            >
              <OCard class="h-full">
                <div class="flex items-center gap-3">
                  <OIcon
                    :name="step.icon"
                    tone="mint"
                    :size="20"
                  />
                  <span class="text-xs font-semibold tracking-widest text-muted uppercase">
                    {{ $t('home.onboarding.step', { number: index + 1 }) }}
                  </span>
                </div>
                <h3 class="text-base font-semibold text-ink">
                  {{ $t(`home.onboarding.steps.${step.id}.title`) }}
                </h3>
                <p class="text-sm leading-relaxed text-muted">
                  {{ $t(`home.onboarding.steps.${step.id}.description`) }}
                </p>
                <template #footer>
                  <OButton
                    v-if="step.allowed"
                    :to="step.to"
                    :variant="step.id === 'catalog' ? 'primary' : 'secondary'"
                    size="sm"
                    icon-right="arrow"
                  >
                    {{ $t(`home.onboarding.steps.${step.id}.action`) }}
                  </OButton>
                  <p
                    v-else
                    class="text-xs text-muted"
                  >
                    {{ $t('home.onboarding.ownerOnly') }}
                  </p>
                </template>
              </OCard>
            </li>
          </ol>
        </section>

        <!-- brand banner -->
        <section
          aria-labelledby="home-banner-title"
          class="relative isolate overflow-hidden rounded-screen-card bg-brand p-6 text-white @3xl:p-10"
        >
          <div class="relative z-10 flex max-w-xl flex-col items-start gap-4">
            <p class="max-w-full rounded-control bg-pear px-3 py-1 text-[10px] font-semibold tracking-wide text-pear-ink uppercase @3xl:text-[11px] @3xl:tracking-widest">
              {{ $t('home.banner.kicker') }}
            </p>
            <h2
              id="home-banner-title"
              class="font-display text-3xl leading-tight font-semibold text-balance @3xl:text-4xl"
            >
              {{ $t('home.banner.title') }}
            </h2>
            <p class="text-sm leading-relaxed text-pretty @3xl:text-base">
              {{ $t('home.banner.text') }}
            </p>
            <OButton
              to="/catalog"
              variant="pear"
              size="lg"
              data-tour="start-purchase"
              icon-right="arrow"
            >
              {{ canEdit ? $t('home.banner.cta') : $t('home.banner.ctaBrowse') }}
            </OButton>
          </div>
          <div
            aria-hidden="true"
            class="pointer-events-none absolute inset-y-0 right-0 -z-0 hidden w-2/5 @3xl:block"
          >
            <span class="absolute -right-16 -bottom-20 size-72 rounded-full bg-pear/20" />
            <span class="absolute top-10 right-40 grid size-24 place-items-center rounded-component bg-surface text-action shadow-lift">
              <OIcon
                name="milk"
                :size="44"
              />
            </span>
            <span class="absolute top-28 right-8 grid size-28 place-items-center rounded-component bg-pear text-pear-ink shadow-lift">
              <OIcon
                name="coffee"
                :size="52"
              />
            </span>
            <span class="absolute right-44 bottom-20 grid size-20 place-items-center rounded-component bg-mint text-action shadow-lift">
              <OIcon
                name="package"
                :size="36"
              />
            </span>
            <span class="absolute right-6 bottom-6 inline-flex items-center gap-2 rounded-control bg-pear px-3 py-2 text-xs font-semibold text-pear-ink">
              <OIcon
                name="compare"
                :size="14"
              />
              {{ $t('home.banner.sticker') }}
            </span>
          </div>
        </section>

        <!-- categories -->
        <section
          aria-labelledby="home-categories-title"
          class="flex flex-col gap-4"
        >
          <div class="flex flex-wrap items-end justify-between gap-x-6 gap-y-2">
            <div>
              <h2
                id="home-categories-title"
                class="text-lg font-semibold text-ink"
              >
                {{ $t('home.categories.title') }}
              </h2>
              <p class="mt-1 text-sm text-muted">
                {{ $t('home.categories.lead') }}
              </p>
            </div>
            <OButton
              to="/catalog"
              variant="ghost"
              size="sm"
              icon-right="arrow"
            >
              {{ $t('home.categories.all') }}
            </OButton>
          </div>
          <ul class="grid grid-cols-2 gap-3 @3xl:grid-cols-3 @6xl:grid-cols-6">
            <li
              v-for="category in categories"
              :key="category.id"
            >
              <NuxtLink
                :to="{ path: '/catalog', query: { category: category.id } }"
                class="flex h-full min-w-0 flex-col items-start gap-3 rounded-component border border-line bg-surface p-4 text-ink no-underline shadow-soft transition-[box-shadow,translate] duration-short hover:-translate-y-0.5 hover:shadow-lift active:translate-y-0"
              >
                <OIcon
                  name="grid"
                  tone="mint"
                  :size="22"
                />
                <span class="text-sm font-semibold wrap-break-word">{{ category.name }}</span>
              </NuxtLink>
            </li>
          </ul>
        </section>

        <!-- repeat a previous purchase (returning user): the real history, F-HIS-01 / F-HIS-03 -->
        <section
          v-if="!isFirstVisit && hasPurchases"
          aria-labelledby="home-history-title"
          class="flex flex-col gap-4"
        >
          <div class="flex flex-wrap items-end justify-between gap-x-6 gap-y-2">
            <div>
              <h2
                id="home-history-title"
                class="text-lg font-semibold text-ink"
              >
                {{ $t('home.history.title') }}
              </h2>
              <p class="mt-1 text-sm text-muted">
                {{ $t('home.history.lead') }}
              </p>
            </div>
            <OButton
              to="/purchases"
              variant="ghost"
              size="sm"
              icon-right="arrow"
            >
              {{ $t('home.history.all') }}
            </OButton>
          </div>
          <ul class="grid gap-4 @3xl:grid-cols-2">
            <li
              v-for="purchase in recentPurchases"
              :key="purchase.id"
            >
              <OCard
                as="article"
                class="h-full"
                :aria-labelledby="`home-history-${purchase.id}`"
              >
                <template #header>
                  <div class="min-w-0">
                    <h3
                      :id="`home-history-${purchase.id}`"
                      class="text-base font-semibold wrap-break-word text-ink"
                    >
                      {{ $t('home.history.purchaseFrom', { date: formatDate(purchase.createdAt) }) }}
                    </h3>
                    <p class="mt-0.5 text-xs text-muted">
                      {{ purchase.branch.name }}
                    </p>
                  </div>
                  <OBadge>
                    {{ $t('home.history.suppliersCount', { count: purchase.supplierNames.length }) }}
                  </OBadge>
                </template>
                <p class="text-sm wrap-break-word text-ink">
                  {{ purchase.supplierNames.join(', ') }}
                </p>
                <p class="text-xs text-muted">
                  <template v-if="purchase.total">
                    {{ $t('home.history.total', { amount: formatApiMoney(purchase.total) }) }}
                  </template>
                  <template v-else>
                    {{ $t('home.history.totalUnconfirmed', { amount: formatApiMoney(purchase.totalKnown) }) }}
                  </template>
                </p>
                <template #footer>
                  <p class="min-w-0 flex-1 basis-40 text-xs text-muted">
                    {{ $t('home.history.note') }}
                  </p>
                  <OButton
                    v-if="canRepeat"
                    variant="secondary"
                    size="sm"
                    icon-left="repeat"
                    :disabled="repeating"
                    :aria-label="$t('home.history.repeatFor', { name: formatDate(purchase.createdAt) })"
                    @click="repeatPurchase(purchase.id)"
                  >
                    {{ $t('home.history.repeat') }}
                  </OButton>
                </template>
              </OCard>
            </li>
          </ul>
        </section>

        <!-- my suppliers teaser -->
        <section
          v-if="demoEnabled"
          aria-labelledby="home-suppliers-title"
          class="flex flex-col gap-4"
        >
          <OCard variant="mint">
            <div class="flex flex-wrap items-start justify-between gap-x-6 gap-y-4">
              <div class="min-w-0 flex-1 basis-64">
                <h2
                  id="home-suppliers-title"
                  class="text-lg font-semibold text-ink"
                >
                  {{ $t('home.suppliers.title') }}
                </h2>
                <p class="mt-1 text-sm text-pretty text-muted">
                  {{ isFirstVisit || mySuppliers.length === 0 ? $t('home.suppliers.leadEmpty') : $t('home.suppliers.lead') }}
                </p>
                <ul
                  v-if="!isFirstVisit && mySuppliers.length"
                  class="mt-4 flex flex-wrap gap-2"
                >
                  <li
                    v-for="supplier in mySuppliers"
                    :key="supplier.id"
                  >
                    <NuxtLink
                      :to="`/suppliers/${supplier.id}`"
                      class="inline-flex min-h-11 items-center gap-2 rounded-control bg-surface py-1 pr-4 pl-1.5 text-sm font-medium text-ink no-underline hover:bg-canvas"
                    >
                      <OAvatar
                        :name="supplier.letter"
                        size="sm"
                      />
                      {{ supplier.name }}
                    </NuxtLink>
                  </li>
                </ul>
              </div>
              <OButton
                to="/my-suppliers"
                variant="secondary"
                icon-right="arrow"
              >
                {{ $t('home.suppliers.cta') }}
              </OButton>
            </div>
          </OCard>
        </section>
      </template>
    </div>

    <OMobileAction v-if="viewState === 'ready' || viewState === 'empty'">
      <OButton
        v-if="hasDraft"
        block
        :to="cartPath"
        icon-right="arrow"
      >
        {{ $t('home.draft.continue') }}
      </OButton>
      <OButton
        v-else
        block
        to="/catalog"
        icon-right="arrow"
      >
        {{ canEdit ? $t('home.banner.cta') : $t('home.banner.ctaBrowse') }}
      </OButton>
    </OMobileAction>
  </div>
</template>
