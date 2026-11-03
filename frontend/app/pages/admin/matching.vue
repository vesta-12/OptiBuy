<script setup lang="ts">
import { useForm } from '@tanstack/vue-form'
import { z } from 'zod'
import {
  canBeExact,
  compareOfferWithProduct,
  formatStamp,
  useAdminData,
  type AdminMatch,
  type ComparisonRow,
  type ComparisonState,
  type MatchDecisionStatus,
} from '~/mocks/admin'
import { useDemoViewState } from '~/mocks/state'
import { formatPack } from '~/utils/catalog-view'
import type { IconName } from '~/utils/icons'
import { matchStatus, type MatchStatus } from '~/utils/status'

/**
 * /admin/matching (F-OPS-04, O-02) — supplier offers whose link to a catalogue product is unclear.
 * The operator compares attribute by attribute and picks one of four outcomes. Different brands or
 * characteristics are never merged without a stated reason: «Точное совпадение» stays locked while a
 * relevant attribute differs or is unknown. Master-detail: queue left, comparison right (`?id=`).
 */
definePageMeta({ layout: 'admin' })

const { t } = useI18n()
const route = useRoute()
const router = useRouter()
const { toast } = useToast()
useHead({ title: () => t('admin.matching.title') })

const state = useDemoViewState()
const { matches, products, categoryById, productById, decideMatch, addMatchCandidate } = useAdminData()

const retry = () => router.replace({ query: { ...route.query, state: undefined } })

const statusFilter = ref<string>('OPEN')
const visible = computed(() => (state.value === 'empty' ? [] : matches.value))
const isOpen = (item: AdminMatch) => !item.decision
const openCount = computed(() => visible.value.filter(isOpen).length)
const doneCount = computed(() => visible.value.filter(item => !isOpen(item)).length)

const statusOptions = computed(() => [
  { value: 'OPEN', label: `${t('admin.matching.filters.OPEN')} · ${openCount.value}` },
  { value: 'DONE', label: `${t('admin.matching.filters.DONE')} · ${doneCount.value}` },
])

const queue = computed(() => visible.value
  .filter(item => (statusFilter.value === 'OPEN' ? isOpen(item) : !isOpen(item)))
  .sort((a, b) => (statusFilter.value === 'OPEN'
    ? a.receivedAt.localeCompare(b.receivedAt)
    : (b.decision?.decidedAt ?? '').localeCompare(a.decision?.decidedAt ?? ''))))

const selectedId = computed(() => (typeof route.query.id === 'string' ? route.query.id : null))
const selected = computed(() => visible.value.find(item => item.offerId === selectedId.value) ?? null)

const select = (id: string) => router.push({ query: { ...route.query, id } })
const closeDetail = () => router.push({ query: { ...route.query, id: undefined } })

const decisionMeta = (status: MatchDecisionStatus) => matchStatus[status.toLowerCase() as MatchStatus]

/* -------------------------------------------------------------- candidates and comparison */

const candidateId = ref<string | null>(null)
watch(() => selected.value?.offerId, () => {
  candidateId.value = selected.value?.decision?.productId ?? selected.value?.candidateIds[0] ?? null
}, { immediate: true })

const candidates = computed(() => (selected.value?.candidateIds ?? [])
  .map(id => productById(id))
  .filter(item => item !== undefined))

const candidateOptions = computed(() => candidates.value.map(item => ({
  value: item.id,
  label: item.name.ru,
  description: [categoryById(item.categoryId)?.name.ru, item.brand].filter(Boolean).join(' · '),
})))

const activeCandidate = computed(() => candidates.value.find(item => item.id === candidateId.value) ?? null)

const labels = computed(() => ({ brand: t('admin.matching.brand'), yes: t('admin.common.yes'), no: t('admin.common.no') }))

const rows = computed<ComparisonRow[]>(() => {
  const offer = selected.value
  const candidate = activeCandidate.value
  return offer && candidate
    ? compareOfferWithProduct(offer, candidate, categoryById(candidate.categoryId), labels.value)
    : []
})

const exactAllowed = computed(() => Boolean(activeCandidate.value) && canBeExact(rows.value))
const blockingRows = computed(() => rows.value.filter(row => (row.state === 'different' || row.state === 'missing') && row.matchRelevant))

const stateMeta: Record<ComparisonState, { icon: IconName, tone: 'success' | 'warn' | 'neutral' | 'info' }> = {
  same: { icon: 'check', tone: 'success' },
  different: { icon: 'alert', tone: 'warn' },
  missing: { icon: 'question', tone: 'warn' },
  extra: { icon: 'info', tone: 'neutral' },
}

const rowClass = (row: ComparisonRow) =>
  ((row.state === 'different' || row.state === 'missing') && row.matchRelevant ? 'bg-warn-bg' : '')

const differencesText = computed(() => rows.value
  .filter(row => row.state === 'different' || row.state === 'missing')
  .map(row => t('admin.matching.differenceLine', {
    name: row.name,
    offer: row.offer ?? t('admin.matching.notStated'),
    candidate: row.candidate ?? t('admin.matching.notSet'),
  }))
  .join('\n'))

/* -------------------------------------------------------------- decisions */

const apply = (status: MatchDecisionStatus, text: string | null = null) => {
  const offer = selected.value
  if (!offer) {
    return
  }
  decideMatch(offer.offerId, {
    status,
    productId: status === 'UNSUITABLE' ? null : candidateId.value,
    differences: text,
  })
  toast({ title: t('admin.common.mockNotSent'), description: t(`admin.matching.toast.${status}`), tone: 'info' })
}

const dialogOpen = ref(false)
const dialogMode = ref<'ALLOWED_ANALOG' | 'UNSUITABLE'>('ALLOWED_ANALOG')
const FORM_ID = 'admin-match-form'

const schema = z.object({ text: z.string().max(1000, t('admin.matching.dialog.max')) }).superRefine((value, ctx) => {
  if (value.text.trim().length < 5) {
    ctx.addIssue({
      code: 'custom',
      path: ['text'],
      message: dialogMode.value === 'ALLOWED_ANALOG' ? t('admin.matching.dialog.differencesRequired') : t('admin.matching.dialog.reasonRequired'),
    })
  }
})

const form = useForm({
  defaultValues: { text: '' },
  validators: { onBlur: schema, onSubmit: schema },
  canSubmitWhenInvalid: true,
  onSubmit: ({ value }) => {
    apply(dialogMode.value, value.text)
    dialogOpen.value = false
  },
})

const openDialog = (mode: 'ALLOWED_ANALOG' | 'UNSUITABLE') => {
  dialogMode.value = mode
  form.reset({ text: mode === 'ALLOWED_ANALOG' ? differencesText.value : '' })
  dialogOpen.value = true
}

watch(() => selected.value?.offerId, () => {
  dialogOpen.value = false
  searchOpen.value = false
})

/* -------------------------------------------------------------- «Другой товар…» */

const searchOpen = ref(false)
const searchQuery = ref('')

const searchResults = computed(() => {
  const query = searchQuery.value.trim().toLowerCase().replace('ё', 'е')
  if (!query) {
    return []
  }
  return products.value
    .filter(item => item.mergedInto === null)
    .filter(item => [item.name.ru, item.name.kk ?? '', item.brand ?? '', ...item.synonyms]
      .some(text => text.toLowerCase().replace('ё', 'е').includes(query)))
    .slice(0, 8)
})

const openSearch = () => {
  searchQuery.value = ''
  searchOpen.value = true
}

const pickProduct = (productId: string) => {
  const offer = selected.value
  if (!offer) {
    return
  }
  addMatchCandidate(offer.offerId, productId)
  candidateId.value = productId
  searchOpen.value = false
  toast({ title: t('admin.matching.searchAdded'), description: t('admin.matching.searchAddedText'), tone: 'info' })
}
</script>

<template>
  <div>
    <OPageHeader
      :eyebrow="t('admin.matching.eyebrow')"
      :title="t('admin.matching.title')"
      :description="t('admin.matching.description')"
    />

    <div class="flex flex-col gap-4">
      <OAlert
        v-if="state === 'error'"
        tone="error"
        :title="t('admin.common.errorTitle')"
      >
        {{ t('admin.matching.errorText') }}
        <template #actions>
          <OButton
            size="sm"
            variant="secondary"
            icon-left="refresh"
            @click="retry"
          >
            {{ t('admin.common.retry') }}
          </OButton>
        </template>
      </OAlert>

      <template v-else>
        <OAlert
          tone="warn"
          icon="compare"
          :title="t('admin.matching.ruleTitle')"
        >
          {{ t('admin.matching.rule') }}
        </OAlert>

        <div
          class="overflow-x-auto"
          :class="selected ? 'hidden @6xl:block' : ''"
        >
          <OSegmented
            v-model="statusFilter"
            :options="statusOptions"
            :label="t('admin.matching.statusLabel')"
          />
        </div>

        <div
          v-if="state === 'loading'"
          class="grid grid-cols-1 gap-6 @6xl:grid-cols-[minmax(0,20rem)_minmax(0,1fr)]"
          aria-busy="true"
        >
          <div class="flex flex-col gap-3">
            <OSkeleton
              v-for="index in 4"
              :key="index"
              shape="block"
              height="5.5rem"
            />
          </div>
          <OSkeleton
            class="hidden @6xl:block"
            shape="block"
            height="24rem"
          />
          <p
            class="sr-only"
            role="status"
          >
            {{ $t('common.loading') }}
          </p>
        </div>

        <OEmptyState
          v-else-if="visible.length === 0"
          kind="no-data"
          :title="t('admin.matching.emptyTitle')"
          :description="t('admin.matching.emptyText')"
        />

        <div
          v-else
          class="grid grid-cols-1 gap-6 @6xl:grid-cols-[minmax(0,20rem)_minmax(0,1fr)]"
        >
          <!-- queue -->
          <section
            :class="selected ? 'hidden @6xl:block' : 'block'"
            :aria-label="t('admin.matching.queueLabel')"
          >
            <OEmptyState
              v-if="queue.length === 0"
              kind="no-data"
              :title="t(`admin.matching.queueEmpty.${statusFilter}.title`)"
              :description="t(`admin.matching.queueEmpty.${statusFilter}.text`)"
            />
            <ul
              v-else
              class="flex flex-col gap-2"
            >
              <li
                v-for="item in queue"
                :key="item.offerId"
              >
                <button
                  type="button"
                  class="flex w-full min-w-0 flex-col gap-1.5 rounded-component border p-3 text-left transition-colors duration-short"
                  :class="item.offerId === selectedId ? 'border-action bg-tint' : 'border-line bg-surface hover:bg-canvas'"
                  :aria-current="item.offerId === selectedId ? 'true' : undefined"
                  @click="select(item.offerId)"
                >
                  <span class="text-sm font-semibold wrap-break-word text-ink">{{ item.title }}</span>
                  <span class="text-xs text-muted">
                    {{ item.supplierName }} · {{ item.brand ?? t('admin.matching.brandMissing') }} · {{ formatPack(item.pack) }}
                  </span>
                  <span class="flex flex-wrap items-center gap-1.5">
                    <OBadge
                      v-if="item.decision"
                      size="sm"
                      :tone="decisionMeta(item.decision.status).tone"
                      :icon="decisionMeta(item.decision.status).icon"
                    >
                      {{ t(decisionMeta(item.decision.status).labelKey) }}
                    </OBadge>
                    <OBadge
                      v-else
                      size="sm"
                      :tone="item.candidateIds.length ? 'neutral' : 'warn'"
                      :icon="item.candidateIds.length ? 'compare' : 'question'"
                    >
                      {{ item.candidateIds.length ? t('admin.matching.candidatesCount', { count: item.candidateIds.length }) : t('admin.matching.noCandidates') }}
                    </OBadge>
                  </span>
                </button>
              </li>
            </ul>
          </section>

          <!-- detail -->
          <section
            :class="selected ? 'block' : 'hidden @6xl:block'"
            :aria-label="t('admin.matching.detailLabel')"
            class="min-w-0"
          >
            <OEmptyState
              v-if="!selected"
              kind="no-data"
              icon="compare"
              :title="t('admin.matching.pickTitle')"
              :description="t('admin.matching.pickText')"
            />

            <OCard
              v-else
              as="article"
            >
              <div class="@6xl:hidden">
                <OButton
                  variant="ghost"
                  size="sm"
                  icon-left="back"
                  @click="closeDetail"
                >
                  {{ t('admin.common.backToList') }}
                </OButton>
              </div>

              <div class="flex flex-col gap-1">
                <h2 class="font-display text-lg font-semibold wrap-break-word text-ink">
                  {{ selected.title }}
                </h2>
                <p class="text-sm text-muted">
                  {{ selected.supplierName }} · {{ selected.brand ?? t('admin.matching.brandMissing') }} · {{ t('admin.matching.packLine', { pack: formatPack(selected.pack) }) }}
                </p>
                <p class="text-xs text-muted">
                  {{ t('admin.matching.sourceLine', { source: selected.sourceLabel, date: formatStamp(selected.receivedAt) }) }}
                </p>
              </div>

              <!-- decided -->
              <div
                v-if="selected.decision"
                class="flex flex-col gap-2 rounded-component bg-canvas p-4"
              >
                <h3 class="text-sm font-semibold text-ink">
                  {{ t('admin.matching.decidedTitle') }}
                </h3>
                <ODataStatus
                  kind="match"
                  :value="selected.decision.status.toLowerCase()"
                />
                <p
                  v-if="selected.decision.productName"
                  class="text-sm text-ink"
                >
                  {{ t('admin.matching.decidedProduct', { product: selected.decision.productName }) }}
                </p>
                <div v-if="selected.decision.differences">
                  <p class="text-xs font-semibold text-muted">
                    {{ selected.decision.status === 'UNSUITABLE' ? t('admin.matching.reasonLabel') : t('admin.matching.differencesLabel') }}
                  </p>
                  <p class="mt-1 text-sm whitespace-pre-line text-ink">
                    {{ selected.decision.differences }}
                  </p>
                </div>
                <p class="text-xs text-muted">
                  {{ t('admin.common.byWhen', { name: selected.decision.decidedBy, date: formatStamp(selected.decision.decidedAt) }) }}
                </p>
              </div>

              <!-- candidates -->
              <section
                class="flex flex-col gap-3"
                aria-labelledby="match-candidates-heading"
              >
                <h3
                  id="match-candidates-heading"
                  class="text-sm font-semibold text-ink"
                >
                  {{ t('admin.matching.candidatesTitle') }}
                </h3>
                <OAlert
                  v-if="candidates.length === 0"
                  tone="info"
                  icon="search"
                >
                  {{ t('admin.matching.noCandidatesText') }}
                  <template
                    v-if="!selected.decision"
                    #actions
                  >
                    <OButton
                      size="sm"
                      variant="secondary"
                      icon-left="search"
                      @click="openSearch"
                    >
                      {{ t('admin.matching.actions.other') }}
                    </OButton>
                  </template>
                </OAlert>
                <ORadioGroup
                  v-else
                  v-model="candidateId"
                  :options="candidateOptions"
                  :label="t('admin.matching.candidatesLabel')"
                  :disabled="Boolean(selected.decision)"
                />
              </section>

              <!-- comparison -->
              <section
                v-if="activeCandidate"
                class="flex flex-col gap-3"
                aria-labelledby="match-compare-heading"
              >
                <h3
                  id="match-compare-heading"
                  class="text-sm font-semibold text-ink"
                >
                  {{ t('admin.matching.compareTitle') }}
                </h3>
                <div
                  class="hidden gap-4 px-3 text-xs font-semibold text-muted sm:grid sm:grid-cols-[minmax(0,1fr)_minmax(0,1.2fr)_minmax(0,1.2fr)]"
                  aria-hidden="true"
                >
                  <span>{{ t('admin.matching.columns.attribute') }}</span>
                  <span>{{ t('admin.matching.columns.offer') }}</span>
                  <span>{{ t('admin.matching.columns.product') }}</span>
                </div>
                <ul class="flex flex-col divide-y divide-line">
                  <li
                    v-for="row in rows"
                    :key="row.key"
                    class="grid grid-cols-1 gap-1 rounded-field px-3 py-3 sm:grid-cols-[minmax(0,1fr)_minmax(0,1.2fr)_minmax(0,1.2fr)] sm:gap-4"
                    :class="rowClass(row)"
                  >
                    <div class="flex min-w-0 flex-col items-start gap-1.5">
                      <span class="text-sm font-medium wrap-break-word text-ink">{{ row.name }}</span>
                      <OBadge
                        size="sm"
                        :tone="stateMeta[row.state].tone"
                        :icon="stateMeta[row.state].icon"
                      >
                        {{ t(`admin.matching.states.${row.state}`) }}
                      </OBadge>
                      <span
                        v-if="row.matchRelevant && (row.state === 'different' || row.state === 'missing')"
                        class="text-xs text-warn"
                      >{{ t('admin.matching.relevant') }}</span>
                    </div>
                    <p class="min-w-0 text-sm wrap-break-word text-ink">
                      <span class="text-xs text-muted sm:hidden">{{ t('admin.matching.columns.offer') }}: </span>
                      <template v-if="row.offer">
                        {{ row.offer }}
                      </template>
                      <span
                        v-else
                        class="text-muted italic"
                      >{{ t('admin.matching.notStated') }}</span>
                    </p>
                    <p class="min-w-0 text-sm wrap-break-word text-ink">
                      <span class="text-xs text-muted sm:hidden">{{ t('admin.matching.columns.product') }}: </span>
                      <template v-if="row.candidate">
                        {{ row.candidate }}
                      </template>
                      <span
                        v-else
                        class="text-muted italic"
                      >{{ t('admin.matching.notSet') }}</span>
                    </p>
                  </li>
                </ul>
              </section>

              <!-- actions -->
              <section
                v-if="!selected.decision"
                class="flex flex-col gap-3 border-t border-line pt-4"
                aria-labelledby="match-actions-heading"
              >
                <h3
                  id="match-actions-heading"
                  class="text-sm font-semibold text-ink"
                >
                  {{ t('admin.matching.actionsTitle') }}
                </h3>
                <OAlert
                  v-if="activeCandidate && !exactAllowed"
                  tone="warn"
                >
                  <span id="match-exact-blocked">{{ t('admin.matching.exactBlocked', { names: blockingRows.map(row => row.name).join(', ') }) }}</span>
                </OAlert>
                <div class="flex flex-col gap-2 sm:flex-row sm:flex-wrap">
                  <OButton
                    icon-left="check"
                    :disabled="!exactAllowed"
                    :aria-describedby="activeCandidate && !exactAllowed ? 'match-exact-blocked' : undefined"
                    @click="apply('EXACT')"
                  >
                    {{ t('admin.matching.actions.exact') }}
                  </OButton>
                  <OButton
                    variant="secondary"
                    icon-left="compare"
                    :disabled="!activeCandidate"
                    @click="openDialog('ALLOWED_ANALOG')"
                  >
                    {{ t('admin.matching.actions.analog') }}
                  </OButton>
                  <OButton
                    variant="secondary"
                    icon-left="question"
                    @click="apply('NEEDS_CONFIRMATION')"
                  >
                    {{ t('admin.matching.actions.needsConfirmation') }}
                  </OButton>
                  <OButton
                    variant="danger"
                    icon-left="x"
                    @click="openDialog('UNSUITABLE')"
                  >
                    {{ t('admin.matching.actions.unsuitable') }}
                  </OButton>
                  <OButton
                    variant="ghost"
                    icon-left="search"
                    @click="openSearch"
                  >
                    {{ t('admin.matching.actions.other') }}
                  </OButton>
                </div>
                <ul class="flex list-disc flex-col gap-1 pl-4 text-xs text-muted">
                  <li>{{ t('admin.matching.hints.analog') }}</li>
                  <li>{{ t('admin.matching.hints.needsConfirmation') }}</li>
                  <li>{{ t('admin.matching.hints.unsuitable') }}</li>
                </ul>
              </section>
            </OCard>
          </section>
        </div>
      </template>
    </div>

    <!-- differences / reason -->
    <ODialog
      v-model:open="dialogOpen"
      :title="dialogMode === 'ALLOWED_ANALOG' ? t('admin.matching.dialog.analogTitle') : t('admin.matching.dialog.unsuitableTitle')"
      :description="dialogMode === 'ALLOWED_ANALOG' ? t('admin.matching.dialog.analogText') : t('admin.matching.dialog.unsuitableText')"
    >
      <OForm
        :id="FORM_ID"
        :form="form"
      >
        <OFormTextarea
          name="text"
          :label="dialogMode === 'ALLOWED_ANALOG' ? t('admin.matching.dialog.differencesLabel') : t('admin.matching.dialog.reasonLabel')"
          :hint="dialogMode === 'ALLOWED_ANALOG' ? t('admin.matching.dialog.differencesHint') : t('admin.matching.dialog.reasonHint')"
          :rows="5"
          :maxlength="1000"
          counter
          required
        />
      </OForm>
      <template #footer>
        <OButton
          variant="secondary"
          @click="dialogOpen = false"
        >
          {{ t('admin.common.cancel') }}
        </OButton>
        <OButton
          type="submit"
          :form="FORM_ID"
          :variant="dialogMode === 'ALLOWED_ANALOG' ? 'primary' : 'danger'"
          :icon-left="dialogMode === 'ALLOWED_ANALOG' ? 'compare' : 'x'"
        >
          {{ dialogMode === 'ALLOWED_ANALOG' ? t('admin.matching.dialog.confirmAnalog') : t('admin.matching.dialog.confirmUnsuitable') }}
        </OButton>
      </template>
    </ODialog>

    <!-- another product -->
    <ODialog
      v-model:open="searchOpen"
      :title="t('admin.matching.search.title')"
      :description="t('admin.matching.search.text')"
    >
      <div class="flex flex-col gap-3">
        <OInput
          v-model="searchQuery"
          type="search"
          icon-left="search"
          clearable
          :label="t('admin.matching.search.label')"
          :placeholder="t('admin.matching.search.placeholder')"
        />
        <p
          v-if="!searchQuery.trim()"
          class="text-xs text-muted"
        >
          {{ t('admin.matching.search.hint') }}
        </p>
        <OEmptyState
          v-else-if="searchResults.length === 0"
          kind="nothing-found"
          :title="t('admin.matching.search.noneTitle')"
          :description="t('admin.matching.search.noneText')"
        />
        <ul
          v-else
          class="flex flex-col gap-2"
        >
          <li
            v-for="item in searchResults"
            :key="item.id"
          >
            <button
              type="button"
              class="flex w-full min-w-0 flex-col gap-0.5 rounded-field border border-line bg-surface px-3 py-2 text-left transition-colors duration-short hover:bg-canvas"
              @click="pickProduct(item.id)"
            >
              <span class="text-sm font-medium wrap-break-word text-ink">{{ item.name.ru }}</span>
              <span class="text-xs text-muted">{{ [categoryById(item.categoryId)?.name.ru, item.brand].filter(Boolean).join(' · ') }}</span>
            </button>
          </li>
        </ul>
      </div>
    </ODialog>
  </div>
</template>
