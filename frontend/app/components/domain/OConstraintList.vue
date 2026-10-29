<script setup lang="ts">
import {
  formatConstraintDate,
  isConstraintSet,
  needsClarification,
  type ConstraintKey,
  type ConstraintView,
} from '~/utils/catalog-view'
import type { IconName } from '~/utils/icons'

/**
 * Purchase constraints (C-06). Each row shows its value or «Не задано»; an address or delivery
 * date that is missing is flagged «Нужно уточнить до расчёта» and never treated as confirmed (C-01).
 * Analogs and surplus from packaging are OFF unless the cafe turned them on — an unset toggle
 * reads as «не разрешены», never as consent. `editable` adds an «Изменить» action per row
 * (emits `edit` with the row key); changing a constraint makes the old result stale, which the
 * parent handles.
 */
const props = withDefaults(defineProps<{
  constraints: ConstraintView[]
  editable?: boolean
}>(), {
  editable: false,
})

const emit = defineEmits<{ edit: [key: ConstraintKey] }>()

const { t } = useI18n()

const icons: Record<ConstraintKey, IconName> = {
  deliveryAddress: 'pin',
  deliveryDate: 'calendar',
  allowedSuppliers: 'store',
  maxSuppliers: 'list',
  requiredAttributes: 'filter',
  analogsAllowed: 'compare',
  overbuyAllowed: 'package',
}

type Row = {
  key: ConstraintKey
  label: string
  icon: IconName
  /** Plain text value; `chips` for lists; `toggle` for on/off options. */
  text?: string
  chips?: string[]
  toggle?: 'on' | 'off' | 'unset'
  missing: boolean
  needsClarification: boolean
}

const toRow = (constraint: ConstraintView): Row => {
  const { key, value } = constraint
  const base = {
    key,
    label: t(`catalog.constraints.label.${key}`),
    icon: icons[key],
    needsClarification: needsClarification(constraint),
  }

  if (key === 'analogsAllowed' || key === 'overbuyAllowed') {
    const toggle = typeof value === 'boolean' ? (value ? 'on' : 'off') : 'unset'
    return { ...base, toggle, missing: false }
  }
  if (!isConstraintSet(value)) {
    return { ...base, text: t('catalog.constraints.notSet'), missing: true }
  }
  if (Array.isArray(value)) {
    return { ...base, chips: value, missing: false }
  }
  if (key === 'deliveryDate' && typeof value === 'string') {
    return { ...base, text: formatConstraintDate(value), missing: false }
  }
  if (key === 'maxSuppliers' && typeof value === 'number') {
    return { ...base, text: t('catalog.constraints.maxSuppliersValue', { count: value }), missing: false }
  }
  return { ...base, text: String(value), missing: false }
}

const rows = computed(() => props.constraints.map(toRow))
</script>

<template>
  <ul
    class="flex flex-col divide-y divide-line rounded-component border border-line bg-surface"
    :aria-label="$t('catalog.constraints.title')"
  >
    <li
      v-for="row in rows"
      :key="row.key"
      class="flex flex-wrap items-start gap-x-3 gap-y-2 px-4 py-3"
    >
      <OIcon
        :name="row.icon"
        :size="18"
        class="mt-0.5 text-action"
      />
      <div class="flex min-w-0 flex-1 flex-col gap-1">
        <p class="text-xs text-muted">
          {{ row.label }}
        </p>
        <ul
          v-if="row.chips"
          class="flex flex-wrap gap-1.5"
        >
          <li
            v-for="chip in row.chips"
            :key="chip"
          >
            <OBadge>{{ chip }}</OBadge>
          </li>
        </ul>
        <p
          v-else-if="row.toggle"
          class="text-sm"
          :class="row.toggle === 'on' ? 'font-semibold text-ink' : 'text-muted'"
        >
          {{ $t(`catalog.constraints.toggle.${row.key}.${row.toggle}`) }}
        </p>
        <p
          v-else
          class="text-sm"
          :class="row.missing ? 'text-muted' : 'font-semibold text-ink'"
        >
          {{ row.text }}
        </p>
        <div v-if="row.needsClarification">
          <OBadge
            tone="warn"
            icon="question"
          >
            {{ $t('catalog.constraints.needsBeforeCalc') }}
          </OBadge>
        </div>
      </div>
      <OButton
        v-if="props.editable"
        variant="ghost"
        size="sm"
        :aria-label="$t('catalog.constraints.editFor', { name: row.label })"
        @click="emit('edit', row.key)"
      >
        {{ $t('catalog.constraints.edit') }}
      </OButton>
    </li>
  </ul>
</template>
