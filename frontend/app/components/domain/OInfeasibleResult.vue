<script setup lang="ts">
import type { InfeasibleReason } from '~/utils/purchase-view'

/**
 * «Нет допустимого варианта» (C-07, §8.7, §9): the blocking reasons in plain words and a way for
 * the USER to revise the constraints. The component never relaxes anything: `edit-constraints`
 * only asks the parent to open the constraints editor, optionally focused on one constraint key.
 */
const props = withDefaults(defineProps<{
  reasons: InfeasibleReason[]
  /** Constraints that were applied, e.g. «20 л», «перепокупка запрещена». */
  appliedConstraints?: string[]
}>(), {
  appliedConstraints: () => [],
})

const emit = defineEmits<{ 'edit-constraints': [constraint?: string] }>()
</script>

<template>
  <OAlert
    tone="error"
    :title="$t('status.result.no_feasible_option')"
  >
    <p class="leading-relaxed">
      {{ $t('purchase.infeasible.intro') }}
    </p>

    <section class="mt-3">
      <h4 class="text-xs font-semibold tracking-wide text-muted uppercase">
        {{ $t('purchase.infeasible.reasons') }}
      </h4>
      <ul class="mt-2 flex flex-col gap-2">
        <li
          v-for="reason in props.reasons"
          :key="reason.id"
          class="flex flex-col items-start gap-1.5 rounded-field bg-surface p-3"
        >
          <p class="leading-relaxed">
            {{ reason.text }}
          </p>
          <OButton
            v-if="reason.constraint"
            variant="ghost"
            size="sm"
            icon-left="sliders"
            @click="emit('edit-constraints', reason.constraint.key)"
          >
            {{ $t('purchase.infeasible.reviewConstraint', { name: reason.constraint.label }) }}
          </OButton>
        </li>
      </ul>
    </section>

    <section
      v-if="props.appliedConstraints.length > 0"
      class="mt-3"
    >
      <h4 class="text-xs font-semibold tracking-wide text-muted uppercase">
        {{ $t('purchase.infeasible.applied') }}
      </h4>
      <ul class="mt-2 flex flex-wrap gap-2">
        <li
          v-for="constraint in props.appliedConstraints"
          :key="constraint"
        >
          <OBadge tone="neutral">
            {{ constraint }}
          </OBadge>
        </li>
      </ul>
    </section>

    <p class="mt-3 text-xs text-muted">
      {{ $t('purchase.infeasible.noAuto') }}
    </p>

    <template #actions>
      <OButton
        variant="primary"
        icon-left="sliders"
        @click="emit('edit-constraints')"
      >
        {{ $t('purchase.infeasible.edit') }}
      </OButton>
    </template>
  </OAlert>
</template>
