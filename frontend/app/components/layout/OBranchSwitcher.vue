<script setup lang="ts">
import type { MenuItem } from '~/utils/menu'

/**
 * Current delivery branch of the cafe (D-13), picked like an address in a food-delivery app.
 * A purchase belongs to ONE branch (C-01), so the choice scopes catalog coverage and new drafts.
 * A branch without a delivery zone is shown as «зона не указана» — never assumed.
 */
type BranchOption = { id: string, name: string, address: string, zone: string | null }

const props = withDefaults(defineProps<{
  branches: BranchOption[]
  /** Hide the address line (mobile header). */
  compact?: boolean
  /** Link to branch management; omitted when the user may not manage branches. */
  manageTo?: string
}>(), {
  compact: false,
  manageTo: undefined,
})

const selected = defineModel<string | null>({ default: null })

const { t } = useI18n()

const current = computed(() => props.branches.find(branch => branch.id === selected.value) ?? props.branches[0] ?? null)

const items = computed<MenuItem[]>(() => [
  { type: 'label', id: 'label', label: t('shell.branch.choose') },
  ...props.branches.map((branch): MenuItem => ({
    id: branch.id,
    label: branch.name,
    hint: branch.zone ? `${branch.address} · ${branch.zone}` : `${branch.address} · ${t('shell.branch.noZone')}`,
    checked: branch.id === current.value?.id,
    onSelect: () => {
      selected.value = branch.id
    },
  })),
  ...(props.manageTo
    ? [{ type: 'separator', id: 'sep' } as const, { id: 'manage', label: t('shell.branch.manage'), icon: 'settings', to: props.manageTo } as const]
    : []),
])
</script>

<template>
  <ODropdownMenu
    v-if="current"
    :items="items"
    :label="t('shell.branch.choose')"
    align="start"
  >
    <template #trigger>
      <button
        type="button"
        data-tour="branch"
        class="flex min-h-11 max-w-full min-w-0 items-center gap-2.5 rounded-control border border-line bg-surface px-3 py-1.5 text-start transition-colors duration-short hover:bg-canvas"
        :aria-label="t('shell.branch.current', { name: current.name })"
      >
        <span class="grid size-7 shrink-0 place-items-center rounded-control bg-mint text-action">
          <OIcon
            name="pin"
            :size="16"
          />
        </span>
        <span class="min-w-0 flex-1">
          <span class="block truncate text-sm font-semibold text-ink">{{ current.name }}</span>
          <span
            v-if="!props.compact"
            class="block truncate text-xs text-muted"
          >{{ current.zone ?? t('shell.branch.noZone') }}</span>
        </span>
        <OIcon
          name="down"
          :size="16"
          class="shrink-0 text-muted"
        />
      </button>
    </template>
  </ODropdownMenu>
</template>
