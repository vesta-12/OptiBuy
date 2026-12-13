<script setup lang="ts">
import { useForm } from '@tanstack/vue-form'
import { z } from 'zod'
import { toApiError } from '~/utils/api-client'
import type { Page } from '~/utils/api-types-catalog'
import type { MembershipRole } from '~/utils/api-types'

/**
 * F-ORG-05, F-ORG-07 · D-14, D-42. People of the organization on the real API:
 * `GET/POST /api/organizations/{id}/members`, `DELETE …/members/{membershipId}`.
 * Adding takes an e-mail of an EXISTING account (invitations by link are not built yet) and a role. MEMBERS_READ sees
 * the list, MEMBERS_MANAGE adds and removes; an ADMIN neither assigns nor removes owners and the last owner stays
 * (the server answers LAST_OWNER / ROLE_NOT_ALLOWED). Role changes and branch limits are not offered here.
 */
type Member = {
  membershipId: string
  userId: string
  displayName: string
  email: string | null
  phone: string | null
  role: MembershipRole
  joinedAt: string
}

const { t } = useI18n()
useHead({ title: () => t('org.members.meta') })

const api = useApi()
const session = useSession()
const { toast } = useToast()
const { handle } = useErrorHandling()
const validation = useIdentityValidation()

const organizationId = computed(() => session.activeMembership.value?.organizationId ?? null)
const kind = computed(() => (session.kind.value === 'SUPPLIER' ? 'SUPPLIER' : 'CAFE'))
const canRead = computed(() => session.can('MEMBERS_READ'))
const canManage = computed(() => session.can('MEMBERS_MANAGE'))
const viewerIsOwner = computed(() => session.activeMembership.value?.role === 'OWNER')

const members = ref<Member[]>([])
const loading = ref(true)
const failed = ref(false)

const load = async (): Promise<void> => {
  if (!organizationId.value || !canRead.value) {
    loading.value = false
    return
  }
  loading.value = true
  failed.value = false
  try {
    const page = await api<Page<Member>>(`/api/organizations/${organizationId.value}/members`, { query: { size: 100, sort: 'joinedAt,asc' } })
    members.value = page.items
  }
  catch {
    failed.value = true
  }
  finally {
    loading.value = false
  }
}
onMounted(load)

const isMe = (member: Member) => member.userId === session.me.value?.id
const ownerCount = computed(() => members.value.filter(item => item.role === 'OWNER').length)
const canRemove = (member: Member) =>
  canManage.value && !isMe(member) && (viewerIsOwner.value || member.role !== 'OWNER') && !(member.role === 'OWNER' && ownerCount.value <= 1)

/* ------------------------------------------------------------------ add */

const addOpen = ref(false)
const roleOptions = computed(() => {
  const roles: MembershipRole[] = kind.value === 'CAFE'
    ? ['ADMIN', 'PURCHASER', 'ANALYST']
    : ['ADMIN', 'CATALOG_MANAGER', 'ANALYST']
  return (viewerIsOwner.value ? (['OWNER', ...roles] as MembershipRole[]) : roles)
    .map(role => ({ value: role, label: t(`org.roles.${role}`), description: t(`org.roleSummary.${kind.value}.${role}`) }))
})

const schema = z.object({
  email: validation.email(),
  role: z.string().min(1, t('auth.errors.roleRequired')),
})
const form = useForm({
  defaultValues: { email: '', role: kind.value === 'CAFE' ? 'PURCHASER' : 'CATALOG_MANAGER' },
  validators: { onBlur: schema, onSubmit: schema },
  canSubmitWhenInvalid: true,
  onSubmit: async ({ value }) => {
    try {
      const added = await api<Member>(`/api/organizations/${organizationId.value}/members`, {
        method: 'POST',
        body: { email: value.email.trim(), role: value.role },
      })
      members.value = [...members.value, added]
      addOpen.value = false
      toast({ title: t('org.members.added'), tone: 'success' })
    }
    catch (error) {
      const code = toApiError(error).code
      if (code === 'ALREADY_MEMBER') {
        applyServerErrors(form, { status: 409, code, errors: [{ field: 'email', message: t('org.members.alreadyMember') }] })
        return
      }
      if (code === 'NOT_FOUND' || code === 'USER_NOT_FOUND') {
        applyServerErrors(form, { status: 404, code, errors: [{ field: 'email', message: t('org.members.noSuchAccount') }] })
        return
      }
      handle(error, {
        form,
        title: t('org.members.addFailed'),
        messages: { ROLE_NOT_ALLOWED: t('org.members.roleNotAllowed') },
      })
    }
  },
})
watch(addOpen, (open) => {
  if (!open) {
    form.reset()
  }
})

/* ------------------------------------------------------------------ remove */

const removeTarget = ref<Member | null>(null)
const removeOpen = computed({
  get: () => removeTarget.value !== null,
  set: (value) => {
    if (!value) {
      removeTarget.value = null
    }
  },
})
const removing = ref(false)
const confirmRemove = async () => {
  const target = removeTarget.value
  if (!target) {
    return
  }
  removing.value = true
  try {
    await api(`/api/organizations/${organizationId.value}/members/${target.membershipId}`, { method: 'DELETE' })
    members.value = members.value.filter(item => item.membershipId !== target.membershipId)
    removeTarget.value = null
    toast({ title: t('org.members.removed'), tone: 'success' })
  }
  catch (error) {
    handle(error, {
      title: t('org.members.removeFailed'),
      messages: { LAST_OWNER: t('org.members.lastOwnerError'), ROLE_NOT_ALLOWED: t('org.members.roleNotAllowed') },
    })
  }
  finally {
    removing.value = false
  }
}
</script>

<template>
  <div>
    <OPageHeader
      :title="t('org.members.title')"
      :description="canRead ? (canManage ? t('org.members.description') : t('org.members.descriptionReadOnly')) : undefined"
    >
      <template
        v-if="canManage"
        #actions
      >
        <OButton
          icon-left="plus"
          @click="addOpen = true"
        >
          {{ t('org.members.add') }}
        </OButton>
      </template>
    </OPageHeader>

    <OEmptyState
      v-if="!canRead"
      icon="lock"
      :title="t('org.members.noAccessTitle')"
      :description="t('org.members.noAccessBody')"
    >
      <template #actions>
        <OButton to="/">
          {{ t('org.members.toHome') }}
        </OButton>
      </template>
    </OEmptyState>

    <OAlert
      v-else-if="failed"
      tone="error"
      :title="t('org.error.title')"
    >
      {{ t('org.error.body') }}
      <template #actions>
        <OButton
          size="sm"
          variant="secondary"
          icon-left="refresh"
          @click="load"
        >
          {{ t('org.error.retry') }}
        </OButton>
      </template>
    </OAlert>

    <div
      v-else-if="loading"
      class="grid max-w-3xl gap-3"
      aria-busy="true"
    >
      <OSpinner
        class="self-start"
        :label="t('org.loading')"
      />
      <OSkeleton
        v-for="n in 3"
        :key="n"
        shape="block"
        height="4.5rem"
      />
    </div>

    <div
      v-else
      class="grid max-w-3xl gap-4"
    >
      <OAlert
        v-if="canManage"
        tone="info"
        :title="t('org.members.existingOnlyTitle')"
      >
        {{ t('org.members.existingOnlyBody') }}
      </OAlert>
      <ul
        class="divide-y divide-line overflow-hidden rounded-component border border-line bg-surface"
        :aria-label="t('org.members.tableCaption')"
      >
        <li
          v-for="member in members"
          :key="member.membershipId"
          class="flex flex-wrap items-center gap-x-4 gap-y-2 p-4"
        >
          <OAvatar :name="member.displayName" />
          <div class="min-w-0 flex-1 basis-48">
            <p class="truncate font-medium text-ink">
              {{ member.displayName }}
              <OBadge
                v-if="isMe(member)"
                tone="info"
                size="sm"
              >
                {{ t('org.members.you') }}
              </OBadge>
            </p>
            <p class="truncate text-xs text-muted">
              {{ [member.email, member.phone].filter(Boolean).join(' · ') }}
            </p>
          </div>
          <OBadge>{{ t(`org.roles.${member.role}`) }}</OBadge>
          <OButton
            v-if="canRemove(member)"
            variant="danger"
            size="sm"
            :aria-label="t('org.members.removeLabel', { name: member.displayName })"
            @click="removeTarget = member"
          >
            {{ t('org.members.remove') }}
          </OButton>
        </li>
      </ul>
    </div>

    <ODialog
      v-model:open="addOpen"
      :title="t('org.members.dialog.addTitle')"
      :description="t('org.members.dialog.addDescription')"
    >
      <OForm :form="form">
        <OFormInput
          name="email"
          type="email"
          :label="t('org.members.dialog.email')"
          :hint="t('org.members.dialog.emailHint')"
          autocomplete="off"
          inputmode="email"
          autocapitalize="none"
          spellcheck="false"
          required
        />
        <OFormRadioGroup
          name="role"
          :label="t('org.members.dialog.role')"
          :options="roleOptions"
          required
        />
        <div class="flex flex-col-reverse gap-2 sm:flex-row sm:justify-end">
          <OButton
            variant="secondary"
            @click="addOpen = false"
          >
            {{ t('org.cancel') }}
          </OButton>
          <OFormSubmit>{{ t('org.members.dialog.add') }}</OFormSubmit>
        </div>
      </OForm>
    </ODialog>

    <ODialog
      v-model:open="removeOpen"
      size="sm"
      :title="t('org.members.removeDialog.title', { name: removeTarget?.displayName ?? '' })"
      :description="t('org.members.removeDialog.description')"
    >
      <div class="flex flex-col-reverse gap-2 sm:flex-row sm:justify-end">
        <OButton
          variant="secondary"
          @click="removeOpen = false"
        >
          {{ t('org.cancel') }}
        </OButton>
        <OButton
          variant="danger"
          :loading="removing"
          @click="confirmRemove"
        >
          {{ t('org.members.removeDialog.confirm') }}
        </OButton>
      </div>
    </ODialog>
  </div>
</template>
