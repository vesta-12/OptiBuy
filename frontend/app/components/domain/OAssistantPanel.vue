<script setup lang="ts">
/**
 * Placeholder for the assistant (§6, A-01…A-03 — P1). Visual context only: it states that the
 * assistant is NOT connected, makes no model calls, has no chat and no input, and sends nothing.
 * `facts` shows the real calculation values an explanation would be built from — they come from
 * the calculation, the assistant never adds discounts, reviews, availability or quality claims.
 */
const props = withDefaults(defineProps<{
  facts?: Array<{ label: string, value: string }>
}>(), {
  facts: () => [],
})

const titleId = useId()
const principles = ['uses', 'noInvent', 'noSend', 'noHidden', 'manual'] as const
const later = ['list', 'explain', 'request'] as const
</script>

<template>
  <OCard
    as="aside"
    variant="mint"
    :aria-labelledby="titleId"
  >
    <template #header>
      <div class="flex min-w-0 items-center gap-2.5">
        <span class="grid size-9 shrink-0 place-items-center rounded-control bg-surface text-action">
          <OIcon
            name="spark"
            :size="18"
          />
        </span>
        <h3
          :id="titleId"
          class="font-display text-base font-semibold text-ink"
        >
          {{ $t('purchase.assistant.title') }}
        </h3>
      </div>
      <OBadge
        tone="neutral"
        icon="pause"
      >
        {{ $t('purchase.assistant.tag') }}
      </OBadge>
    </template>

    <p class="text-sm leading-relaxed text-ink">
      {{ $t('purchase.assistant.lead') }}
    </p>

    <section class="flex flex-col gap-2">
      <h4 class="text-xs font-semibold tracking-wide text-muted uppercase">
        {{ $t('purchase.assistant.principlesTitle') }}
      </h4>
      <ul class="flex flex-col gap-1.5 text-sm text-ink">
        <li
          v-for="principle in principles"
          :key="principle"
          class="flex items-start gap-2"
        >
          <OIcon
            name="shield"
            :size="16"
            class="mt-0.5 shrink-0 text-action"
          />
          {{ $t(`purchase.assistant.${principle}`) }}
        </li>
      </ul>
    </section>

    <section
      v-if="props.facts.length > 0"
      class="flex flex-col gap-2"
    >
      <h4 class="text-xs font-semibold tracking-wide text-muted uppercase">
        {{ $t('purchase.assistant.factsTitle') }}
      </h4>
      <dl class="flex flex-col divide-y divide-line rounded-field bg-surface px-3 text-sm">
        <div
          v-for="fact in props.facts"
          :key="fact.label"
          class="flex flex-wrap items-baseline justify-between gap-x-3 gap-y-0.5 py-2"
        >
          <dt class="text-muted">
            {{ fact.label }}
          </dt>
          <dd class="font-semibold text-ink tabular-nums">
            {{ fact.value }}
          </dd>
        </div>
      </dl>
    </section>

    <section class="flex flex-col gap-2">
      <h4 class="text-xs font-semibold tracking-wide text-muted uppercase">
        {{ $t('purchase.assistant.laterTitle') }}
      </h4>
      <ul class="flex flex-col gap-1.5 text-sm text-muted">
        <li
          v-for="item in later"
          :key="item"
          class="flex items-start gap-2"
        >
          <OIcon
            name="dot"
            :size="16"
            class="mt-0.5 shrink-0"
          />
          {{ $t(`purchase.assistant.later.${item}`) }}
        </li>
      </ul>
    </section>
  </OCard>
</template>
