<script setup lang="ts">
import { useForm } from '@tanstack/vue-form'
import { z } from 'zod'
import { toApiError } from '~/utils/api-client'
import type { MarkableChannel, SourcingCandidate, SourcingContact, SourcingRequest } from '~/utils/api-types-sourcing'
import { mailtoLink, safeHttpUrl, telegramLink, telLink, whatsappLink } from '~/utils/sourcing-links'

/**
 * «Найти поставщика» (C-04, D-36): the cafe describes a product it did not find in the catalog and gets up to
 * five suppliers from 2ГИС and the web. They are NOT platform members and NOT verified. The cafe edits the message
 * and writes itself (WhatsApp / e-mail / Telegram); OptiBuy only sends one anonymous invitation later. An opened link is
 * not a sent request: badges come only from the server's `contactedChannels`.
 * `?q=` prefills the product; `?request=<id>` reopens a request (reload keeps the results).
 */
definePageMeta({ layout: 'cafe' })

const { t } = useI18n()
const route = useRoute()
const router = useRouter()
const session = useSession()
const sourcing = useSourcing()
const { handle } = useErrorHandling()
const { toast } = useToast()

useHead({ title: () => t('findSupplier.meta.title') })

const organizationId = computed(() => session.activeMembership.value?.organizationId ?? null)
const canEdit = computed(() => session.can('PURCHASES_EDIT'))

type Phase = 'idle' | 'searching' | 'loading' | 'ready' | 'unavailable' | 'rate-limited' | 'not-found' | 'error'
const phase = ref<Phase>('idle')
const result = ref<SourcingRequest | null>(null)
const candidates = ref<SourcingCandidate[]>([])
const message = ref('')

const text = (value: unknown): string => (typeof value === 'string' ? value : '')

const schema = z.object({
  query: z.string().trim().min(2, t('findSupplier.errors.queryMin')).max(120, t('findSupplier.errors.queryMax')),
  quantity: z.string().trim().max(60, t('findSupplier.errors.quantityMax')),
  note: z.string().trim().max(300, t('findSupplier.errors.noteMax')),
})

const apply = (request: SourcingRequest): void => {
  result.value = request
  candidates.value = request.candidates
  message.value = request.message
  phase.value = 'ready'
}

const form = useForm({
  defaultValues: { query: text(route.query.q).slice(0, 120), quantity: '', note: '' },
  validators: { onBlur: schema, onSubmit: schema },
  canSubmitWhenInvalid: true,
  onSubmit: async ({ value }) => {
    if (!organizationId.value) {
      return
    }
    phase.value = 'searching'
    try {
      const request = await sourcing.createRequest(organizationId.value, {
        query: value.query.trim(),
        ...(value.quantity.trim() ? { quantity: value.quantity.trim() } : {}),
        ...(value.note.trim() ? { note: value.note.trim() } : {}),
      })
      trackFunnel('SOURCING_SEARCH')
      apply(request)
      await router.replace({ query: { request: request.id } })
    }
    catch (raised) {
      const error = toApiError(raised)
      if (error.code === 'SOURCING_UNAVAILABLE') {
        phase.value = 'unavailable'
        return
      }
      if (error.code === 'RATE_LIMITED') {
        phase.value = 'rate-limited'
        return
      }
      phase.value = result.value ? 'ready' : 'idle'
      handle(error, { form })
    }
  },
})

/* ------------------------------------------------------------ reopening a request */

const load = async (id: string): Promise<void> => {
  if (!organizationId.value) {
    return
  }
  phase.value = 'loading'
  try {
    const request = await sourcing.getRequest(organizationId.value, id)
    form.setFieldValue('query', request.query)
    form.setFieldValue('quantity', request.quantity ?? '')
    form.setFieldValue('note', request.note ?? '')
    apply(request)
  }
  catch (raised) {
    phase.value = toApiError(raised).status === 404 ? 'not-found' : 'error'
  }
}

const requestId = computed(() => text(route.query.request) || null)
watch(
  [requestId, organizationId],
  ([id, org]) => {
    if (id && org && id !== result.value?.id) {
      void load(id)
    }
  },
  { immediate: true },
)

/* ------------------------------------------------------------ message and contacts */

const copy = async (): Promise<void> => {
  try {
    await navigator.clipboard.writeText(message.value)
    toast({ title: t('findSupplier.message.copied'), tone: 'success' })
  }
  catch {
    toast({ title: t('findSupplier.message.copyFailed'), tone: 'warn' })
  }
}

const find = (candidate: SourcingCandidate, channel: SourcingContact['channel']): SourcingContact | undefined =>
  candidate.contacts.find(contact => contact.channel === channel)

const hrefFor = (contact: SourcingContact): string | null => {
  if (contact.channel === 'PHONE') {
    return telLink(contact.value)
  }
  return contact.channel === 'WEBSITE' ? safeHttpUrl(contact.value) : null
}

const writeLink = (contact: SourcingContact): string => {
  const query = result.value?.query ?? ''
  switch (contact.channel) {
    case 'WHATSAPP': return whatsappLink(contact.value, message.value)
    case 'EMAIL': return mailtoLink(contact.value, t('findSupplier.message.subject', { query }), message.value)
    default: return telegramLink(contact.value)
  }
}

/**
 * The link opens synchronously inside the click (a popup blocker only allows that); the mark is a separate
 * request. If the mark fails, the link has been opened anyway and the user is told the mark was not saved.
 */
const write = async (candidate: SourcingCandidate, contact: SourcingContact): Promise<void> => {
  trackFunnel('SOURCING_WRITE')
  const link = writeLink(contact)
  if (contact.channel === 'EMAIL') {
    window.location.assign(link)
  }
  else {
    window.open(link, '_blank', 'noopener,noreferrer')
  }
  if (!organizationId.value || !result.value) {
    return
  }
  try {
    const updated = await sourcing.markContacted(organizationId.value, result.value.id, candidate.id, contact.channel as MarkableChannel)
    candidates.value = candidates.value.map(item => (item.id === updated.id ? updated : item))
  }
  catch {
    toast({ title: t('findSupplier.contact.markFailed'), description: t('findSupplier.contact.markFailedHint'), tone: 'warn' })
  }
}

const channelLabel = (channel: SourcingContact['channel']): string => t(`findSupplier.channels.${channel}`)

const sourceUrl = (candidate: SourcingCandidate): string | null => safeHttpUrl(candidate.sourceUrl)
const busy = computed(() => phase.value === 'searching' || phase.value === 'loading')
const showResults = computed(() => phase.value === 'ready' && result.value !== null)
const WRITE_CHANNELS = ['WHATSAPP', 'EMAIL', 'TELEGRAM'] as const
const shownContacts = (candidate: SourcingCandidate): string =>
  candidate.contacts.filter(contact => contact.channel !== 'WEBSITE').map(contact => contact.display).join(' · ')
</script>

<template>
  <div>
    <OPageHeader
      :back="{ to: '/catalog', label: $t('findSupplier.back') }"
      :title="$t('findSupplier.title')"
      :description="$t('findSupplier.lead')"
    />

    <div class="flex flex-col gap-5">
      <OCard padding="md">
        <OForm :form="form">
          <OFormInput
            name="query"
            required
            :label="$t('findSupplier.form.query')"
            :placeholder="$t('findSupplier.form.queryPlaceholder')"
            autocomplete="off"
          />
          <OFormInput
            name="quantity"
            :label="$t('findSupplier.form.quantity')"
            :placeholder="$t('findSupplier.form.quantityPlaceholder')"
            autocomplete="off"
          />
          <OFormTextarea
            name="note"
            :label="$t('findSupplier.form.note')"
            :rows="3"
            :maxlength="300"
            counter
          />
          <div>
            <OFormSubmit
              icon-left="search"
              :disabled="!canEdit || busy"
            >
              {{ $t('findSupplier.form.submit') }}
            </OFormSubmit>
          </div>
        </OForm>
      </OCard>

      <div
        v-if="phase === 'searching' || phase === 'loading'"
        aria-busy="true"
      >
        <p
          class="mb-3 text-sm text-muted"
          role="status"
        >
          {{ phase === 'searching' ? $t('findSupplier.searching') : $t('common.loading') }}
        </p>
        <div class="grid grid-cols-1 gap-4 @3xl:grid-cols-2">
          <OSkeleton
            v-for="n in 3"
            :key="n"
            shape="block"
            height="12rem"
          />
        </div>
      </div>

      <OAlert
        v-else-if="phase === 'unavailable'"
        tone="warn"
        :title="$t('findSupplier.unavailable.title')"
      >
        {{ $t('findSupplier.unavailable.description') }}
      </OAlert>

      <OAlert
        v-else-if="phase === 'rate-limited'"
        tone="warn"
        :title="$t('findSupplier.rateLimited.title')"
      >
        {{ $t('findSupplier.rateLimited.description') }}
      </OAlert>

      <OAlert
        v-else-if="phase === 'not-found'"
        tone="warn"
        :title="$t('findSupplier.notFound.title')"
      >
        {{ $t('findSupplier.notFound.description') }}
      </OAlert>

      <OAlert
        v-else-if="phase === 'error'"
        tone="error"
        :title="$t('findSupplier.error.title')"
      >
        {{ $t('findSupplier.error.description') }}
        <template #actions>
          <OButton
            v-if="requestId"
            size="sm"
            variant="secondary"
            icon-left="refresh"
            @click="load(requestId)"
          >
            {{ $t('findSupplier.error.retry') }}
          </OButton>
        </template>
      </OAlert>

      <template v-else-if="showResults">
        <div
          v-if="result?.category"
          class="flex flex-wrap gap-2"
        >
          <OBadge
            tone="info"
            icon="grid"
          >
            {{ $t('findSupplier.category', { name: result.category.name }) }}
          </OBadge>
        </div>

        <OCard
          v-if="candidates.length > 0"
          as="section"
          padding="md"
          aria-labelledby="find-supplier-message-title"
        >
          <h2
            id="find-supplier-message-title"
            class="mb-3 font-display text-base font-semibold text-ink"
          >
            {{ $t('findSupplier.message.title') }}
          </h2>
          <OTextarea
            v-model="message"
            :label="$t('findSupplier.message.label')"
            :hint="$t('findSupplier.message.hint')"
            :rows="6"
          />
          <div class="mt-3">
            <OButton
              variant="secondary"
              size="sm"
              icon-left="copy"
              @click="copy"
            >
              {{ $t('findSupplier.message.copy') }}
            </OButton>
          </div>
        </OCard>

        <OCard
          v-if="candidates.length === 0"
          padding="lg"
        >
          <OEmptyState
            kind="nothing-found"
            :title="$t('findSupplier.empty.title')"
            :description="$t('findSupplier.empty.description')"
          />
        </OCard>

        <section
          v-else
          aria-labelledby="find-supplier-results-title"
          class="flex flex-col gap-3"
        >
          <h2
            id="find-supplier-results-title"
            class="font-display text-base font-semibold text-ink"
          >
            {{ $t('findSupplier.results', { count: candidates.length }) }}
          </h2>
          <ul class="grid grid-cols-1 gap-4 @3xl:grid-cols-2">
            <li
              v-for="candidate in candidates"
              :key="candidate.id"
              class="min-w-0"
            >
              <OCard
                as="article"
                padding="md"
                class="h-full"
              >
                <div class="flex flex-col gap-3">
                  <div class="flex flex-col gap-1">
                    <h3 class="break-words font-display text-base font-semibold text-ink">
                      {{ candidate.name }}
                    </h3>
                    <p
                      v-if="candidate.address"
                      class="break-words text-sm text-muted"
                    >
                      {{ candidate.address }}
                    </p>
                  </div>

                  <div class="flex flex-wrap gap-1.5">
                    <OBadge
                      :tone="candidate.source === 'TWOGIS' ? 'info' : 'neutral'"
                      :icon="candidate.source === 'TWOGIS' ? 'pin' : 'link'"
                    >
                      {{ candidate.source === 'TWOGIS' ? $t('findSupplier.source.twogis') : $t('findSupplier.source.web') }}
                    </OBadge>
                    <OBadge
                      v-if="candidate.contactedChannels.length > 0"
                      tone="success"
                      icon="checkcircle"
                    >
                      {{ $t('findSupplier.contact.wrote', { channels: candidate.contactedChannels.map(channelLabel).join(', ') }) }}
                    </OBadge>
                  </div>

                  <ul
                    v-if="candidate.reasons.length > 0"
                    class="flex list-disc flex-col gap-0.5 ps-5 text-xs text-muted"
                  >
                    <li
                      v-for="(reason, index) in candidate.reasons"
                      :key="index"
                      class="break-words"
                    >
                      {{ reason }}
                    </li>
                  </ul>

                  <OButton
                    v-if="sourceUrl(candidate)"
                    :href="sourceUrl(candidate)!"
                    target="_blank"
                    rel="noopener noreferrer nofollow"
                    variant="ghost"
                    size="sm"
                    icon-right="external"
                    class="self-start"
                  >
                    {{ $t('findSupplier.contact.openSource') }}
                  </OButton>

                  <div class="flex flex-wrap gap-2">
                    <template
                      v-for="channel in WRITE_CHANNELS"
                      :key="channel"
                    >
                      <div
                        v-if="find(candidate, channel)"
                        class="flex flex-col items-start gap-1"
                      >
                        <OButton
                          size="sm"
                          variant="secondary"
                          :icon-left="channel === 'EMAIL' ? 'mail' : 'link'"
                          :disabled="!canEdit"
                          @click="write(candidate, find(candidate, channel)!)"
                        >
                          {{ $t(`findSupplier.contact.write.${channel}`) }}
                        </OButton>
                        <span
                          v-if="find(candidate, channel)!.derived"
                          class="text-xs text-muted"
                        >{{ $t('findSupplier.contact.derived') }}</span>
                      </div>
                    </template>
                    <OButton
                      v-if="find(candidate, 'PHONE')"
                      :href="hrefFor(find(candidate, 'PHONE')!)!"
                      size="sm"
                      variant="secondary"
                      icon-left="phone"
                    >
                      {{ $t('findSupplier.contact.call') }}
                    </OButton>
                    <OButton
                      v-if="find(candidate, 'WEBSITE') && hrefFor(find(candidate, 'WEBSITE')!)"
                      :href="hrefFor(find(candidate, 'WEBSITE')!)!"
                      target="_blank"
                      rel="noopener noreferrer nofollow"
                      size="sm"
                      variant="ghost"
                      icon-right="external"
                    >
                      {{ $t('findSupplier.contact.website') }}
                    </OButton>
                  </div>

                  <p
                    v-if="shownContacts(candidate)"
                    class="break-all text-xs text-muted"
                  >
                    {{ shownContacts(candidate) }}
                  </p>
                </div>
              </OCard>
            </li>
          </ul>
        </section>

        <div class="flex flex-col gap-2">
          <OAlert tone="info">
            {{ $t('findSupplier.privacy') }}
          </OAlert>
          <p class="text-xs text-muted">
            {{ $t('findSupplier.unverified') }}
          </p>
        </div>
      </template>
    </div>
  </div>
</template>
