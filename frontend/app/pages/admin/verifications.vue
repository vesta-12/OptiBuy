<script setup lang="ts">
import { useForm } from '@tanstack/vue-form'
import { z } from 'zod'
import {
  formatDay,
  formatStamp,
  requestStatusMeta,
  useAdminData,
  type AdminVerification,
  type VerificationKind,
} from '~/mocks/admin'
import { useDemoViewState } from '~/mocks/state'
import type { DescriptionItem } from '~/components/ui/ODescriptionList.vue'
import type { IconName } from '~/utils/icons'

/**
 * /admin/verifications (F-OPS-02, D-07) — the operator decides by hand who may manage a supplier
 * profile: a new organisation, or a claim on a profile that the operator created earlier.
 * A matching name or БИН alone is not proof. Rejecting needs a reason that the supplier will see.
 * Master-detail: the queue on the left, the request on the right (`?id=`); on a phone the detail
 * replaces the list.
 */
definePageMeta({ layout: 'admin' })

const { t } = useI18n()
const route = useRoute()
const router = useRouter()
const { toast } = useToast()
useHead({ title: () => t('admin.verifications.title') })

const state = useDemoViewState()
const { verifications, decideVerification } = useAdminData()

const retry = () => router.replace({ query: { ...route.query, state: undefined } })

type KindFilter = 'ALL' | VerificationKind
type StatusFilter = 'PENDING' | 'DECIDED'

const kindFilter = ref<string>('ALL')
const statusFilter = ref<string>('PENDING')

const visible = computed(() => (state.value === 'empty' ? [] : verifications.value))
const inStatus = (item: AdminVerification, status: string) =>
  (status === 'PENDING' ? item.status === 'PENDING' : item.status !== 'PENDING')

const kindCount = (kind: KindFilter) =>
  visible.value.filter(item => inStatus(item, statusFilter.value) && (kind === 'ALL' || item.kind === kind)).length

const kindTabs = computed(() => (['ALL', 'VERIFY_ORGANIZATION', 'CLAIM_PROFILE'] as KindFilter[]).map(kind => ({
  value: kind,
  label: t(`admin.verifications.kinds.${kind}`),
  count: kindCount(kind),
})))

const statusOptions = computed(() => (['PENDING', 'DECIDED'] as StatusFilter[]).map(status => ({
  value: status,
  label: `${t(`admin.verifications.statusFilter.${status}`)} · ${visible.value.filter(item => inStatus(item, status)).length}`,
})))

const queue = computed(() => visible.value
  .filter(item => inStatus(item, statusFilter.value) && (kindFilter.value === 'ALL' || item.kind === kindFilter.value))
  .sort((a, b) => (statusFilter.value === 'PENDING' ? a.submittedAt.localeCompare(b.submittedAt) : (b.decision?.decidedAt ?? b.submittedAt).localeCompare(a.decision?.decidedAt ?? a.submittedAt))))

const selectedId = computed(() => (typeof route.query.id === 'string' ? route.query.id : null))
const selected = computed(() => visible.value.find(item => item.id === selectedId.value) ?? null)

const select = (id: string) => router.push({ query: { ...route.query, id } })
const closeDetail = () => router.push({ query: { ...route.query, id: undefined } })

const kindTone = (kind: VerificationKind) => (kind === 'CLAIM_PROFILE' ? 'info' : 'neutral')
const kindIcon = (kind: VerificationKind): IconName => (kind === 'CLAIM_PROFILE' ? 'link' : 'store')

const orgItems = computed<DescriptionItem[]>(() => {
  const item = selected.value
  if (!item) {
    return []
  }
  const org = item.organization
  return [
    { term: t('admin.verifications.fields.organization'), value: org.name },
    { term: t('admin.verifications.fields.legalName'), value: org.legalName },
    { term: t('admin.verifications.fields.bin'), value: org.bin },
    { term: t('admin.verifications.fields.address'), value: org.address },
    { term: t('admin.verifications.fields.contact'), value: [org.contactName, org.contactEmail, org.contactPhone].filter(Boolean).join(' · ') },
    { term: t('admin.verifications.fields.submittedAt'), value: formatStamp(item.submittedAt) },
  ]
})

type Check = { id: string, icon: IconName, tone: 'success' | 'warn' | 'neutral', text: string }

const normalise = (value: string | null) => (value ?? '').trim().toLowerCase()

/** Name/БИН comparison for a claim. It informs the operator; it never decides. */
const claimChecks = computed<Check[]>(() => {
  const item = selected.value
  const profile = item?.claimedProfile
  if (!item || !profile) {
    return []
  }
  const nameClose = normalise(item.organization.name).includes(normalise(profile.name))
    || normalise(profile.name).includes(normalise(item.organization.name))
  const checks: Check[] = [
    nameClose
      ? { id: 'name', icon: 'check', tone: 'success', text: t('admin.verifications.checks.nameClose') }
      : { id: 'name', icon: 'alert', tone: 'warn', text: t('admin.verifications.checks.nameDiffers') },
  ]
  if (!profile.bin || !item.organization.bin) {
    checks.push({ id: 'bin', icon: 'question', tone: 'neutral', text: t('admin.verifications.checks.binUnknown') })
  }
  else if (normalise(profile.bin) === normalise(item.organization.bin)) {
    checks.push({ id: 'bin', icon: 'check', tone: 'success', text: t('admin.verifications.checks.binSame') })
  }
  else {
    checks.push({ id: 'bin', icon: 'alert', tone: 'warn', text: t('admin.verifications.checks.binDiffers') })
  }
  return checks
})
const checkClass = { success: 'text-success', warn: 'text-warn', neutral: 'text-muted' } as const

const openFile = (name: string) => {
  toast({ title: t('admin.verifications.openToast'), description: t('admin.verifications.openToastText', { file: name }), tone: 'info' })
}

/* -------------------------------------------------------------- decision dialog */

const dialogOpen = ref(false)
const mode = ref<'APPROVE' | 'REJECT'>('APPROVE')
const FORM_ID = 'admin-decision-form'

const schema = z.object({
  reason: z.string().max(1000, t('admin.verifications.decision.reasonMax')),
}).superRefine((value, ctx) => {
  if (mode.value === 'REJECT' && value.reason.trim().length < 10) {
    ctx.addIssue({ code: 'custom', path: ['reason'], message: t('admin.verifications.decision.reasonRequired') })
  }
})

const form = useForm({
  defaultValues: { reason: '' },
  validators: { onBlur: schema, onSubmit: schema },
  canSubmitWhenInvalid: true,
  onSubmit: ({ value }) => {
    const current = selected.value
    if (!current) {
      return
    }
    decideVerification(current.id, mode.value, value.reason)
    toast({
      title: t('admin.common.mockNotSent'),
      description: mode.value === 'APPROVE' ? t('admin.verifications.decision.doneApprove') : t('admin.verifications.decision.doneReject'),
      tone: 'info',
    })
    dialogOpen.value = false
  },
})

const openDecision = (next: 'APPROVE' | 'REJECT') => {
  mode.value = next
  form.reset()
  dialogOpen.value = true
}

watch(selectedId, () => {
  dialogOpen.value = false
})
</script>

<template>
  <div>
    <OPageHeader
      :eyebrow="t('admin.verifications.eyebrow')"
      :title="t('admin.verifications.title')"
      :description="t('admin.verifications.description')"
    />

    <div class="flex flex-col gap-4">
      <OAlert
        v-if="state === 'error'"
        tone="error"
        :title="t('admin.common.errorTitle')"
      >
        {{ t('admin.verifications.errorText') }}
        <template #actions>
          <OButton
            size="sm"
            variant="secondary"
            icon-left="refresh"
            @click="retry"
          >
            {{ t('admin.common.retry') }}
          </OButton>
        </template>
      </OAlert>

      <template v-else>
        <OAlert
          tone="info"
          icon="shield"
        >
          {{ t('admin.verifications.rule') }}
        </OAlert>

        <OTabs
          v-model="kindFilter"
          :items="kindTabs"
          :label="t('admin.verifications.kindLabel')"
        >
          <template
            v-for="tab in kindTabs"
            :key="tab.value"
            #[`panel-${tab.value}`]
          >
            <div class="flex flex-col gap-4">
              <div
                class="overflow-x-auto"
                :class="selected ? 'hidden @6xl:block' : ''"
              >
                <OSegmented
                  v-model="statusFilter"
                  :options="statusOptions"
                  :label="t('admin.verifications.statusLabel')"
                />
              </div>

              <div
                v-if="state === 'loading'"
                class="grid grid-cols-1 gap-6 @6xl:grid-cols-[minmax(0,20rem)_minmax(0,1fr)]"
                aria-busy="true"
              >
                <div class="flex flex-col gap-3">
                  <OSkeleton
                    v-for="index in 4"
                    :key="index"
                    shape="block"
                    height="5.5rem"
                  />
                </div>
                <OSkeleton
                  class="hidden @6xl:block"
                  shape="block"
                  height="22rem"
                />
                <p
                  class="sr-only"
                  role="status"
                >
                  {{ $t('common.loading') }}
                </p>
              </div>

              <OEmptyState
                v-else-if="visible.length === 0"
                kind="no-data"
                :title="t('admin.verifications.emptyTitle')"
                :description="t('admin.verifications.emptyText')"
              />

              <div
                v-else
                class="grid grid-cols-1 gap-6 @6xl:grid-cols-[minmax(0,20rem)_minmax(0,1fr)]"
              >
                <!-- queue -->
                <section
                  :class="selected ? 'hidden @6xl:block' : 'block'"
                  :aria-label="t('admin.verifications.queueLabel')"
                >
                  <OEmptyState
                    v-if="queue.length === 0"
                    kind="no-data"
                    :title="t(`admin.verifications.queueEmpty.${statusFilter}.title`)"
                    :description="t(`admin.verifications.queueEmpty.${statusFilter}.text`)"
                  />
                  <ul
                    v-else
                    class="flex flex-col gap-2"
                  >
                    <li
                      v-for="item in queue"
                      :key="item.id"
                    >
                      <button
                        type="button"
                        class="flex w-full min-w-0 flex-col gap-1.5 rounded-component border p-3 text-left transition-colors duration-short"
                        :class="item.id === selectedId ? 'border-action bg-tint' : 'border-line bg-surface hover:bg-canvas'"
                        :aria-current="item.id === selectedId ? 'true' : undefined"
                        @click="select(item.id)"
                      >
                        <span class="text-sm font-semibold wrap-break-word text-ink">{{ item.organization.name }}</span>
                        <span class="flex flex-wrap items-center gap-1.5">
                          <OBadge
                            size="sm"
                            :tone="kindTone(item.kind)"
                            :icon="kindIcon(item.kind)"
                          >
                            {{ t(`admin.verifications.kinds.${item.kind}`) }}
                          </OBadge>
                          <OBadge
                            v-if="item.status !== 'PENDING'"
                            size="sm"
                            :tone="requestStatusMeta[item.status].tone"
                            :icon="requestStatusMeta[item.status].icon"
                          >
                            {{ t(`admin.enums.requestStatus.${item.status}`) }}
                          </OBadge>
                        </span>
                        <span class="text-xs text-muted">
                          {{ item.organization.bin ? t('admin.verifications.binShort', { bin: item.organization.bin }) : t('admin.verifications.binMissing') }}
                          · {{ formatStamp(item.submittedAt) }}
                        </span>
                      </button>
                    </li>
                  </ul>
                </section>

                <!-- detail -->
                <section
                  :class="selected ? 'block' : 'hidden @6xl:block'"
                  :aria-label="t('admin.verifications.detailLabel')"
                  class="min-w-0"
                >
                  <OEmptyState
                    v-if="!selected"
                    kind="no-data"
                    icon="shield"
                    :title="t('admin.verifications.pickTitle')"
                    :description="t('admin.verifications.pickText')"
                  />

                  <OCard
                    v-else
                    as="article"
                  >
                    <div class="@6xl:hidden">
                      <OButton
                        variant="ghost"
                        size="sm"
                        icon-left="back"
                        @click="closeDetail"
                      >
                        {{ t('admin.common.backToList') }}
                      </OButton>
                    </div>

                    <div class="flex flex-wrap items-start justify-between gap-2">
                      <div class="min-w-0">
                        <h2 class="font-display text-lg font-semibold wrap-break-word text-ink">
                          {{ selected.organization.name }}
                        </h2>
                        <p class="mt-1 text-xs text-muted">
                          {{ t(`admin.verifications.kinds.${selected.kind}`) }}
                        </p>
                      </div>
                      <OBadge
                        :tone="requestStatusMeta[selected.status].tone"
                        :icon="requestStatusMeta[selected.status].icon"
                      >
                        {{ t(`admin.enums.requestStatus.${selected.status}`) }}
                      </OBadge>
                    </div>

                    <section
                      class="flex flex-col gap-3"
                      aria-labelledby="vr-org-heading"
                    >
                      <h3
                        id="vr-org-heading"
                        class="text-sm font-semibold text-ink"
                      >
                        {{ t('admin.verifications.orgTitle') }}
                      </h3>
                      <ODescriptionList
                        :items="orgItems"
                        :unknown-text="t('admin.verifications.notSpecified')"
                      />
                    </section>

                    <section
                      v-if="selected.claimedProfile"
                      class="flex flex-col gap-3"
                      aria-labelledby="vr-claim-heading"
                    >
                      <h3
                        id="vr-claim-heading"
                        class="text-sm font-semibold text-ink"
                      >
                        {{ t('admin.verifications.claimTitle') }}
                      </h3>
                      <div class="grid grid-cols-1 gap-3 sm:grid-cols-2">
                        <div class="min-w-0 rounded-component border border-line bg-canvas p-3">
                          <h4 class="text-xs font-semibold tracking-wide text-muted uppercase">
                            {{ t('admin.verifications.claimApplicant') }}
                          </h4>
                          <ODescriptionList
                            class="mt-2"
                            layout="stacked"
                            :unknown-text="t('admin.verifications.notSpecified')"
                            :items="[
                              { term: t('admin.verifications.fields.organization'), value: selected.organization.name },
                              { term: t('admin.verifications.fields.bin'), value: selected.organization.bin },
                            ]"
                          />
                        </div>
                        <div class="min-w-0 rounded-component border border-line bg-canvas p-3">
                          <h4 class="text-xs font-semibold tracking-wide text-muted uppercase">
                            {{ t('admin.verifications.claimProfile') }}
                          </h4>
                          <ODescriptionList
                            class="mt-2"
                            layout="stacked"
                            :unknown-text="t('admin.verifications.notSpecified')"
                            :items="[
                              { term: t('admin.verifications.fields.organization'), value: selected.claimedProfile.name },
                              { term: t('admin.verifications.fields.bin'), value: selected.claimedProfile.bin },
                              { term: t('admin.verifications.fields.categories'), value: selected.claimedProfile.categoryNames.join(', ') },
                              { term: t('admin.verifications.fields.offers'), value: t('admin.verifications.offersCount', { count: selected.claimedProfile.offersCount }) },
                              { term: t('admin.verifications.fields.source'), value: selected.claimedProfile.sourceLabel },
                            ]"
                          />
                        </div>
                      </div>
                      <ul class="flex flex-col gap-1.5">
                        <li
                          v-for="check in claimChecks"
                          :key="check.id"
                          class="flex items-start gap-2 text-sm"
                          :class="checkClass[check.tone]"
                        >
                          <OIcon
                            :name="check.icon"
                            :size="16"
                            class="mt-0.5"
                          />
                          <span>{{ check.text }}</span>
                        </li>
                      </ul>
                      <OAlert
                        tone="warn"
                        icon="shield"
                      >
                        {{ t('admin.verifications.claimWarning') }}
                      </OAlert>
                      <NuxtLink
                        :to="`/admin/suppliers?id=${selected.claimedProfile.id}`"
                        class="self-start text-sm font-medium text-action hover:underline"
                      >
                        {{ t('admin.verifications.openProfile') }}
                      </NuxtLink>
                    </section>

                    <section
                      class="flex flex-col gap-3"
                      aria-labelledby="vr-files-heading"
                    >
                      <h3
                        id="vr-files-heading"
                        class="text-sm font-semibold text-ink"
                      >
                        {{ t('admin.verifications.filesTitle') }}
                      </h3>
                      <OAlert
                        v-if="selected.files.length === 0"
                        tone="warn"
                      >
                        {{ t('admin.verifications.noFiles') }}
                      </OAlert>
                      <ul
                        v-else
                        class="flex flex-col gap-2"
                      >
                        <li
                          v-for="file in selected.files"
                          :key="file.id"
                          class="flex items-center gap-3 rounded-field border border-line px-3 py-2"
                        >
                          <OIcon
                            name="file"
                            tone="mint"
                            :size="18"
                          />
                          <div class="min-w-0 flex-1">
                            <p class="text-sm font-medium wrap-break-word text-ink">
                              {{ file.name }}
                            </p>
                            <p class="text-xs text-muted">
                              {{ file.type }} · {{ t('admin.common.sizeKb', { size: file.sizeKb }) }}
                            </p>
                          </div>
                          <OButton
                            variant="ghost"
                            size="sm"
                            icon-left="external"
                            @click="openFile(file.name)"
                          >
                            {{ t('admin.verifications.openFile') }}
                          </OButton>
                        </li>
                      </ul>
                    </section>

                    <section
                      v-if="selected.comment"
                      class="flex flex-col gap-2"
                      aria-labelledby="vr-comment-heading"
                    >
                      <h3
                        id="vr-comment-heading"
                        class="text-sm font-semibold text-ink"
                      >
                        {{ t('admin.verifications.commentTitle') }}
                      </h3>
                      <blockquote class="rounded-field border-s-4 border-line-strong bg-canvas px-4 py-3 text-sm wrap-break-word text-ink">
                        {{ selected.comment }}
                      </blockquote>
                    </section>

                    <section
                      class="flex flex-col gap-3 border-t border-line pt-4"
                      aria-labelledby="vr-decision-heading"
                    >
                      <h3
                        id="vr-decision-heading"
                        class="text-sm font-semibold text-ink"
                      >
                        {{ t('admin.verifications.decisionTitle') }}
                      </h3>
                      <template v-if="selected.status === 'PENDING'">
                        <p class="text-sm text-muted">
                          {{ t('admin.verifications.decisionHint') }}
                        </p>
                        <div class="flex flex-col gap-2 sm:flex-row">
                          <OButton
                            icon-left="check"
                            @click="openDecision('APPROVE')"
                          >
                            {{ t('admin.verifications.approve') }}
                          </OButton>
                          <OButton
                            variant="danger"
                            icon-left="x"
                            @click="openDecision('REJECT')"
                          >
                            {{ t('admin.verifications.reject') }}
                          </OButton>
                        </div>
                      </template>
                      <div
                        v-else-if="selected.decision"
                        class="flex flex-col gap-2 rounded-component bg-canvas p-4"
                      >
                        <p class="text-sm font-semibold text-ink">
                          {{ selected.decision.decision === 'APPROVE' ? t('admin.verifications.approved') : t('admin.verifications.rejected') }}
                        </p>
                        <p class="text-xs text-muted">
                          {{ t('admin.common.byWhen', { name: selected.decision.decidedBy, date: formatStamp(selected.decision.decidedAt) }) }}
                        </p>
                        <div v-if="selected.decision.reason">
                          <p class="text-xs font-semibold text-muted">
                            {{ t('admin.verifications.reasonShown') }}
                          </p>
                          <p class="mt-1 text-sm wrap-break-word text-ink">
                            {{ selected.decision.reason }}
                          </p>
                        </div>
                      </div>
                      <p
                        v-else
                        class="text-sm text-muted"
                      >
                        {{ t('admin.verifications.withdrawn', { date: formatDay(selected.submittedAt) }) }}
                      </p>
                    </section>
                  </OCard>
                </section>
              </div>
            </div>
          </template>
        </OTabs>
      </template>
    </div>

    <ODialog
      v-model:open="dialogOpen"
      :title="mode === 'APPROVE' ? t('admin.verifications.decision.approveTitle') : t('admin.verifications.decision.rejectTitle')"
      :description="mode === 'APPROVE' ? t('admin.verifications.decision.approveText') : t('admin.verifications.decision.rejectText')"
    >
      <OForm
        :id="FORM_ID"
        :form="form"
      >
        <ul
          v-if="mode === 'APPROVE' && selected"
          class="flex list-disc flex-col gap-1.5 pl-4 text-sm text-ink"
        >
          <li v-if="selected.kind === 'CLAIM_PROFILE'">
            {{ t('admin.verifications.decision.claimEffect') }}
          </li>
          <li v-else>
            {{ t('admin.verifications.decision.orgEffect') }}
          </li>
          <li>{{ t('admin.verifications.decision.notQuality') }}</li>
        </ul>
        <OFormTextarea
          name="reason"
          :label="mode === 'REJECT' ? t('admin.verifications.decision.reasonLabel') : t('admin.verifications.decision.noteLabel')"
          :hint="mode === 'REJECT' ? t('admin.verifications.decision.reasonHint') : t('admin.verifications.decision.noteHint')"
          :required="mode === 'REJECT'"
          :maxlength="1000"
          counter
        />
      </OForm>
      <template #footer>
        <OButton
          variant="secondary"
          @click="dialogOpen = false"
        >
          {{ t('admin.common.cancel') }}
        </OButton>
        <OButton
          type="submit"
          :form="FORM_ID"
          :variant="mode === 'APPROVE' ? 'primary' : 'danger'"
          :icon-left="mode === 'APPROVE' ? 'check' : 'x'"
        >
          {{ mode === 'APPROVE' ? t('admin.verifications.decision.confirmApprove') : t('admin.verifications.decision.confirmReject') }}
        </OButton>
      </template>
    </ODialog>
  </div>
</template>
