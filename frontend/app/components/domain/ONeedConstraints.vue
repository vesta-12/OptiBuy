<script setup lang="ts">
import type { Branch } from '~/utils/api-types'
import type { Cart, CartConstraints, SupplierMode, SupplierRef } from '~/utils/api-types-procurement'
import { formatConstraintDate, type ConstraintView } from '~/utils/catalog-view'

/**
 * Conditions of the need (C-06; F-PRC-06): the branch to deliver to, the desired date, which
 * suppliers may be used, suppliers to exclude and the number of suppliers. The system never
 * breaks these without the user's decision. Every change emits the WHOLE constraints object
 * (`PUT …/constraints` replaces it as a whole). «Мои поставщики» is deferred: shown, not selectable.
 */
const props = defineProps<{
  cart: Cart
  canEdit: boolean
  suppliers: SupplierRef[]
  branches: Branch[]
  /** Today as `YYYY-MM-DD` in the browser; the date cannot be earlier. */
  today: string
}>()

const emit = defineEmits<{
  'update:constraints': [constraints: CartConstraints]
  'update:branch': [branchId: string]
}>()

const { t } = useI18n()

const constraints = computed(() => props.cart.constraints)

const change = (patch: Partial<CartConstraints>) => {
  emit('update:constraints', { ...constraints.value, ...patch })
}

/* ---------------------------------------------------------------- branch */

const branchOptions = computed(() => props.branches.map(branch => ({
  value: branch.id,
  label: branch.deliveryZoneName ? `${branch.name} · ${branch.deliveryZoneName}` : branch.name,
})))
const setBranch = (value: string | null) => {
  if (value && value !== props.cart.branch?.id) {
    emit('update:branch', value)
  }
}

/* ---------------------------------------------------------------- date */

const addDays = (iso: string, days: number): string => {
  const date = new Date(`${iso}T12:00:00Z`)
  date.setUTCDate(date.getUTCDate() + days)
  return date.toISOString().slice(0, 10)
}
const dateShortcuts = computed(() => [addDays(props.today, 1), addDays(props.today, 2)])

const setDate = (value: string | number | null) => {
  const text = value === null ? '' : String(value)
  change({ desiredDeliveryDate: text === '' ? null : text })
}

/* ---------------------------------------------------------------- suppliers */

const modeOptions = computed(() => [
  { value: 'ANY', label: t('cart.constraints.suppliers.any'), description: t('cart.constraints.suppliers.anyHint') },
  {
    value: 'MY_SUPPLIERS_ONLY',
    label: t('cart.constraints.suppliers.mine'),
    description: t('cart.constraints.suppliers.mineSoon'),
    disabled: true,
  },
  { value: 'SELECTED_ONLY', label: t('cart.constraints.suppliers.selected'), description: t('cart.constraints.suppliers.selectedHint') },
])

const setMode = (value: string | null) => {
  if (value === 'ANY' || value === 'SELECTED_ONLY') {
    change({ supplierMode: value as SupplierMode })
  }
}

const toggle = (list: 'selectedSupplierIds' | 'excludedSupplierIds', id: string, checked: boolean) => {
  const current = constraints.value[list]
  change({ [list]: checked ? [...new Set([...current, id])] : current.filter(item => item !== id) })
}

const maxOptions = computed(() => [
  { value: 'none', label: t('cart.constraints.max.none') },
  { value: '1', label: t('cart.constraints.max.one') },
  { value: '2', label: t('cart.constraints.max.two') },
  { value: '3', label: t('cart.constraints.max.three') },
])
const setMax = (value: string | null) => {
  change({ maxSuppliers: value === null || value === 'none' ? null : Number(value) })
}

/* ---------------------------------------------------------------- read-only view */

const nameOf = (id: string): string => props.suppliers.find(supplier => supplier.id === id)?.name ?? id

const views = computed<ConstraintView[]>(() => {
  const { desiredDeliveryDate, supplierMode, selectedSupplierIds, maxSuppliers } = constraints.value
  return [
    { key: 'deliveryAddress', value: props.cart.branch?.name ?? null },
    { key: 'deliveryDate', value: desiredDeliveryDate },
    {
      key: 'allowedSuppliers',
      value: supplierMode === 'SELECTED_ONLY' ? selectedSupplierIds.map(nameOf) : t('cart.constraints.suppliers.any'),
    },
    { key: 'maxSuppliers', value: maxSuppliers },
  ]
})

const excludedOpen = ref(constraints.value.excludedSupplierIds.length > 0)
const excludedCount = computed(() => constraints.value.excludedSupplierIds.length)
</script>

<template>
  <OConstraintList
    v-if="!canEdit"
    :constraints="views"
  />

  <div
    v-else
    class="flex flex-col gap-5"
  >
    <OSelect
      id="cart-branch"
      :model-value="cart.branch?.id ?? null"
      :options="branchOptions"
      :label="t('cart.constraints.branch.label')"
      :hint="t('cart.constraints.branch.hint')"
      :placeholder="t('cart.constraints.branch.placeholder')"
      required
      @update:model-value="setBranch"
    />

    <div class="flex flex-col gap-2">
      <OInput
        id="cart-delivery-date"
        type="date"
        :model-value="constraints.desiredDeliveryDate ?? ''"
        :min="today"
        :label="t('cart.constraints.date.label')"
        :hint="t('cart.constraints.date.hint')"
        required
        @update:model-value="setDate"
      />
      <div
        class="flex flex-wrap gap-2"
        role="group"
        :aria-label="t('cart.constraints.date.shortcuts')"
      >
        <OChip
          v-for="date in dateShortcuts"
          :key="date"
          :pressed="constraints.desiredDeliveryDate === date"
          @update:pressed="setDate(date)"
        >
          {{ formatConstraintDate(date) }}
        </OChip>
      </div>
    </div>

    <div
      id="cart-suppliers"
      class="flex flex-col gap-3"
    >
      <ORadioGroup
        :model-value="constraints.supplierMode"
        :options="modeOptions"
        :label="t('cart.constraints.suppliers.label')"
        @update:model-value="setMode"
      />
      <fieldset
        v-if="constraints.supplierMode === 'SELECTED_ONLY'"
        class="flex min-w-0 flex-col gap-3 rounded-field bg-canvas p-3"
      >
        <legend class="px-1 text-xs font-semibold text-muted">
          {{ t('cart.constraints.suppliers.pick') }}
        </legend>
        <p
          v-if="suppliers.length === 0"
          class="text-sm text-muted"
        >
          {{ t('cart.constraints.suppliers.none') }}
        </p>
        <OCheckbox
          v-for="supplier in suppliers"
          :key="supplier.id"
          :model-value="constraints.selectedSupplierIds.includes(supplier.id)"
          :label="supplier.name"
          :description="supplier.isMySupplier ? t('cart.constraints.suppliers.mineTag') : undefined"
          :disabled="constraints.excludedSupplierIds.includes(supplier.id)"
          @update:model-value="toggle('selectedSupplierIds', supplier.id, $event === true)"
        />
      </fieldset>

      <div class="flex flex-col gap-2">
        <OButton
          variant="ghost"
          size="sm"
          class="self-start"
          :aria-expanded="excludedOpen"
          aria-controls="cart-excluded"
          :icon-left="excludedOpen ? 'minus' : 'plus'"
          @click="excludedOpen = !excludedOpen"
        >
          {{ excludedCount > 0 ? t('cart.constraints.excluded.withCount', { count: excludedCount }) : t('cart.constraints.excluded.title') }}
        </OButton>
        <fieldset
          v-show="excludedOpen"
          id="cart-excluded"
          class="flex min-w-0 flex-col gap-3 rounded-field bg-canvas p-3"
        >
          <legend class="px-1 text-xs font-semibold text-muted">
            {{ t('cart.constraints.excluded.legend') }}
          </legend>
          <OCheckbox
            v-for="supplier in suppliers"
            :key="supplier.id"
            :model-value="constraints.excludedSupplierIds.includes(supplier.id)"
            :label="supplier.name"
            :disabled="constraints.selectedSupplierIds.includes(supplier.id)"
            @update:model-value="toggle('excludedSupplierIds', supplier.id, $event === true)"
          />
        </fieldset>
      </div>
    </div>

    <OSelect
      :model-value="constraints.maxSuppliers === null ? 'none' : String(constraints.maxSuppliers)"
      :options="maxOptions"
      :label="t('cart.constraints.max.label')"
      :hint="t('cart.constraints.max.hint')"
      @update:model-value="setMax"
    />

    <p class="text-xs text-muted">
      {{ t('cart.constraints.autosave') }}
    </p>
  </div>
</template>
