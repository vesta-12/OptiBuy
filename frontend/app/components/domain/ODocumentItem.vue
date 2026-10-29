<script setup lang="ts">
import type { DocumentView } from '~/utils/catalog-view'
import { formatDate } from '~/utils/format'

/**
 * Supplier document (C-09, S-04). «Предоставлено поставщиком» is not «Проверено»: the verified
 * look appears only for status `verified` and always with its source. An unavailable file shows
 * «Документ недоступен» and carries no status badge at all — it must never look viewed or
 * verified. Restricted documents are marked with a lock; whether this viewer may open one is
 * decided by the backend (`available`), not by hiding a button. An unknown validity period is
 * stated, never guessed. `open` asks the parent to show the file or its card.
 */
const props = withDefaults(defineProps<{
  document: DocumentView
  headingTag?: 'h2' | 'h3' | 'h4'
}>(), {
  headingTag: 'h3',
})

const emit = defineEmits<{ open: [] }>()

const headingId = useId()
const isRestricted = computed(() => props.document.visibility === 'restricted')
const isVerified = computed(() => props.document.status === 'verified')
</script>

<template>
  <OCard
    as="article"
    :aria-labelledby="headingId"
  >
    <template #header>
      <div class="flex min-w-0 items-start gap-3">
        <span
          class="grid h-12 w-10 shrink-0 place-items-center rounded-field border border-line bg-mint text-action"
          :class="!props.document.available && 'opacity-60'"
        >
          <OIcon
            :name="props.document.available ? 'file' : 'lock'"
            :size="22"
          />
        </span>
        <div class="min-w-0">
          <component
            :is="props.headingTag"
            :id="headingId"
            class="text-sm leading-snug font-semibold text-ink"
          >
            {{ props.document.title }}
          </component>
          <div class="mt-1 flex flex-wrap items-center gap-1.5">
            <OBadge size="sm">
              {{ props.document.fileType.toUpperCase() }}
            </OBadge>
            <OBadge
              v-if="isRestricted"
              size="sm"
              icon="lock"
            >
              {{ $t('catalog.document.restricted') }}
            </OBadge>
            <OBadge
              v-else
              size="sm"
            >
              {{ $t('catalog.document.public') }}
            </OBadge>
          </div>
        </div>
      </div>
    </template>

    <p
      v-if="props.document.related?.length"
      class="text-sm text-ink"
    >
      {{ $t('catalog.document.related', { items: props.document.related.join(', ') }) }}
    </p>

    <ul class="flex flex-col gap-0.5 text-xs text-muted">
      <li v-if="props.document.issuedAt">
        {{ $t('catalog.document.issuedAt', { date: formatDate(props.document.issuedAt) }) }}
      </li>
      <li>
        {{ props.document.validUntil
          ? $t('catalog.document.validUntil', { date: formatDate(props.document.validUntil) })
          : $t('catalog.document.validityUnknown') }}
      </li>
    </ul>

    <template v-if="props.document.available">
      <ODataStatus
        kind="document"
        :value="props.document.status"
        :source="props.document.source"
        :updated-at="props.document.updatedAt"
      />
      <p
        v-if="!isVerified"
        class="text-xs leading-relaxed text-muted"
      >
        {{ $t('catalog.document.providedNote') }}
      </p>
    </template>
    <div
      v-else
      class="flex flex-col items-start gap-1.5"
    >
      <OBadge
        tone="warn"
        icon="circlealert"
      >
        {{ $t('catalog.document.unavailable') }}
      </OBadge>
      <p class="text-xs leading-relaxed text-muted">
        {{ $t('catalog.document.unavailableNote') }}
      </p>
    </div>

    <template
      v-if="props.document.available"
      #footer
    >
      <OButton
        variant="secondary"
        size="sm"
        icon-left="eye"
        :aria-label="$t('catalog.document.openFor', { title: props.document.title })"
        @click="emit('open')"
      >
        {{ $t('catalog.document.open') }}
      </OButton>
    </template>
  </OCard>
</template>
