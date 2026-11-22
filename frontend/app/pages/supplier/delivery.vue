<script setup lang="ts">
import { useForm, useSelector } from '@tanstack/vue-form'
import { z } from 'zod'
import { toApiError } from '~/utils/api-client'
import type { Tri, Weekday } from '~/utils/api-types-catalog'
import { formatDate, formatMoney } from '~/utils/format'
import { addressLine } from '~/utils/supplier-address'
import {
  COST_KINDS,
  WEEKDAYS,
  deliveryFieldPath,
  deliveryFormToInput,
  deliveryToForm,
  hasValidDecimals,
  kzt,
  type CostKind,
  type DeliveryFormValues,
  type ZoneDraft,
} from '~/utils/supplier-view'

/**
 * Условия доставки (D-09, OPEN-05, F-SUP-07, S-03) на настоящем API. Условия задаёт поставщик: по
 * районам Алматы, с правилом стоимости, сроком, днями и временем приёма заказов, плюс минимальный
 * заказ. Что не заполнено — «не указано», а не «бесплатно» и не 0. «Бесплатно» выбирается только
 * явно. Район, которого нет в условиях, — «не обслуживается». Меняет только DELIVERY_MANAGE.
 */
definePageMeta({ layout: 'supplier' })

const { t } = useI18n()
useHead({ title: () => t('supplierCabinet.delivery.title') })

const { can } = useSession()
const { toast } = useToast()
const { handle } = useErrorHandling()
const state = useDeliveryTerms()
const editable = computed(() => can('DELIVERY_MANAGE'))

const terms = computed(() => state.terms.value)
const loading = computed(() => state.pending.value && terms.value === null)
const failed = computed(() => state.error.value !== null)

useTour('supplier-delivery', { ready: () => !loading.value && !failed.value && terms.value !== null && editable.value })
const everFilled = computed(() => terms.value?.updatedAt != null)
const updatedAt = computed(() => terms.value?.updatedAt ?? null)

/* ------------------------------------------------------------------ form */

const positive = (value: number | null) => value !== null && value > 0
const TIME = /^([01]\d|2[0-3]):[0-5]\d$/

const money = z.number().refine(hasValidDecimals, t('supplierCabinet.delivery.errors.fixedCost')).nullable()

const schema = z.object({
  zones: z.array(z.object({
    zoneId: z.string(),
    zoneName: z.string(),
    served: z.boolean(),
    costKind: z.enum(COST_KINDS),
    fixedCost: money,
    freeFrom: money,
    belowCost: money,
    leadTimeDays: z.number().int(t('supplierCabinet.delivery.errors.leadTime')).min(0, t('supplierCabinet.delivery.errors.leadTime')).max(30, t('supplierCabinet.delivery.errors.leadTime')).nullable(),
    deliveryDays: z.array(z.enum(WEEKDAYS)),
    cutoffTime: z.string().refine(value => value === '' || TIME.test(value), t('supplierCabinet.delivery.errors.cutoff')),
  })),
  minKind: z.enum(['UNKNOWN', 'NONE', 'AMOUNT']),
  minAmount: money,
  minIncludes: z.enum(['UNKNOWN', 'YES', 'NO']),
  pickupAvailable: z.boolean(),
  pickupNoteRu: z.string().max(500, t('supplierCabinet.delivery.errors.notes')),
  pickupNoteKk: z.string().max(500, t('supplierCabinet.delivery.errors.notes')),
  notesRu: z.string().max(500, t('supplierCabinet.delivery.errors.notes')),
  notesKk: z.string().max(500, t('supplierCabinet.delivery.errors.notes')),
}).superRefine((value, ctx) => {
  value.zones.forEach((zone, index) => {
    if (!zone.served) {
      return
    }
    // A zero is not «бесплатно»: free delivery is its own explicit rule.
    if (zone.costKind === 'FIXED' && !positive(zone.fixedCost)) {
      ctx.addIssue({ code: 'custom', path: ['zones', index, 'fixedCost'], message: t('supplierCabinet.delivery.errors.fixedCost') })
    }
    if (zone.costKind === 'FREE_FROM') {
      if (!positive(zone.freeFrom)) {
        ctx.addIssue({ code: 'custom', path: ['zones', index, 'freeFrom'], message: t('supplierCabinet.delivery.errors.freeFrom') })
      }
      if (zone.belowCost !== null && zone.belowCost <= 0) {
        ctx.addIssue({ code: 'custom', path: ['zones', index, 'belowCost'], message: t('supplierCabinet.delivery.errors.belowCost') })
      }
    }
  })
  if (value.minKind === 'AMOUNT' && !positive(value.minAmount)) {
    ctx.addIssue({ code: 'custom', path: ['minAmount'], message: t('supplierCabinet.delivery.errors.minAmount') })
  }
  if (value.pickupAvailable && value.pickupNoteRu.trim() === '' && value.pickupNoteKk.trim() !== '') {
    ctx.addIssue({ code: 'custom', path: ['pickupNoteRu'], message: t('supplierCabinet.delivery.errors.notesRuFirst') })
  }
  if (value.notesRu.trim() === '' && value.notesKk.trim() !== '') {
    ctx.addIssue({ code: 'custom', path: ['notesRu'], message: t('supplierCabinet.delivery.errors.notesRuFirst') })
  }
})

const blank: DeliveryFormValues = { zones: [], minKind: 'UNKNOWN', minAmount: null, minIncludes: 'UNKNOWN', pickupAvailable: false, pickupNoteRu: '', pickupNoteKk: '', notesRu: '', notesKk: '' }

const form = useForm({
  defaultValues: blank,
  validators: { onBlur: schema, onSubmit: schema },
  canSubmitWhenInvalid: true,
  onSubmit: async ({ value }) => {
    try {
      const saved = await state.save(deliveryFormToInput(value))
      form.reset(deliveryToForm(saved, zoneRows.value))
      toast({
        title: t('supplierCabinet.delivery.saved.title'),
        description: t('supplierCabinet.delivery.saved.description'),
        tone: 'success',
      })
    }
    catch (error) {
      const apiError = toApiError(error)
      handle(apiError, { form, mapField: field => deliveryFieldPath(field, form.state.values) })
      if (apiError.code === 'CONCURRENT_MODIFICATION') {
        await state.refresh()
      }
    }
  },
})

/** Every zone of the city is a row; the names do not change while the user edits. */
const zoneRows = shallowRef<{ id: string, name: string }[]>([])
watch([terms, state.zones], ([value, zones], [previous]) => {
  if (!value || zones.length === 0 || (value.version === previous?.version && zoneRows.value.length > 0)) {
    return
  }
  zoneRows.value = zones.map(zone => ({ id: zone.id, name: zone.name }))
  form.reset(deliveryToForm(value, zoneRows.value))
}, { immediate: true })

const values = useSelector(form.store, state => state.values)
// Which amount fields each zone shows depends on «обслуживаем» and the rule; subscribe to just that.
const zoneSignature = useSelector(form.store, state => state.values.zones.map(zone => `${zone.served ? 1 : 0}:${zone.costKind}`).join('|'))
const zoneInfo = (index: number): { served: boolean, costKind: CostKind } => {
  const [served, costKind] = (zoneSignature.value.split('|')[index] ?? '0:UNKNOWN').split(':')
  return { served: served === '1', costKind: costKind as CostKind }
}
const minKind = useSelector(form.store, state => state.values.minKind)
const pickupAvailable = useSelector(form.store, state => state.values.pickupAvailable)

// D-38: pickup is from the profile's address (D-37); without one the cafe cannot know where to come.
const profileState = useOwnSupplierProfile()
const profileAddress = computed(() => profileState.profile.value?.address ?? null)
const profileAddressLine = computed(() => (profileAddress.value ? addressLine(profileAddress.value, t('ui.addressFields.cityAlmaty')) : null))
const profileLoaded = computed(() => profileState.profile.value !== null)

const costOptions = computed(() => COST_KINDS.map(kind => ({ value: kind, label: t(`supplierCabinet.delivery.cost.${kind}`) })))
const minKindOptions = computed(() => (['UNKNOWN', 'NONE', 'AMOUNT'] as const).map(kind => ({ value: kind, label: t(`supplierCabinet.delivery.minimum.kind.${kind}`) })))
const includesOptions = computed(() => (['UNKNOWN', 'YES', 'NO'] as Tri[]).map(kind => ({ value: kind, label: t(`supplierCabinet.delivery.minimum.includes.${kind}`) })))

const toggleDay = (current: unknown, day: Weekday): Weekday[] => {
  const list = Array.isArray(current) ? (current as Weekday[]) : []
  return list.includes(day) ? list.filter(item => item !== day) : WEEKDAYS.filter(item => item === day || list.includes(item))
}

/* ------------------------------------------------------------------ preview «Так увидит кафе» */

const previewZoneId = ref<string | null>(null)
watch(zoneRows, (rows) => {
  if (previewZoneId.value === null) {
    previewZoneId.value = values.value.zones.find(zone => zone.served)?.zoneId ?? rows[0]?.id ?? null
  }
})
const previewOptions = computed(() => zoneRows.value.map(zone => ({ value: zone.id, label: zone.name })))

const money_ = (amount: number) => formatMoney(kzt(amount)) ?? ''
const costText = (zone: ZoneDraft): string | null => {
  switch (zone.costKind) {
    case 'FIXED': return zone.fixedCost !== null && zone.fixedCost > 0 ? money_(zone.fixedCost) : null
    case 'FREE': return t('supplierCabinet.delivery.preview.free')
    case 'FREE_FROM':
      if (zone.freeFrom === null || zone.freeFrom <= 0) {
        return null
      }
      return zone.belowCost !== null && zone.belowCost > 0
        ? t('supplierCabinet.delivery.preview.freeFrom', { threshold: money_(zone.freeFrom), below: money_(zone.belowCost) })
        : t('supplierCabinet.delivery.preview.freeFromUnknown', { threshold: money_(zone.freeFrom) })
    case 'BY_AGREEMENT': return t('supplierCabinet.delivery.preview.byAgreement')
    default: return null
  }
}

const previewItems = computed(() => {
  const zone = values.value.zones.find(item => item.zoneId === previewZoneId.value)
  if (!zone) {
    return []
  }
  const filled = everFilled.value || values.value.zones.some(item => item.served)
  const minimum = values.value.minKind === 'NONE'
    ? t('supplierCabinet.delivery.preview.noMinimum')
    : values.value.minKind === 'AMOUNT' && positive(values.value.minAmount)
      ? `${money_(values.value.minAmount ?? 0)} · ${t(`supplierCabinet.delivery.minimum.includesPreview.${values.value.minIncludes}`)}`
      : null
  return [
    { term: t('supplierCabinet.delivery.preview.coverage'), value: !filled ? null : zone.served ? t('supplierCabinet.delivery.preview.served') : t('supplierCabinet.delivery.preview.notServed') },
    { term: t('supplierCabinet.delivery.preview.cost'), value: zone.served ? costText(zone) : null },
    { term: t('supplierCabinet.delivery.preview.lead'), value: zone.served && zone.leadTimeDays !== null ? t('supplierCabinet.delivery.preview.leadValue', { days: zone.leadTimeDays }) : null },
    { term: t('supplierCabinet.delivery.preview.days'), value: zone.served && zone.deliveryDays.length > 0 ? zone.deliveryDays.map(day => t(`supplierCabinet.weekdays.short.${day}`)).join(', ') : null },
    { term: t('supplierCabinet.delivery.preview.cutoff'), value: zone.served && zone.cutoffTime !== '' ? t('supplierCabinet.delivery.preview.cutoffValue', { time: zone.cutoffTime }) : null },
    { term: t('supplierCabinet.delivery.preview.minimum'), value: minimum },
    { term: t('supplierCabinet.delivery.preview.pickup'), value: values.value.pickupAvailable ? t('supplierCabinet.delivery.preview.pickupYes') : t('supplierCabinet.delivery.preview.pickupNo') },
  ]
})

const unknownText = computed(() => t('supplierCabinet.delivery.preview.notSpecified'))
</script>

<template>
  <div>
    <OPageHeader
      :title="$t('supplierCabinet.delivery.title')"
      :description="$t('supplierCabinet.delivery.description')"
      :back="{ to: '/supplier', label: $t('supplierCabinet.common.backToOverview') }"
    />

    <div
      v-if="loading"
      class="grid grid-cols-1 gap-6 @4xl:grid-cols-[minmax(0,3fr)_minmax(0,2fr)]"
      aria-busy="true"
    >
      <div class="flex flex-col gap-3">
        <OSkeleton
          v-for="index in 4"
          :key="index"
          shape="block"
          height="5rem"
        />
      </div>
      <OSkeleton
        shape="block"
        height="16rem"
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
      :title="$t('supplierCabinet.common.errorTitle')"
    >
      {{ $t('supplierCabinet.common.errorBody') }}
      <template #actions>
        <OButton
          variant="secondary"
          size="sm"
          icon-left="refresh"
          @click="state.refresh()"
        >
          {{ $t('supplierCabinet.common.retry') }}
        </OButton>
      </template>
    </OAlert>

    <div
      v-else-if="terms"
      class="flex flex-col gap-6"
    >
      <OAlert
        v-if="!everFilled"
        tone="warn"
        :title="$t('supplierCabinet.delivery.notFilled.title')"
      >
        {{ $t('supplierCabinet.delivery.notFilled.body') }}
      </OAlert>
      <OAlert
        v-if="!editable"
        tone="info"
      >
        {{ $t('supplierCabinet.delivery.readOnly') }}
      </OAlert>

      <div class="grid grid-cols-1 gap-6 @4xl:grid-cols-[minmax(0,3fr)_minmax(0,2fr)] @4xl:items-start">
        <OForm
          v-if="editable"
          id="delivery-form"
          :form="form"
          class="min-w-0 gap-6"
        >
          <section
            aria-labelledby="delivery-zones"
            data-tour="delivery-zones"
          >
            <h2
              id="delivery-zones"
              class="mb-1 font-display text-base font-semibold text-ink"
            >
              {{ $t('supplierCabinet.delivery.zones.title') }}
            </h2>
            <p class="mb-3 text-sm text-muted">
              {{ $t('supplierCabinet.delivery.zones.description') }}
            </p>
            <ul class="flex flex-col gap-3">
              <li
                v-for="(zone, index) in zoneRows"
                :key="zone.id"
              >
                <OCard as="article">
                  <div class="flex flex-wrap items-center justify-between gap-3">
                    <h3 class="text-sm font-semibold text-ink">
                      {{ zone.name }}
                    </h3>
                    <OFormSwitch
                      :name="`zones[${index}].served`"
                      :label="$t('supplierCabinet.delivery.zones.served')"
                    />
                  </div>
                  <p
                    v-if="!zoneInfo(index).served"
                    class="text-sm text-muted"
                  >
                    {{ $t('supplierCabinet.delivery.zones.notServed') }}
                  </p>
                  <template v-else>
                    <div class="grid grid-cols-1 gap-3 @3xl:grid-cols-2">
                      <OFormSelect
                        :name="`zones[${index}].costKind`"
                        :label="$t('supplierCabinet.delivery.zones.costKind')"
                        :options="costOptions"
                      />
                      <OFormInput
                        v-if="zoneInfo(index).costKind === 'FIXED'"
                        :name="`zones[${index}].fixedCost`"
                        type="number"
                        inputmode="decimal"
                        suffix="₸"
                        :min="0"
                        :label="$t('supplierCabinet.delivery.zones.fixedCost')"
                        required
                      />
                      <OFormInput
                        v-if="zoneInfo(index).costKind === 'FREE_FROM'"
                        :name="`zones[${index}].freeFrom`"
                        type="number"
                        inputmode="decimal"
                        suffix="₸"
                        :min="0"
                        :label="$t('supplierCabinet.delivery.zones.freeFrom')"
                        required
                      />
                      <OFormInput
                        v-if="zoneInfo(index).costKind === 'FREE_FROM'"
                        :name="`zones[${index}].belowCost`"
                        type="number"
                        inputmode="decimal"
                        suffix="₸"
                        :min="0"
                        :label="$t('supplierCabinet.delivery.zones.belowCost')"
                        :hint="$t('supplierCabinet.delivery.zones.belowCostHint')"
                      />
                    </div>
                    <p
                      class="rounded-field bg-canvas px-3 py-2 text-xs text-muted"
                    >
                      {{ $t(`supplierCabinet.delivery.zones.costNote.${zoneInfo(index).costKind}`) }}
                    </p>
                    <div class="grid grid-cols-1 gap-3 @3xl:grid-cols-2">
                      <OFormInput
                        :name="`zones[${index}].leadTimeDays`"
                        type="number"
                        inputmode="numeric"
                        :min="0"
                        :max="30"
                        :label="$t('supplierCabinet.delivery.zones.leadTime')"
                        :hint="$t('supplierCabinet.delivery.zones.leadTimeHint')"
                      />
                      <OFormInput
                        :name="`zones[${index}].cutoffTime`"
                        type="time"
                        :label="$t('supplierCabinet.delivery.zones.cutoff')"
                        :hint="$t('supplierCabinet.delivery.zones.cutoffHint')"
                      />
                    </div>
                    <OFormField
                      v-slot="field"
                      :name="`zones[${index}].deliveryDays`"
                      :label="$t('supplierCabinet.delivery.zones.days')"
                      fieldset
                    >
                      <div class="flex flex-wrap gap-2">
                        <OChip
                          v-for="day in WEEKDAYS"
                          :key="day"
                          :pressed="Array.isArray(field.value) && field.value.includes(day)"
                          :aria-label="$t(`supplierCabinet.weekdays.long.${day}`)"
                          @update:pressed="field.setValue(toggleDay(field.value, day)); field.onBlur()"
                        >
                          {{ $t(`supplierCabinet.weekdays.short.${day}`) }}
                        </OChip>
                      </div>
                    </OFormField>
                  </template>
                </OCard>
              </li>
            </ul>
          </section>

          <section aria-labelledby="delivery-minimum">
            <OCard>
              <h2
                id="delivery-minimum"
                class="font-display text-base font-semibold text-ink"
              >
                {{ $t('supplierCabinet.delivery.minimum.title') }}
              </h2>
              <p class="text-sm text-muted">
                {{ $t('supplierCabinet.delivery.minimum.description') }}
              </p>
              <div class="grid grid-cols-1 gap-3 @3xl:grid-cols-2">
                <OFormSelect
                  name="minKind"
                  :label="$t('supplierCabinet.delivery.minimum.kindLabel')"
                  :options="minKindOptions"
                />
                <OFormInput
                  v-if="minKind === 'AMOUNT'"
                  name="minAmount"
                  type="number"
                  inputmode="decimal"
                  suffix="₸"
                  :min="0"
                  :label="$t('supplierCabinet.delivery.minimum.amount')"
                  required
                />
              </div>
              <OFormSelect
                v-if="minKind === 'AMOUNT'"
                name="minIncludes"
                :label="$t('supplierCabinet.delivery.minimum.includesLabel')"
                :hint="$t('supplierCabinet.delivery.minimum.includesHint')"
                :options="includesOptions"
              />
            </OCard>
          </section>

          <section aria-labelledby="delivery-pickup">
            <OCard>
              <h2
                id="delivery-pickup"
                class="font-display text-base font-semibold text-ink"
              >
                {{ $t('supplierCabinet.delivery.pickup.title') }}
              </h2>
              <p class="text-sm text-muted">
                {{ $t('supplierCabinet.delivery.pickup.description') }}
              </p>
              <OFormSwitch
                name="pickupAvailable"
                :label="$t('supplierCabinet.delivery.pickup.available')"
              />
              <template v-if="pickupAvailable">
                <p
                  v-if="profileAddressLine"
                  class="flex items-start gap-1.5 rounded-field bg-canvas px-3 py-2 text-sm text-ink"
                  data-test="pickup-address"
                >
                  <OIcon
                    name="pin"
                    :size="16"
                    class="mt-px shrink-0 text-muted"
                    aria-hidden="true"
                  />
                  <span class="min-w-0 break-words">{{ $t('supplierCabinet.delivery.pickup.addressFromProfile', { address: profileAddressLine }) }}</span>
                </p>
                <p
                  v-else-if="profileLoaded"
                  class="flex flex-wrap items-center gap-x-2 rounded-field bg-canvas px-3 py-2 text-sm text-warn"
                  data-test="pickup-no-address"
                >
                  <span>{{ $t('supplierCabinet.delivery.pickup.noAddress') }}</span>
                  <NuxtLink
                    to="/supplier/profile"
                    class="font-semibold text-action"
                  >
                    {{ $t('supplierCabinet.delivery.pickup.fillAddress') }}
                  </NuxtLink>
                </p>
                <OFormTextarea
                  name="pickupNoteRu"
                  :label="$t('supplierCabinet.delivery.pickup.noteRu')"
                  :hint="$t('supplierCabinet.delivery.pickup.noteHint')"
                  :rows="2"
                  :maxlength="500"
                  counter
                />
                <OFormTextarea
                  name="pickupNoteKk"
                  :label="$t('supplierCabinet.delivery.pickup.noteKk')"
                  :rows="2"
                  :maxlength="500"
                  counter
                />
              </template>
            </OCard>
          </section>

          <section aria-labelledby="delivery-notes">
            <OCard>
              <h2
                id="delivery-notes"
                class="font-display text-base font-semibold text-ink"
              >
                {{ $t('supplierCabinet.delivery.notes.title') }}
              </h2>
              <OFormTextarea
                name="notesRu"
                :label="$t('supplierCabinet.delivery.notes.ru')"
                :hint="$t('supplierCabinet.delivery.notes.hint')"
                :rows="3"
                :maxlength="500"
                counter
              />
              <OFormTextarea
                name="notesKk"
                :label="$t('supplierCabinet.delivery.notes.kk')"
                :rows="3"
                :maxlength="500"
                counter
              />
            </OCard>
          </section>

          <div class="flex flex-col items-start gap-2">
            <OFormSubmit
              class="max-md:hidden"
              data-tour="delivery-save"
            >
              {{ $t('supplierCabinet.delivery.save') }}
            </OFormSubmit>
            <p class="text-xs text-muted">
              {{ $t('supplierCabinet.delivery.savedCalcNote') }}
              <template v-if="updatedAt">
                {{ $t('supplierCabinet.delivery.updatedAt', { date: formatDate(updatedAt ?? '') }) }}
              </template>
            </p>
          </div>
        </OForm>

        <aside
          class="flex min-w-0 flex-col gap-4 @4xl:sticky @4xl:top-4"
          :aria-label="$t('supplierCabinet.delivery.preview.title')"
        >
          <OCard>
            <h2 class="font-display text-base font-semibold text-ink">
              {{ $t('supplierCabinet.delivery.preview.title') }}
            </h2>
            <p class="text-sm text-muted">
              {{ $t('supplierCabinet.delivery.preview.description') }}
            </p>
            <OSelect
              v-model="previewZoneId"
              :options="previewOptions"
              :label="$t('supplierCabinet.delivery.preview.zone')"
            />
            <ODescriptionList
              :items="previewItems"
              layout="stacked"
              :unknown-text="unknownText"
            />
            <p class="text-xs text-muted">
              {{ $t('supplierCabinet.delivery.preview.note') }}
            </p>
          </OCard>
        </aside>
      </div>
    </div>

    <OMobileAction v-if="editable && terms">
      <OButton
        type="submit"
        form="delivery-form"
        block
        data-tour="delivery-save"
      >
        {{ $t('supplierCabinet.delivery.save') }}
      </OButton>
    </OMobileAction>
  </div>
</template>
