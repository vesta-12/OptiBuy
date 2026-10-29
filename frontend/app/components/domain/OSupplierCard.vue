<script setup lang="ts">
import { contactHref, type SupplierContactChannel, type SupplierSummary } from '~/utils/catalog-view'
import { formatDate, isKnownAmount } from '~/utils/format'
import type { IconName } from '~/utils/icons'

/**
 * Supplier summary (C-09, C-05, S-01). Every field is shown as known or as explicitly unknown:
 * a missing minimum is «Минимум не указан» (never 0), an unclear delivery is its own status
 * (never «бесплатно»), and only contact channels that exist are rendered.
 * «Мой поставщик» (`mine`) is the cafe's own choice — not a reliability verdict; there are no
 * ratings and no «Надёжный» badge. Opening a channel never changes a request status.
 * `open` asks the parent to show the details (e.g. in an OSheet).
 */
const props = withDefaults(defineProps<{
  supplier: SupplierSummary
  mine?: boolean
  headingTag?: 'h2' | 'h3' | 'h4'
}>(), {
  mine: false,
  headingTag: 'h3',
})

const emit = defineEmits<{ open: [] }>()

const headingId = useId()

const channelIcons: Record<SupplierContactChannel, IconName> = {
  whatsapp: 'external',
  phone: 'phone',
  email: 'mail',
}

// A contact whose stored value cannot form a link is not offered at all.
const channels = computed(() => props.supplier.contacts.flatMap((contact) => {
  const href = contactHref(contact)
  return href ? [{ channel: contact.channel, href, icon: channelIcons[contact.channel] }] : []
}))

const hasDeliveryAmount = computed(() =>
  props.supplier.deliveryStatus === 'known' && isKnownAmount(props.supplier.deliveryCost))
const isClaimed = computed(() => props.supplier.origin === 'claimed')
const { t } = useI18n()
const sourceLine = computed(() => [
  props.supplier.source ? t('status.source', { source: props.supplier.source }) : '',
  props.supplier.updatedAt ? t('status.updatedAt', { date: formatDate(props.supplier.updatedAt) }) : '',
].filter(Boolean).join(', '))
const categories = computed(() => props.supplier.categories?.join(' · ') ?? '')
</script>

<template>
  <OCard
    as="article"
    class="h-full"
    :aria-labelledby="headingId"
  >
    <template #header>
      <div class="flex min-w-0 items-start gap-3">
        <OIcon
          name="store"
          :size="20"
          tone="mint"
        />
        <div class="min-w-0">
          <component
            :is="props.headingTag"
            :id="headingId"
            class="text-base leading-snug font-semibold text-ink"
          >
            {{ props.supplier.name }}
          </component>
          <p class="mt-0.5 text-xs text-muted">
            {{ categories || $t('catalog.supplier.categoriesNone') }}
          </p>
          <OBadge
            v-if="props.mine"
            tone="info"
            icon="bookmark"
            class="mt-2"
          >
            {{ $t('catalog.supplier.mine') }}
          </OBadge>
        </div>
      </div>
    </template>

    <dl class="grid gap-2 text-sm">
      <div class="flex items-baseline justify-between gap-4">
        <dt class="text-muted">
          {{ $t('catalog.supplier.minOrder') }}
        </dt>
        <dd>
          <OPrice
            :value="props.supplier.minOrder"
            size="sm"
            :unknown-label="$t('catalog.supplier.minOrderUnknown')"
          />
        </dd>
      </div>
      <div class="flex items-baseline justify-between gap-4">
        <dt class="text-muted">
          {{ $t('catalog.supplier.deliveryZone') }}
        </dt>
        <dd class="text-right text-ink">
          {{ props.supplier.deliveryZone || $t('catalog.supplier.notSpecified') }}
        </dd>
      </div>
      <div class="flex items-baseline justify-between gap-4">
        <dt class="text-muted">
          {{ $t('catalog.supplier.deliveryTerms') }}
        </dt>
        <dd class="text-right text-ink">
          {{ props.supplier.deliveryTerms || $t('catalog.supplier.notSpecified') }}
        </dd>
      </div>
      <div class="flex flex-wrap items-center justify-between gap-x-4 gap-y-1">
        <dt class="text-muted">
          {{ $t('catalog.supplier.delivery') }}
        </dt>
        <dd class="flex flex-wrap items-center justify-end gap-2">
          <ODataStatus
            kind="delivery"
            :value="props.supplier.deliveryStatus"
            size="sm"
          />
          <OPrice
            v-if="hasDeliveryAmount"
            :value="props.supplier.deliveryCost"
            size="sm"
          />
        </dd>
      </div>
    </dl>

    <div class="flex flex-col gap-1.5">
      <p class="text-xs font-semibold text-muted">
        {{ $t('catalog.supplier.contacts') }}
      </p>
      <ul
        v-if="channels.length"
        class="flex flex-wrap gap-2"
      >
        <li
          v-for="channel in channels"
          :key="channel.channel"
        >
          <OButton
            variant="tonal"
            size="sm"
            :icon-left="channel.icon"
            :href="channel.href"
            :aria-label="$t('catalog.supplier.contactFor', { channel: $t(`catalog.supplier.channel.${channel.channel}`), name: props.supplier.name })"
            :target="channel.channel === 'whatsapp' ? '_blank' : undefined"
            :rel="channel.channel === 'whatsapp' ? 'noopener noreferrer' : undefined"
          >
            {{ $t(`catalog.supplier.channel.${channel.channel}`) }}
          </OButton>
        </li>
      </ul>
      <p
        v-else
        class="text-sm text-muted"
      >
        {{ $t('catalog.supplier.contactsNone') }}
      </p>
    </div>

    <div class="flex flex-col gap-1.5 text-xs text-muted">
      <p
        v-if="isClaimed"
        class="flex items-start gap-1.5"
      >
        <OIcon
          name="store"
          :size="14"
          class="mt-px"
        />
        {{ $t('catalog.supplier.originClaimed') }}
      </p>
      <p
        v-else
        class="flex items-start gap-1.5 text-ink"
      >
        <OIcon
          name="info"
          :size="14"
          class="mt-px text-warn"
        />
        {{ $t('catalog.supplier.originFound') }}
      </p>
      <p v-if="sourceLine">
        {{ sourceLine }}
      </p>
    </div>

    <template #footer>
      <OButton
        variant="secondary"
        size="sm"
        icon-right="arrow"
        :aria-label="$t('catalog.supplier.detailsFor', { name: props.supplier.name })"
        @click="emit('open')"
      >
        {{ $t('catalog.supplier.details') }}
      </OButton>
    </template>
  </OCard>
</template>
