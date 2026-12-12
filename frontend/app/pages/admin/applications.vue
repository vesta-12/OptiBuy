<script setup lang="ts">
import type { AdminApplication, ApplicationStatus } from '~/utils/api-types-admin-platform'
import { telHref, whatsappHref } from '~/utils/admin-api'
import { ALL, filterValue, withAll } from '~/utils/admin-view'
import { formatDateTime } from '~/utils/format'

/**
 * /admin/applications (D-42): requests for access from the sign-up form. «Новые» is the default tab. The operator
 * approves (creating the account with a one-time password), rejects with a reason, or reopens a rejected one.
 * The phone is a call link and a WhatsApp link; an e-mail that already has an account is flagged.
 */
definePageMeta({ layout: 'admin' })

const { t } = useI18n()
const route = useRoute()
const { toast } = useToast()
const { report } = useAdminErrors()
useHead({ title: () => t('admin.applications.title') })
useOperatorGuard()
const api = useAdminApi()

const initialStatus = routeParam(route.query.status)
const list = useAdminList(
  query => api.applications.list({
    status: filterValue<ApplicationStatus>(query.status),
    clientType: filterValue(query.clientType),
    q: query.q,
    page: query.page,
    size: query.size,
  }),
  { status: initialStatus ?? 'NEW', clientType: ALL, q: '' },
)

const statusOptions = computed(() => (['NEW', 'APPROVED', 'REJECTED'] as const).map(value => ({ value, label: t(`admin.applications.status.${value}`) })))
const typeOptions = computed(() => withAll(t('admin.applications.allTypes'), [
  { value: 'CAFE', label: t('admin.applications.type.CAFE') },
  { value: 'SUPPLIER', label: t('admin.applications.type.SUPPLIER') },
]))
const columns = computed(() => [
  { key: 'organizationName', label: t('admin.applications.columns.organization') },
  { key: 'clientType', label: t('admin.applications.columns.type') },
  { key: 'contact', label: t('admin.applications.columns.contact') },
  { key: 'createdAt', label: t('admin.applications.columns.createdAt') },
  { key: 'status', label: t('admin.applications.columns.status') },
])
const statusTone = (status: ApplicationStatus) => (status === 'NEW' ? 'warn' : status === 'APPROVED' ? 'success' : 'error')

/* ------------------------------------------------------------------ dialogs */

const current = ref<AdminApplication | null>(null)
const approveOpen = ref(false)
const rejectOpen = ref(false)
const detailsOpen = ref(false)

const openApprove = (application: AdminApplication) => {
  current.value = application
  detailsOpen.value = false
  approveOpen.value = true
}
const openReject = (application: AdminApplication) => {
  current.value = application
  detailsOpen.value = false
  reason.value = ''
  rejectOpen.value = true
}
const openDetails = (application: AdminApplication) => {
  current.value = application
  detailsOpen.value = true
}

const reason = ref('')
const busy = ref(false)
const reject = async () => {
  if (!current.value || busy.value) {
    return
  }
  busy.value = true
  try {
    await api.applications.reject(current.value.id, reason.value.trim() || undefined, current.value.version)
    rejectOpen.value = false
    toast({ title: t('admin.applications.rejectedToast'), tone: 'success' })
    await list.refresh()
  }
  catch (raised) {
    await report(raised, { reload: list.refresh, messages: { APPLICATION_HANDLED: t('admin.applications.errors.handled') } })
    rejectOpen.value = false
  }
  finally {
    busy.value = false
  }
}
const reopen = async (application: AdminApplication) => {
  try {
    await api.applications.reopen(application.id, application.version)
    toast({ title: t('admin.applications.reopenedToast'), tone: 'success' })
    await list.refresh()
  }
  catch (raised) {
    await report(raised, { reload: list.refresh })
  }
}
</script>

<template>
  <div>
    <OPageHeader
      :eyebrow="$t('admin.overview.eyebrow')"
      :title="$t('admin.applications.title')"
      :description="$t('admin.applications.description')"
    />
    <div class="flex min-w-0 flex-col gap-5">
      <div class="flex min-w-0 flex-col gap-3">
        <OSegmented
          v-model="list.filters.status"
          :options="statusOptions"
          :label="$t('admin.applications.statusLabel')"
        />
        <div class="grid min-w-0 grid-cols-1 gap-3 sm:grid-cols-2">
          <OInput
            v-model="list.filters.q"
            type="search"
            icon-left="search"
            clearable
            :label="$t('admin.common.search')"
            :placeholder="$t('admin.applications.searchPlaceholder')"
          />
          <OSelect
            v-model="list.filters.clientType"
            :label="$t('admin.applications.typeLabel')"
            :options="typeOptions"
          />
        </div>
      </div>

      <OAdminList
        :columns="columns"
        :rows="list.items.value"
        :row-key="row => row.id"
        :caption="$t('admin.applications.title')"
        :loading="list.pending.value"
        :error="list.error.value"
        :page="list.page.value"
        :size="list.size"
        :total="list.total.value"
        :empty-title="$t('admin.applications.emptyTitle')"
        :empty-description="$t('admin.applications.emptyDescription')"
        @retry="list.refresh()"
        @update:page="list.page.value = $event"
      >
        <template #cell-organizationName="{ row }">
          <button
            type="button"
            class="text-start font-semibold wrap-break-word text-action underline-offset-2 hover:underline focus-visible:outline-2 focus-visible:outline-focus"
            @click="openDetails(row)"
          >
            {{ row.organizationName }}
          </button>
        </template>
        <template #cell-clientType="{ row }">
          {{ $t(`admin.applications.type.${row.clientType}`) }}
        </template>
        <template #cell-contact="{ row }">
          <div class="flex min-w-0 flex-col gap-1">
            <span class="wrap-break-word">{{ row.email }}</span>
            <span class="flex flex-wrap items-center gap-x-3 gap-y-1">
              <a
                :href="telHref(row.phone)"
                class="text-action underline-offset-2 hover:underline"
              >{{ row.phone }}</a>
              <a
                :href="whatsappHref(row.phone)"
                target="_blank"
                rel="noopener noreferrer"
                class="text-xs text-action underline-offset-2 hover:underline"
              >{{ $t('admin.applications.whatsapp') }}</a>
            </span>
            <OBadge
              v-if="row.emailTaken && row.status === 'NEW'"
              tone="warn"
              icon="alert"
              size="sm"
            >
              {{ $t('admin.applications.emailTaken') }}
            </OBadge>
          </div>
        </template>
        <template #cell-createdAt="{ row }">
          {{ formatDateTime(row.createdAt) }}
        </template>
        <template #cell-status="{ row }">
          <div class="flex min-w-0 flex-col items-start gap-1">
            <OBadge
              :tone="statusTone(row.status)"
              size="sm"
            >
              {{ $t(`admin.applications.status.${row.status}`) }}
            </OBadge>
            <span
              v-if="row.rejectionReason"
              class="text-xs wrap-break-word text-muted"
            >{{ row.rejectionReason }}</span>
          </div>
        </template>
        <template #actions="{ row }">
          <template v-if="row.status === 'NEW'">
            <OButton
              size="sm"
              icon-left="check"
              :aria-label="$t('admin.applications.approveFor', { name: row.organizationName })"
              @click="openApprove(row)"
            >
              {{ $t('admin.applications.approve') }}
            </OButton>
            <OButton
              size="sm"
              variant="secondary"
              icon-left="x"
              :aria-label="$t('admin.applications.rejectFor', { name: row.organizationName })"
              @click="openReject(row)"
            >
              {{ $t('admin.applications.reject') }}
            </OButton>
          </template>
          <OButton
            v-else-if="row.status === 'REJECTED'"
            size="sm"
            variant="secondary"
            icon-left="repeat"
            :aria-label="$t('admin.applications.reopenFor', { name: row.organizationName })"
            @click="reopen(row)"
          >
            {{ $t('admin.applications.reopen') }}
          </OButton>
          <NuxtLink
            v-else-if="row.createdUserId"
            :to="`/admin/accounts/${row.createdUserId}`"
            class="inline-flex min-h-9 items-center text-sm text-action underline-offset-2 hover:underline"
          >
            {{ $t('admin.applications.openAccount') }}
          </NuxtLink>
        </template>
      </OAdminList>
    </div>

    <OAdminAccountFormDialog
      v-model:open="approveOpen"
      mode="approve"
      :api="api"
      :application="current"
      @done="list.refresh()"
      @stale="list.refresh()"
    />

    <ODialog
      v-model:open="rejectOpen"
      :title="$t('admin.applications.rejectTitle')"
      :description="current ? $t('admin.applications.rejectDescription', { name: current.organizationName }) : undefined"
    >
      <OTextarea
        v-model="reason"
        :label="$t('admin.applications.reasonLabel')"
        :hint="$t('admin.applications.reasonHint')"
        :maxlength="500"
        counter
        :rows="4"
      />
      <template #footer>
        <OButton
          variant="secondary"
          @click="rejectOpen = false"
        >
          {{ $t('admin.common.cancel') }}
        </OButton>
        <OButton
          variant="danger"
          :loading="busy"
          @click="reject"
        >
          {{ $t('admin.applications.reject') }}
        </OButton>
      </template>
    </ODialog>

    <ODialog
      v-model:open="detailsOpen"
      :title="current?.organizationName ?? ''"
      :description="$t('admin.applications.detailsDescription')"
    >
      <ODescriptionList
        v-if="current"
        :items="[
          { term: $t('admin.applications.columns.type'), value: $t(`admin.applications.type.${current.clientType}`) },
          { term: $t('admin.applications.columns.status'), value: $t(`admin.applications.status.${current.status}`) },
          { term: $t('admin.accountForm.email'), value: current.email },
          { term: $t('admin.accountForm.phone'), value: current.phone },
          { term: $t('admin.applications.columns.createdAt'), value: formatDateTime(current.createdAt) },
          { term: $t('admin.applications.handledAt'), value: current.handledAt ? `${formatDateTime(current.handledAt)}${current.handledBy ? ` · ${current.handledBy.displayName}` : ''}` : null },
          { term: $t('admin.applications.reasonLabel'), value: current.rejectionReason },
        ]"
      />
      <OAlert
        v-if="current?.emailTaken && current.status === 'NEW'"
        tone="warn"
        class="mt-3"
      >
        {{ $t('admin.applications.emailTakenHint') }}
      </OAlert>
      <template #footer>
        <OButton
          variant="secondary"
          @click="detailsOpen = false"
        >
          {{ $t('admin.common.close') }}
        </OButton>
        <template v-if="current?.status === 'NEW'">
          <OButton
            variant="secondary"
            @click="openReject(current)"
          >
            {{ $t('admin.applications.reject') }}
          </OButton>
          <OButton @click="openApprove(current)">
            {{ $t('admin.applications.approve') }}
          </OButton>
        </template>
      </template>
    </ODialog>
  </div>
</template>
