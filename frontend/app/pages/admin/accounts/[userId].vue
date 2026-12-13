<script setup lang="ts">
import { useForm } from '@tanstack/vue-form'
import { z } from 'zod'
import { toApiError } from '~/utils/api-client'
import type { AdminAccountDetails, AdminAccountOrganization } from '~/utils/api-types-admin-platform'
import { applyServerErrors } from '~/utils/forms'
import { formatDateTime } from '~/utils/format'

/**
 * /admin/accounts/[userId] (D-42): everything about one account — its organizations with members and branches, last
 * sign-in, dates. The operator edits the name, e-mail and phone, renames an organization, blocks (with a reason) or
 * unblocks, resets the password (confirmation first; the new one is shown once) and opens the supplier profile.
 * Every change carries the version; a conflict reloads the account.
 */
definePageMeta({ layout: 'admin' })

const { t } = useI18n()
const route = useRoute()
const { toast } = useToast()
const { report } = useAdminErrors()
useOperatorGuard()
const api = useAdminApi()
const siteUrl = useSiteUrl()
const userId = computed(() => String(route.params.userId))

const account = useRemote<AdminAccountDetails>(() => api.accounts.get(userId.value), [userId])
const data = account.data
useHead({ title: () => data.value?.displayName ?? t('admin.accounts.title') })

/* ------------------------------------------------------------------ edit */

const editSchema = z.object({
  displayName: z.string().trim().min(1, t('admin.accountForm.errors.displayName')).max(200, t('admin.accountForm.errors.max')),
  email: z.string().trim().min(1, t('admin.accountForm.errors.email')).email(t('admin.accountForm.errors.email')).max(200, t('admin.accountForm.errors.max')),
  phone: z.string().trim().max(40, t('admin.accountForm.errors.max')),
})
const editValues = () => ({ displayName: data.value?.displayName ?? '', email: data.value?.email ?? '', phone: data.value?.phone ?? '' })
const editOpen = ref(false)
const editForm = useForm({
  defaultValues: editValues(),
  validators: { onBlur: editSchema, onSubmit: editSchema },
  canSubmitWhenInvalid: true,
  onSubmit: async ({ value }) => {
    if (!data.value) {
      return
    }
    try {
      await api.accounts.update(data.value.id, {
        displayName: value.displayName.trim(), email: value.email.trim(), phone: value.phone.trim() || null, version: data.value.version,
      })
      editOpen.value = false
      toast({ title: t('admin.accounts.savedToast'), tone: 'success' })
      await account.refresh()
    }
    catch (raised) {
      const error = toApiError(raised)
      if (error.code === 'EMAIL_TAKEN') {
        applyServerErrors(editForm, { status: 409, code: error.code, errors: [{ field: 'email', message: t('admin.errors.EMAIL_TAKEN') }] })
      }
      else if (error.problem?.errors?.length) {
        applyServerErrors(editForm, error.problem)
      }
      else if (await report(error, { reload: account.refresh })) {
        editOpen.value = false
      }
    }
  },
})
const openEdit = () => {
  editForm.reset(editValues())
  editOpen.value = true
}

/* ------------------------------------------------------------------ organization rename */

const renameTarget = ref<AdminAccountOrganization | null>(null)
const renameOpen = ref(false)
const renameName = ref('')
const renameBusy = ref(false)
const openRename = (organization: AdminAccountOrganization) => {
  renameTarget.value = organization
  renameName.value = organization.name
  renameOpen.value = true
}
const renameError = computed(() => (renameName.value.trim() === '' ? t('admin.accounts.renameRequired') : undefined))
const rename = async () => {
  if (!renameTarget.value || renameError.value || renameBusy.value) {
    return
  }
  renameBusy.value = true
  try {
    await api.organizations.rename(renameTarget.value.id, renameName.value.trim(), renameTarget.value.version)
    renameOpen.value = false
    toast({ title: t('admin.accounts.savedToast'), tone: 'success' })
    await account.refresh()
  }
  catch (raised) {
    if (await report(raised, { reload: account.refresh })) {
      renameOpen.value = false
    }
  }
  finally {
    renameBusy.value = false
  }
}

/* ------------------------------------------------------------------ block, unblock, reset */

const blockOpen = ref(false)
const blockReason = ref('')
const resetOpen = ref(false)
const resetPassword = ref<string | null>(null)
const busy = ref(false)

const run = async (action: () => Promise<unknown>, done: () => void): Promise<void> => {
  if (busy.value) {
    return
  }
  busy.value = true
  try {
    await action()
    done()
    await account.refresh()
  }
  catch (raised) {
    await report(raised, { reload: account.refresh })
    blockOpen.value = false
    resetOpen.value = false
  }
  finally {
    busy.value = false
  }
}
const block = () => run(() => api.accounts.block(userId.value, blockReason.value.trim() || undefined), () => {
  blockOpen.value = false
  toast({ title: t('admin.accounts.blockedToast'), tone: 'success' })
})
const unblock = () => run(() => api.accounts.unblock(userId.value), () => toast({ title: t('admin.accounts.unblockedToast'), tone: 'success' }))
const reset = () => run(async () => {
  resetPassword.value = (await api.accounts.resetPassword(userId.value)).temporaryPassword
}, () => {})
const closeReset = () => {
  resetOpen.value = false
  resetPassword.value = null
}
watch(resetOpen, (isOpen) => {
  if (!isOpen) {
    resetPassword.value = null
  }
})

/* ------------------------------------------------------------------ supplier profile */

const supplierId = ref<string | null>(null)
watch(() => data.value?.id, async () => {
  supplierId.value = null
  const supplierOrg = data.value?.organizations.find(item => item.type === 'SUPPLIER')
  if (!supplierOrg) {
    return
  }
  try {
    supplierId.value = (await api.suppliers.list({ organizationId: supplierOrg.id, size: 1 })).items[0]?.id ?? null
  }
  catch {
    supplierId.value = null
  }
}, { immediate: true })

const roleLabel = (role: string): string => (role === 'OWNER' ? t('admin.accounts.roles.OWNER') : role === 'MEMBER' ? t('admin.accounts.roles.MEMBER') : role)
</script>

<template>
  <div>
    <OPageHeader
      :title="data?.displayName ?? $t('admin.accounts.title')"
      :eyebrow="$t('admin.accounts.title')"
      :back="{ to: '/admin/accounts', label: $t('admin.common.backToList') }"
    >
      <template
        v-if="data"
        #actions
      >
        <OButton
          variant="secondary"
          icon-left="settings"
          @click="openEdit"
        >
          {{ $t('admin.accounts.edit') }}
        </OButton>
        <OButton
          v-if="supplierId"
          variant="secondary"
          icon-left="store"
          :to="`/admin/suppliers/${supplierId}`"
        >
          {{ $t('admin.accounts.supplierProfile') }}
        </OButton>
      </template>
    </OPageHeader>

    <div
      v-if="account.pending.value && !data"
      class="flex flex-col gap-3"
      aria-busy="true"
    >
      <OSkeleton
        v-for="index in 3"
        :key="index"
        shape="block"
        height="6rem"
      />
      <p
        class="sr-only"
        role="status"
      >
        {{ $t('common.loading') }}
      </p>
    </div>
    <OEmptyState
      v-else-if="account.error.value?.status === 404"
      kind="nothing-found"
      :title="$t('admin.accounts.notFound')"
    />
    <OAlert
      v-else-if="account.error.value"
      tone="error"
      :title="$t('admin.common.errorTitle')"
    >
      {{ $t('admin.common.listError') }}
      <template #actions>
        <OButton
          variant="secondary"
          size="sm"
          icon-left="refresh"
          @click="account.refresh()"
        >
          {{ $t('admin.common.retry') }}
        </OButton>
      </template>
    </OAlert>

    <div
      v-else-if="data"
      class="flex min-w-0 flex-col gap-5"
    >
      <OAlert
        v-if="data.blocked"
        tone="error"
        :title="$t('admin.accounts.blockedTitle')"
      >
        {{ data.blockedReason || $t('admin.accounts.noReason') }}
        <span v-if="data.blockedAt"> · {{ formatDateTime(data.blockedAt) }}</span>
      </OAlert>

      <OCard
        as="section"
        aria-labelledby="account-info"
      >
        <h2
          id="account-info"
          class="font-display text-base font-semibold text-ink"
        >
          {{ $t('admin.accounts.info') }}
        </h2>
        <ODescriptionList
          :items="[
            { term: $t('admin.accountForm.email'), value: data.email },
            { term: $t('admin.accountForm.phone'), value: data.phone },
            { term: $t('admin.accounts.columns.kind'), value: $t(`admin.accounts.kinds.${data.kind}`) },
            { term: $t('admin.accounts.columns.status'), value: data.blocked ? $t('admin.accounts.blocked') : $t('admin.accounts.active') },
            { term: $t('admin.accounts.columns.lastLogin'), value: data.lastLoginAt ? formatDateTime(data.lastLoginAt) : $t('admin.accounts.neverSignedIn') },
            { term: $t('admin.accounts.createdAt'), value: formatDateTime(data.createdAt) },
            { term: $t('admin.accounts.mustChange'), value: data.mustChangePassword ? $t('admin.common.yes') : $t('admin.common.no') },
          ]"
        />
        <div class="flex flex-wrap gap-2">
          <OButton
            v-if="!data.blocked"
            variant="danger"
            icon-left="lock"
            @click="blockReason = ''; blockOpen = true"
          >
            {{ $t('admin.accounts.block') }}
          </OButton>
          <OButton
            v-else
            variant="secondary"
            icon-left="check"
            :loading="busy"
            @click="unblock"
          >
            {{ $t('admin.accounts.unblock') }}
          </OButton>
          <OButton
            variant="secondary"
            icon-left="refresh"
            @click="resetOpen = true"
          >
            {{ $t('admin.accounts.resetPassword') }}
          </OButton>
        </div>
      </OCard>

      <section
        aria-labelledby="account-orgs"
        class="flex min-w-0 flex-col gap-3"
      >
        <h2
          id="account-orgs"
          class="font-display text-base font-semibold text-ink"
        >
          {{ $t('admin.accounts.organizations') }}
        </h2>
        <p
          v-if="data.organizations.length === 0"
          class="text-sm text-muted"
        >
          {{ $t('admin.accounts.noOrganizations') }}
        </p>
        <OCard
          v-for="organization in data.organizations"
          :key="organization.id"
          as="article"
        >
          <div class="flex min-w-0 flex-wrap items-center justify-between gap-2">
            <div class="min-w-0">
              <h3 class="text-sm font-semibold wrap-break-word text-ink">
                {{ organization.name }}
              </h3>
              <p class="text-xs text-muted">
                {{ $t(`admin.applications.type.${organization.type}`) }} · {{ roleLabel(organization.role) }}
              </p>
            </div>
            <OButton
              size="sm"
              variant="secondary"
              :aria-label="$t('admin.accounts.renameFor', { name: organization.name })"
              @click="openRename(organization)"
            >
              {{ $t('admin.accounts.rename') }}
            </OButton>
          </div>
          <template
            v-for="detail in data.organizationDetails.filter(item => item.id === organization.id)"
            :key="detail.id"
          >
            <div class="grid min-w-0 grid-cols-1 gap-4 md:grid-cols-2">
              <div class="min-w-0">
                <h4 class="mb-1 text-xs font-semibold text-muted">
                  {{ $t('admin.accounts.members') }}
                </h4>
                <ul class="flex flex-col gap-1 text-sm">
                  <li
                    v-for="member in detail.members"
                    :key="member.userId"
                    class="wrap-break-word"
                  >
                    {{ member.displayName }} · {{ member.email }} · {{ roleLabel(member.role) }}
                  </li>
                </ul>
              </div>
              <div class="min-w-0">
                <h4 class="mb-1 text-xs font-semibold text-muted">
                  {{ $t('admin.accounts.branches') }}
                </h4>
                <p
                  v-if="detail.branches.length === 0"
                  class="text-sm text-muted"
                >
                  {{ $t('admin.accounts.noBranches') }}
                </p>
                <ul
                  v-else
                  class="flex flex-col gap-1 text-sm"
                >
                  <li
                    v-for="branch in detail.branches"
                    :key="branch.id"
                    class="wrap-break-word"
                  >
                    {{ branch.name }} — {{ branch.address }}
                    <OBadge
                      v-if="branch.archived"
                      size="sm"
                    >
                      {{ $t('admin.common.archived') }}
                    </OBadge>
                  </li>
                </ul>
              </div>
            </div>
          </template>
        </OCard>
      </section>
    </div>

    <ODialog
      v-model:open="editOpen"
      :title="$t('admin.accounts.edit')"
      :description="$t('admin.accounts.editDescription')"
    >
      <OForm
        id="account-edit-form"
        :form="editForm"
        class="gap-4"
      >
        <OFormInput
          name="displayName"
          :label="$t('admin.accountForm.displayName')"
          required
        />
        <OFormInput
          name="email"
          type="email"
          :label="$t('admin.accountForm.email')"
          :hint="$t('admin.accounts.emailHint')"
          required
        />
        <OFormInput
          name="phone"
          type="tel"
          :label="$t('admin.accountForm.phone')"
        />
      </OForm>
      <template #footer>
        <OButton
          variant="secondary"
          @click="editOpen = false"
        >
          {{ $t('admin.common.cancel') }}
        </OButton>
        <OButton
          type="submit"
          form="account-edit-form"
        >
          {{ $t('admin.common.save') }}
        </OButton>
      </template>
    </ODialog>

    <ODialog
      v-model:open="renameOpen"
      size="sm"
      :title="$t('admin.accounts.rename')"
    >
      <OInput
        v-model="renameName"
        :label="$t('admin.accounts.organizationName')"
        :error="renameError"
        @keydown.enter.prevent="rename"
      />
      <template #footer>
        <OButton
          variant="secondary"
          @click="renameOpen = false"
        >
          {{ $t('admin.common.cancel') }}
        </OButton>
        <OButton
          :loading="renameBusy"
          @click="rename"
        >
          {{ $t('admin.common.save') }}
        </OButton>
      </template>
    </ODialog>

    <ODialog
      v-model:open="blockOpen"
      :title="$t('admin.accounts.blockTitle')"
      :description="$t('admin.accounts.blockDescription')"
    >
      <OTextarea
        v-model="blockReason"
        :label="$t('admin.accounts.blockReason')"
        :maxlength="500"
        counter
        :rows="3"
      />
      <template #footer>
        <OButton
          variant="secondary"
          @click="blockOpen = false"
        >
          {{ $t('admin.common.cancel') }}
        </OButton>
        <OButton
          variant="danger"
          :loading="busy"
          @click="block"
        >
          {{ $t('admin.accounts.block') }}
        </OButton>
      </template>
    </ODialog>

    <ODialog
      v-model:open="resetOpen"
      :title="resetPassword ? $t('admin.accountForm.createdTitle') : $t('admin.accounts.resetTitle')"
      :description="resetPassword ? undefined : $t('admin.accounts.resetDescription')"
    >
      <OOneTimePassword
        v-if="resetPassword && data"
        :login="data.email"
        :password="resetPassword"
        :site-url="siteUrl"
      />
      <template #footer>
        <template v-if="resetPassword">
          <OButton @click="closeReset">
            {{ $t('admin.accountForm.done') }}
          </OButton>
        </template>
        <template v-else>
          <OButton
            variant="secondary"
            @click="resetOpen = false"
          >
            {{ $t('admin.common.cancel') }}
          </OButton>
          <OButton
            variant="danger"
            :loading="busy"
            @click="reset"
          >
            {{ $t('admin.accounts.resetConfirm') }}
          </OButton>
        </template>
      </template>
    </ODialog>
  </div>
</template>
