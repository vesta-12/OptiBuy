<script setup lang="ts">
import { useClipboard } from '@vueuse/core'
import { formatDateTime } from '~/utils/format'
import { channelLinks, type MarkableRequestStatus, type SupplierRequest } from '~/utils/purchase-view'

/**
 * Request to ONE supplier (C-10, C-11, §7.2). The text is shown before anything happens and is
 * editable (`v-model`). External channels appear only when they exist in the supplier profile and
 * open in a new tab; opening one NEVER changes the status — only the user's explicit marks do:
 * «Отметить как отправленный», then «Подтвердили» / «Изменили условия» / «Отказ».
 * Without any channel only «Скопировать запрос» is offered.
 */
const props = withDefaults(defineProps<{
  request: SupplierRequest
  /** Subject of the e-mail draft. */
  subject?: string
}>(), {
  subject: 'Запрос на поставку',
})

const text = defineModel<string>({ default: '' })

const emit = defineEmits<{ mark: [status: MarkableRequestStatus] }>()

const { t } = useI18n()
const { toast } = useToast()
const { copy } = useClipboard({ legacy: true })

const titleId = useId()
const sentHintId = useId()

const links = computed(() => channelLinks(props.request.channels, text.value, props.subject))
const hasChannels = computed(() => Object.keys(links.value).length > 0)
const userMarked = computed(() => props.request.status !== 'prepared')
const canMarkSent = computed(() => props.request.status === 'prepared' || props.request.status === 'changed_by_user')
const awaiting = computed(() => props.request.status === 'awaiting_confirmation')

const copyRequest = async () => {
  try {
    await copy(text.value)
    toast({ title: t('common.copied'), tone: 'success' })
  }
  catch {
    toast({ title: t('purchase.request.copyFailed'), description: t('purchase.request.copyFailedHint'), tone: 'error' })
  }
}

const mark = (status: MarkableRequestStatus) => emit('mark', status)
</script>

<template>
  <OCard
    as="article"
    :aria-labelledby="titleId"
  >
    <template #header>
      <h3
        :id="titleId"
        class="font-display text-base font-semibold text-ink"
      >
        {{ props.request.supplierName }}
      </h3>
      <ODataStatus
        kind="request"
        :value="props.request.status"
      />
    </template>

    <p
      v-if="userMarked"
      class="flex items-start gap-1.5 text-xs leading-relaxed text-muted"
    >
      <OIcon
        name="user"
        :size="14"
        class="mt-0.5 shrink-0"
      />
      {{ props.request.markedAt
        ? $t('purchase.request.userMarkedAt', { date: formatDateTime(props.request.markedAt) })
        : $t('purchase.request.userMarked') }}
    </p>
    <p
      v-if="props.request.status === 'changed_by_user'"
      class="text-sm leading-relaxed text-warn"
    >
      {{ $t('purchase.request.changedHint') }}
    </p>

    <OTextarea
      v-model="text"
      :label="$t('purchase.request.textLabel')"
      :hint="$t('purchase.request.textHint')"
      :rows="9"
    />

    <div class="flex flex-col gap-2">
      <div class="flex flex-wrap items-center gap-2">
        <OButton
          variant="secondary"
          icon-left="copy"
          :disabled="text.trim() === ''"
          @click="copyRequest"
        >
          {{ $t('purchase.request.copy') }}
        </OButton>
        <OButton
          v-if="links.whatsapp"
          :href="links.whatsapp"
          target="_blank"
          rel="noopener noreferrer"
          variant="secondary"
          icon-left="external"
        >
          {{ $t('purchase.request.whatsapp') }}<span class="sr-only"> {{ $t('purchase.request.newTab') }}</span>
        </OButton>
        <OButton
          v-if="links.phone"
          :href="links.phone"
          target="_blank"
          rel="noopener noreferrer"
          variant="secondary"
          icon-left="phone"
        >
          {{ $t('purchase.request.phone') }}<span class="sr-only"> {{ $t('purchase.request.newTab') }}</span>
        </OButton>
        <OButton
          v-if="links.email"
          :href="links.email"
          target="_blank"
          rel="noopener noreferrer"
          variant="secondary"
          icon-left="mail"
        >
          {{ $t('purchase.request.email') }}<span class="sr-only"> {{ $t('purchase.request.newTab') }}</span>
        </OButton>
      </div>
      <p class="text-xs leading-relaxed text-muted">
        <template v-if="hasChannels">
          {{ $t('purchase.request.channelHint') }}
        </template>
        <template v-else>
          {{ $t('purchase.request.noChannels') }}
        </template>
        {{ ' ' }}{{ $t('purchase.request.noAutoSend') }}
      </p>
    </div>

    <template
      v-if="canMarkSent || awaiting"
      #footer
    >
      <div
        v-if="canMarkSent"
        class="flex flex-col items-start gap-1.5"
      >
        <OButton
          variant="tonal"
          icon-left="check"
          :aria-describedby="sentHintId"
          @click="mark('awaiting_confirmation')"
        >
          {{ props.request.status === 'changed_by_user' ? $t('purchase.request.markSentAgain') : $t('purchase.request.markSent') }}
        </OButton>
        <p
          :id="sentHintId"
          class="text-xs text-muted"
        >
          {{ $t('purchase.request.markSentHint') }}
        </p>
      </div>
      <div
        v-else
        class="flex w-full flex-col gap-2"
      >
        <p
          :id="sentHintId"
          class="text-sm text-ink"
        >
          {{ $t('purchase.request.awaitingQuestion') }}
        </p>
        <div
          role="group"
          :aria-labelledby="sentHintId"
          class="flex flex-wrap gap-2"
        >
          <OButton
            variant="tonal"
            icon-left="checkcircle"
            @click="mark('confirmed_by_user')"
          >
            {{ $t('purchase.request.confirmed') }}
          </OButton>
          <OButton
            variant="secondary"
            icon-left="refresh"
            @click="mark('changed_by_user')"
          >
            {{ $t('purchase.request.changed') }}
          </OButton>
          <OButton
            variant="danger"
            icon-left="x"
            @click="mark('declined_by_user')"
          >
            {{ $t('purchase.request.declined') }}
          </OButton>
        </div>
      </div>
    </template>
  </OCard>
</template>
