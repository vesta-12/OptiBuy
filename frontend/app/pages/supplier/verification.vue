<script setup lang="ts">
import { useForm } from '@tanstack/vue-form'
import { z } from 'zod'
import { useDemoSession } from '~/mocks/session'
import {
  VERIFICATION_STATUSES,
  demoVerificationRequests,
  useDemoRetry,
  useDemoVerification,
  type VerificationRequest,
  type VerificationStatus,
} from '~/mocks/supplier'
import { useDemoViewState } from '~/mocks/state'
import { formatDate } from '~/utils/format'
import type { StatusTone } from '~/utils/status'

/**
 * Подтверждение права управлять профилем (D-07, F-SUP-02, F-FIL-01). Решение принимает оператор
 * вручную; подтверждение — это не оценка качества продукции. Одновременно открыта одна заявка.
 * Макет: файлы и заявки никуда не отправляются.
 */
definePageMeta({ layout: 'supplier' })

const { t } = useI18n()
useHead({ title: () => t('supplierCabinet.verification.title') })

const { can } = useDemoSession()
const { toast } = useToast()
const viewState = useDemoViewState()
const retry = useDemoRetry()
const status = useDemoVerification()

const requests = ref<VerificationRequest[]>(viewState.value === 'empty' ? [] : demoVerificationRequests(status.value))
const editable = computed(() => can('PROFILE_MANAGE'))
const canRequest = computed(() => editable.value && (status.value === 'UNVERIFIED' || status.value === 'REJECTED'))

const lastDecision = computed(() => requests.value.find(request => request.status === 'REJECTED')?.decision ?? null)

/* ------------------------------------------------------------------ timeline */

const steps = computed(() => [
  { id: 'start', label: t('supplierCabinet.verification.steps.start'), description: t('supplierCabinet.verification.steps.startHint') },
  { id: 'review', label: t('supplierCabinet.verification.steps.review'), description: t('supplierCabinet.verification.steps.reviewHint') },
  {
    id: 'result',
    label: t(`supplierCabinet.verification.steps.result.${status.value === 'VERIFIED' ? 'VERIFIED' : status.value === 'REJECTED' ? 'REJECTED' : 'PENDING'}`),
    description: t('supplierCabinet.verification.steps.resultHint'),
  },
])
const currentStep = computed(() => ({ UNVERIFIED: 'start', PENDING: 'review', VERIFIED: 'result', REJECTED: 'result' } as const)[status.value])
const completedSteps = computed(() => ({
  UNVERIFIED: [] as string[],
  PENDING: ['start'],
  VERIFIED: ['start', 'review', 'result'],
  REJECTED: ['start', 'review'],
})[status.value])

const statusTone = computed<StatusTone>(() => ({ UNVERIFIED: 'warn', PENDING: 'info', VERIFIED: 'success', REJECTED: 'error' } as const)[status.value])
const alertTone = computed(() => (statusTone.value === 'neutral' ? 'info' : statusTone.value))

const requestTone = (value: VerificationRequest['status']): StatusTone =>
  ({ PENDING: 'info', APPROVED: 'success', REJECTED: 'error', WITHDRAWN: 'neutral' } as const)[value]

/* ------------------------------------------------------------------ new request */

type PickedFile = { name: string, size: number }

const schema = z.object({
  files: z.array(z.object({ name: z.string(), size: z.number() })).min(1, t('supplierCabinet.verification.errors.files')),
  comment: z.string().max(500, t('supplierCabinet.verification.errors.comment')),
})

const form = useForm({
  defaultValues: { files: [] as PickedFile[], comment: '' },
  validators: { onBlur: schema, onSubmit: schema },
  canSubmitWhenInvalid: true,
  onSubmit: ({ value }) => {
    const request: VerificationRequest = {
      id: `vr-new-${requests.value.length + 1}`,
      kind: 'VERIFY_ORGANIZATION',
      claimedProfile: null,
      files: value.files,
      comment: value.comment.trim() || null,
      status: 'PENDING',
      decision: null,
      submittedBy: 'Ержан Демо',
      submittedAt: '2026-11-03T09:00:00Z',
    }
    requests.value = [request, ...requests.value]
    status.value = 'PENDING'
    form.reset()
    toast({
      title: t('supplierCabinet.verification.sent.title'),
      description: t('supplierCabinet.verification.sent.description'),
      tone: 'info',
    })
  },
})

const sizeLabel = (size: number) => (size >= 1_000_000
  ? t('supplierCabinet.verification.sizeMb', { size: (size / 1_000_000).toFixed(1).replace('.', ',') })
  : t('supplierCabinet.verification.sizeKb', { size: Math.max(1, Math.round(size / 1000)) }))

const addFiles = (current: unknown, files: File[]): PickedFile[] => [
  ...(Array.isArray(current) ? (current as PickedFile[]) : []),
  ...files.map(file => ({ name: file.name, size: file.size })),
]
const removeFile = (current: unknown, index: number): PickedFile[] =>
  (Array.isArray(current) ? (current as PickedFile[]) : []).filter((_, position) => position !== index)

/* ------------------------------------------------------------------ withdraw */

const withdrawOpen = ref(false)
const withdraw = () => {
  requests.value = requests.value.map(request => (request.status === 'PENDING' ? { ...request, status: 'WITHDRAWN' as const } : request))
  status.value = 'UNVERIFIED'
  withdrawOpen.value = false
  toast({ title: t('supplierCabinet.verification.withdrawn'), tone: 'info' })
}

/* ------------------------------------------------------------------ demo switch */

const demoOptions = computed(() => VERIFICATION_STATUSES.map(value => ({ value, label: t(`supplierCabinet.verification.status.${value}`) })))
const demoModel = computed({
  get: () => status.value,
  set: (value: string) => {
    status.value = value as VerificationStatus
    requests.value = demoVerificationRequests(status.value)
  },
})

const checks = ['right', 'registry', 'documents'] as const
</script>

<template>
  <div>
    <OPageHeader
      :title="$t('supplierCabinet.verification.title')"
      :description="$t('supplierCabinet.verification.description')"
      :back="{ to: '/supplier', label: $t('supplierCabinet.common.backToOverview') }"
    />

    <div
      v-if="viewState === 'loading'"
      class="flex flex-col gap-6"
      aria-busy="true"
    >
      <OSkeleton
        shape="block"
        height="9rem"
      />
      <OSkeleton
        shape="block"
        height="14rem"
      />
      <p
        class="sr-only"
        role="status"
      >
        {{ $t('common.loading') }}
      </p>
    </div>

    <OAlert
      v-else-if="viewState === 'error'"
      tone="error"
      :title="$t('supplierCabinet.common.errorTitle')"
    >
      {{ $t('supplierCabinet.common.errorBody') }}
      <template #actions>
        <OButton
          variant="secondary"
          size="sm"
          icon-left="refresh"
          @click="retry"
        >
          {{ $t('supplierCabinet.common.retry') }}
        </OButton>
      </template>
    </OAlert>

    <div
      v-else
      class="flex flex-col gap-8"
    >
      <section
        aria-labelledby="ver-status"
        class="flex flex-col gap-5"
      >
        <OAlert
          :tone="alertTone"
          :title="$t(`supplierCabinet.verification.statusTitle.${status}`)"
        >
          <p id="ver-status">
            {{ $t(`supplierCabinet.verification.statusBody.${status}`) }}
          </p>
          <p
            v-if="status === 'REJECTED' && lastDecision?.reason"
            class="mt-2 font-semibold"
          >
            {{ $t('supplierCabinet.verification.reason', { reason: lastDecision.reason }) }}
          </p>
        </OAlert>
        <OStepper
          :steps="steps"
          :current="currentStep"
          :completed="completedSteps"
        />
      </section>

      <div class="grid grid-cols-1 gap-6 @4xl:grid-cols-[minmax(0,3fr)_minmax(0,2fr)] @4xl:items-start">
        <div class="flex min-w-0 flex-col gap-6">
          <section
            v-if="canRequest"
            aria-labelledby="ver-new"
          >
            <OCard>
              <h2
                id="ver-new"
                class="font-display text-base font-semibold text-ink"
              >
                {{ $t('supplierCabinet.verification.new.title') }}
              </h2>
              <p class="text-sm text-muted">
                {{ $t('supplierCabinet.verification.new.description') }}
              </p>
              <OForm
                id="verification-form"
                :form="form"
              >
                <OFormField
                  v-slot="field"
                  name="files"
                  :label="$t('supplierCabinet.verification.new.files')"
                  required
                  fieldset
                >
                  <div class="flex flex-col gap-3">
                    <OFileUpload
                      accept=".pdf,.jpg,.jpeg,.png"
                      :max-size-mb="10"
                      multiple
                      :label="$t('supplierCabinet.verification.new.uploadLabel')"
                      :hint="$t('supplierCabinet.verification.new.uploadHint')"
                      @select="field.setValue(addFiles(field.value, $event)); field.onBlur()"
                    />
                    <ul
                      v-if="Array.isArray(field.value) && field.value.length > 0"
                      class="flex flex-col gap-2"
                    >
                      <li
                        v-for="(file, index) in (field.value as PickedFile[])"
                        :key="`${index}-${file.name}`"
                        class="flex min-w-0 items-center gap-3 rounded-field border border-line bg-canvas px-3 py-2"
                      >
                        <OIcon
                          name="file"
                          tone="mint"
                          :size="16"
                        />
                        <span class="min-w-0 flex-1 text-sm break-all text-ink">
                          {{ file.name }}
                          <span class="block text-xs text-muted">{{ sizeLabel(file.size) }}</span>
                        </span>
                        <OButton
                          icon="x"
                          variant="ghost"
                          size="sm"
                          :label="$t('supplierCabinet.verification.new.removeFile', { name: file.name })"
                          @click="field.setValue(removeFile(field.value, index))"
                        />
                      </li>
                    </ul>
                  </div>
                </OFormField>
                <OFormTextarea
                  name="comment"
                  :label="$t('supplierCabinet.verification.new.comment')"
                  :hint="$t('supplierCabinet.verification.new.commentHint')"
                  :rows="3"
                  :maxlength="500"
                  counter
                />
                <div class="flex flex-wrap items-center gap-3">
                  <OFormSubmit
                    icon-left="shield"
                    class="max-md:hidden"
                  >
                    {{ $t('supplierCabinet.verification.new.submit') }}
                  </OFormSubmit>
                </div>
              </OForm>
            </OCard>
          </section>

          <OAlert
            v-else-if="status === 'PENDING'"
            tone="info"
            :title="$t('supplierCabinet.verification.pending.title')"
          >
            {{ $t('supplierCabinet.verification.pending.body') }}
          </OAlert>

          <section aria-labelledby="ver-history">
            <h2
              id="ver-history"
              class="mb-3 font-display text-base font-semibold text-ink"
            >
              {{ $t('supplierCabinet.verification.history.title') }}
            </h2>
            <OEmptyState
              v-if="requests.length === 0"
              kind="no-data"
              icon="shield"
              :title="$t('supplierCabinet.verification.history.emptyTitle')"
              :description="$t('supplierCabinet.verification.history.emptyBody')"
            />
            <ul
              v-else
              class="flex flex-col gap-3"
            >
              <li
                v-for="request in requests"
                :key="request.id"
              >
                <OCard as="article">
                  <template #header>
                    <div class="min-w-0">
                      <h3 class="text-sm font-semibold text-ink">
                        {{ $t(`supplierCabinet.verification.kind.${request.kind}`) }}
                      </h3>
                      <p class="mt-0.5 text-xs text-muted">
                        {{ $t('supplierCabinet.verification.history.sent', { date: formatDate(request.submittedAt), name: request.submittedBy }) }}
                      </p>
                    </div>
                    <OBadge :tone="requestTone(request.status)">
                      {{ $t(`supplierCabinet.verification.requestStatus.${request.status}`) }}
                    </OBadge>
                  </template>
                  <ul class="flex flex-col gap-1 text-sm text-ink">
                    <li
                      v-for="file in request.files"
                      :key="file.name"
                      class="flex min-w-0 items-center gap-2"
                    >
                      <OIcon
                        name="file"
                        :size="14"
                        class="shrink-0 text-muted"
                      />
                      <span class="min-w-0 break-all">{{ file.name }}</span>
                      <span class="shrink-0 text-xs text-muted">{{ sizeLabel(file.size) }}</span>
                    </li>
                  </ul>
                  <p
                    v-if="request.comment"
                    class="text-sm text-muted"
                  >
                    {{ $t('supplierCabinet.verification.history.comment', { comment: request.comment }) }}
                  </p>
                  <p
                    v-if="request.status === 'REJECTED' && request.decision?.reason"
                    class="rounded-field bg-error-bg p-3 text-sm text-ink"
                  >
                    <span class="font-semibold">{{ $t('supplierCabinet.verification.history.reasonLabel') }}</span>
                    {{ request.decision.reason }}
                  </p>
                  <p
                    v-if="request.decision"
                    class="text-xs text-muted"
                  >
                    {{ $t('supplierCabinet.verification.history.decidedAt', { date: formatDate(request.decision.decidedAt) }) }}
                  </p>
                  <template
                    v-if="request.status === 'PENDING' && editable"
                    #footer
                  >
                    <OButton
                      variant="secondary"
                      size="sm"
                      icon-left="x"
                      @click="withdrawOpen = true"
                    >
                      {{ $t('supplierCabinet.verification.withdraw.action') }}
                    </OButton>
                  </template>
                </OCard>
              </li>
            </ul>
          </section>
        </div>

        <aside class="flex min-w-0 flex-col gap-4">
          <OCard as="section">
            <h2 class="font-display text-base font-semibold text-ink">
              {{ $t('supplierCabinet.verification.checks.title') }}
            </h2>
            <ul class="flex flex-col gap-2 text-sm text-ink">
              <li
                v-for="key in checks"
                :key="key"
                class="flex items-start gap-2"
              >
                <OIcon
                  name="check"
                  :size="16"
                  class="mt-0.5 shrink-0 text-action"
                />
                {{ $t(`supplierCabinet.verification.checks.${key}`) }}
              </li>
            </ul>
            <p class="rounded-field bg-mint p-3 text-sm text-ink">
              {{ $t('supplierCabinet.verification.checks.notQuality') }}
            </p>
            <p class="text-xs text-muted">
              {{ $t('supplierCabinet.verification.checks.duration') }}
            </p>
          </OCard>

          <OCard
            v-if="editable"
            as="section"
          >
            <h2 class="font-display text-base font-semibold text-ink">
              {{ $t('supplierCabinet.verification.claimLink.title') }}
            </h2>
            <p class="text-sm text-muted">
              {{ $t('supplierCabinet.verification.claimLink.body') }}
            </p>
            <template #footer>
              <OButton
                to="/supplier/claim"
                variant="secondary"
                size="sm"
                icon-right="arrow"
              >
                {{ $t('supplierCabinet.verification.claimLink.action') }}
              </OButton>
            </template>
          </OCard>
        </aside>
      </div>

      <section
        aria-labelledby="ver-demo"
        class="rounded-component border border-dashed border-line-strong p-4"
      >
        <h2
          id="ver-demo"
          class="text-xs font-semibold tracking-wide text-muted uppercase"
        >
          {{ $t('supplierCabinet.common.demoTitle') }}
        </h2>
        <p class="mt-1 mb-3 text-xs text-muted">
          {{ $t('supplierCabinet.common.demoVerification') }}
        </p>
        <div class="max-w-full overflow-x-auto">
          <OSegmented
            v-model="demoModel"
            :options="demoOptions"
            :label="$t('supplierCabinet.common.demoVerificationLabel')"
          />
        </div>
      </section>
    </div>

    <ODialog
      v-model:open="withdrawOpen"
      :title="$t('supplierCabinet.verification.withdraw.title')"
      :description="$t('supplierCabinet.verification.withdraw.body')"
    >
      <template #footer>
        <OButton
          variant="secondary"
          @click="withdrawOpen = false"
        >
          {{ $t('supplierCabinet.verification.withdraw.keep') }}
        </OButton>
        <OButton
          variant="danger"
          @click="withdraw"
        >
          {{ $t('supplierCabinet.verification.withdraw.confirm') }}
        </OButton>
      </template>
    </ODialog>

    <OMobileAction v-if="canRequest && viewState === 'ready'">
      <OButton
        type="submit"
        form="verification-form"
        block
        icon-left="shield"
      >
        {{ $t('supplierCabinet.verification.new.submit') }}
      </OButton>
    </OMobileAction>
  </div>
</template>
