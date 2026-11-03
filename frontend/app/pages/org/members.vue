<script setup lang="ts">
import { useForm, useSelector } from '@tanstack/vue-form'
import { z } from 'zod'
import {
  demoInvitations,
  demoMembers,
  demoOrgBranches,
  roleRights,
  rolesFor,
  type BranchScope,
  type DemoInvitation,
  type DemoMember,
  type MembershipRole,
} from '~/mocks/org'
import { useDemoSession } from '~/mocks/session'
import { useDemoViewState } from '~/mocks/state'
import type { MenuItem } from '~/utils/menu'

/**
 * F-ORG-05, F-ORG-06, F-ORG-07 · D-14, K-5. People of the organization: members and invitations.
 * MEMBERS_READ sees the list; MEMBERS_MANAGE also changes roles, removes people and invites. PURCHASER and ANALYST
 * have neither (least privilege) and get «Нет доступа». The last owner cannot be removed or demoted (LAST_OWNER);
 * an ADMIN neither assigns nor removes owners. A role can be limited to chosen branches (cafe, PURCHASER/ANALYST).
 * Preview: `?state=loading|empty|error`; switch the demo role to see the read-only and no-access views.
 */
const { t } = useI18n()
useHead({ title: () => t('org.members.meta') })

const { toast } = useToast()
const session = useDemoSession()
const viewState = useDemoViewState()

const kind = computed(() => (session.kind.value === 'SUPPLIER' ? 'SUPPLIER' : 'CAFE'))
const canRead = computed(() => session.can('MEMBERS_READ'))
const canManage = computed(() => session.can('MEMBERS_MANAGE'))
const viewerIsOwner = computed(() => session.role.value.endsWith('_OWNER'))

const members = ref<DemoMember[]>([])
const invitations = ref<DemoInvitation[]>([])
watch(kind, (value) => {
  members.value = demoMembers[value].map(item => ({ ...item }))
  invitations.value = demoInvitations[value].map(item => ({ ...item }))
}, { immediate: true })

const shownMembers = computed(() => (viewState.value === 'empty' ? members.value.filter(item => item.isMe) : members.value))
const shownInvitations = computed(() => (viewState.value === 'empty' ? [] : invitations.value))
const ownerCount = computed(() => members.value.filter(item => item.role === 'OWNER').length)
const isLastOwner = (member: DemoMember) => member.role === 'OWNER' && ownerCount.value <= 1

const tab = ref('members')
const tabs = computed(() => [
  { value: 'members', label: t('org.members.tabMembers'), count: shownMembers.value.length },
  ...(canManage.value ? [{ value: 'invitations', label: t('org.members.tabInvitations'), count: shownInvitations.value.length }] : []),
])

const mockSent = () => toast({ title: t('org.mock.title'), description: t('org.mock.notSent'), tone: 'info' })

/* ------------------------------------------------------------------ display helpers */

const branchNames = (ids: string[]) => ids
  .map(id => demoOrgBranches.find(branch => branch.id === id)?.name)
  .filter(Boolean)
  .join(', ')
const scopeText = (scope: BranchScope) => (scope.all ? t('org.members.allBranches') : branchNames(scope.branchIds))
const contactOf = (item: { email: string | null, phone: string | null }) => [item.email, item.phone].filter(Boolean).join(' · ')
const lowerFirst = (text: string) => text.charAt(0).toLowerCase() + text.slice(1)

/** «Что может» / «чего не может» for a role, from the permission matrix. */
const roleDescription = (role: MembershipRole): string => {
  const rights = roleRights(kind.value, role)
  const parts = [t(`org.roleSummary.${kind.value}.${role}`)]
  if (rights.can.length) {
    parts.push(t('org.members.canList', { list: rights.can.map(key => lowerFirst(t(`org.rights.${key}`))).join(', ') }))
  }
  if (rights.cannot.length) {
    parts.push(t('org.members.cannotList', { list: rights.cannot.map(key => lowerFirst(t(`org.rights.${key}`))).join(', ') }))
  }
  return parts.join(' ')
}

type RowMode = 'self' | 'manage' | 'none'
const rowMode = (member: DemoMember): RowMode => {
  if (member.isMe) {
    return 'self'
  }
  // An ADMIN neither assigns nor removes owners.
  return canManage.value && (viewerIsOwner.value || member.role !== 'OWNER') ? 'manage' : 'none'
}

const menuItems = (member: DemoMember): MenuItem[] => [
  { id: 'edit', label: t('org.members.menuEdit'), icon: 'settings', onSelect: () => openEdit(member) },
  {
    id: 'remove',
    label: t('org.members.remove'),
    icon: 'trash',
    danger: true,
    disabled: isLastOwner(member),
    hint: isLastOwner(member) ? t('org.members.lastOwner') : undefined,
    onSelect: () => {
      removeTarget.value = member
    },
  },
]

const columns = computed(() => [
  { key: 'member', label: t('org.members.columns.member') },
  { key: 'role', label: t('org.members.columns.role') },
  ...(kind.value === 'CAFE' ? [{ key: 'scope', label: t('org.members.columns.scope') }] : []),
  { key: 'joined', label: t('org.members.columns.joined') },
  ...(canManage.value ? [{ key: 'actions', label: t('org.members.columns.actions'), align: 'end' as const }] : []),
])

/* ------------------------------------------------------------------ invite / edit dialog */

type DialogMode = 'invite' | 'edit'
const dialogOpen = ref(false)
const dialogMode = ref<DialogMode>('invite')
const editingId = ref<string | null>(null)
const editingMember = computed(() => members.value.find(item => item.membershipId === editingId.value) ?? null)

const roleOptions = computed(() => rolesFor(kind.value)
  .filter(role => viewerIsOwner.value || role !== 'OWNER')
  .map(role => ({ value: role, label: t(`org.roles.${role}`), description: roleDescription(role) })))
const scopeOptions = computed(() => [
  { value: 'all', label: t('org.members.scope.all') },
  { value: 'selected', label: t('org.members.scope.selected') },
])
const activeBranches = demoOrgBranches.filter(branch => !branch.archived)

const schema = z.object({
  contact: z.string().trim().refine(
    value => dialogMode.value === 'edit' || (value !== '' && (z.email().safeParse(value).success || isKazakhstanPhone(value))),
    t('org.members.errors.contact'),
  ),
  role: z.string().min(1, t('auth.errors.roleRequired')),
  scopeMode: z.enum(['all', 'selected']),
  branchIds: z.array(z.string()),
}).refine(value => !(value.scopeMode === 'selected' && value.branchIds.length === 0), {
  path: ['branchIds'],
  message: t('org.members.errors.branches'),
})

const form = useForm({
  defaultValues: { contact: '', role: 'PURCHASER', scopeMode: 'all', branchIds: [] as string[] },
  validators: { onBlur: schema, onSubmit: schema },
  canSubmitWhenInvalid: true,
  onSubmit: ({ value }) => {
    const role = value.role as MembershipRole
    // Branch scope only matters for roles that work with purchases.
    const limited = kind.value === 'CAFE' && (role === 'PURCHASER' || role === 'ANALYST') && value.scopeMode === 'selected'
    const scope: BranchScope = limited ? { all: false, branchIds: value.branchIds } : { all: true }

    if (dialogMode.value === 'edit' && editingMember.value) {
      const target = editingMember.value
      if (isLastOwner(target) && role !== 'OWNER') {
        applyServerErrors(form, { status: 409, code: 'LAST_OWNER', errors: [{ field: 'role', message: t('org.members.lastOwnerError') }] })
        return
      }
      mockSent()
      members.value = members.value.map(item => item.membershipId === target.membershipId ? { ...item, role, branchScope: scope } : item)
      dialogOpen.value = false
      return
    }

    const contact = value.contact.trim()
    const isEmail = contact.includes('@')
    if (members.value.some(item => item.email?.toLowerCase() === contact.toLowerCase())) {
      applyServerErrors(form, { status: 409, code: 'ALREADY_MEMBER', errors: [{ field: 'contact', message: t('org.members.alreadyMember') }] })
      return
    }
    mockSent()
    invitations.value = [...invitations.value, {
      id: `inv-demo-${invitations.value.length + 1}`,
      email: isEmail ? contact : null,
      phone: isEmail ? null : contact,
      role,
      branchScope: scope,
      invitedBy: session.me.value.displayName,
      createdAt: '2026-11-03T12:00:00Z',
      expiresAt: '2026-11-10T12:00:00Z',
    }]
    dialogOpen.value = false
    tab.value = 'invitations'
  },
})

const formRole = useSelector(form.store, state => state.values.role)
const formScopeMode = useSelector(form.store, state => state.values.scopeMode)
const scopeApplies = computed(() => kind.value === 'CAFE' && (formRole.value === 'PURCHASER' || formRole.value === 'ANALYST'))

const openInvite = () => {
  dialogMode.value = 'invite'
  editingId.value = null
  form.reset({ contact: '', role: kind.value === 'CAFE' ? 'PURCHASER' : 'CATALOG_MANAGER', scopeMode: 'all', branchIds: [] })
  dialogOpen.value = true
}
const openEdit = (member: DemoMember) => {
  dialogMode.value = 'edit'
  editingId.value = member.membershipId
  form.reset({
    contact: '',
    role: member.role,
    scopeMode: member.branchScope.all ? 'all' : 'selected',
    branchIds: member.branchScope.all ? [] : [...member.branchScope.branchIds],
  })
  dialogOpen.value = true
}
const toggleBranch = (current: unknown, id: string): string[] => {
  const list = Array.isArray(current) ? (current as string[]) : []
  return list.includes(id) ? list.filter(item => item !== id) : [...list, id]
}

/* ------------------------------------------------------------------ remove / leave / revoke */

const removeTarget = ref<DemoMember | null>(null)
const removeOpen = computed({
  get: () => removeTarget.value !== null,
  set: (value) => {
    if (!value) {
      removeTarget.value = null
    }
  },
})
const confirmRemove = () => {
  const target = removeTarget.value
  if (!target || isLastOwner(target)) {
    return
  }
  mockSent()
  members.value = members.value.filter(item => item.membershipId !== target.membershipId)
  removeTarget.value = null
}

const me = computed(() => members.value.find(item => item.isMe) ?? null)
const leaveOpen = ref(false)
const confirmLeave = async () => {
  if (!me.value || isLastOwner(me.value)) {
    return
  }
  mockSent()
  leaveOpen.value = false
  await navigateTo('/onboarding')
}

const revoke = (invitation: DemoInvitation) => {
  mockSent()
  invitations.value = invitations.value.filter(item => item.id !== invitation.id)
  toast({ title: t('org.members.revoked'), tone: 'success' })
}
</script>

<template>
  <div>
    <OPageHeader
      :title="t('org.members.title')"
      :description="canRead ? (canManage ? t('org.members.description') : t('org.members.descriptionReadOnly')) : undefined"
    >
      <template
        v-if="canManage && viewState === 'ready'"
        #actions
      >
        <div class="hidden md:block">
          <OButton
            icon-left="plus"
            @click="openInvite"
          >
            {{ t('org.members.invite') }}
          </OButton>
        </div>
      </template>
    </OPageHeader>

    <!-- No MEMBERS_READ -->
    <OCard
      v-if="!canRead"
      padding="lg"
    >
      <OEmptyState
        icon="lock"
        :title="t('org.members.noAccessTitle')"
        :description="t('org.members.noAccessBody')"
      >
        <template #actions>
          <OButton
            :to="kind === 'SUPPLIER' ? '/supplier' : '/'"
            variant="secondary"
          >
            {{ t('org.members.toHome') }}
          </OButton>
        </template>
      </OEmptyState>
    </OCard>

    <OAlert
      v-else-if="viewState === 'error'"
      tone="error"
      :title="t('org.error.title')"
    >
      {{ t('org.error.body') }}
      <template #actions>
        <OButton
          size="sm"
          variant="secondary"
          icon-left="refresh"
          to="/org/members"
        >
          {{ t('org.error.retry') }}
        </OButton>
      </template>
    </OAlert>

    <div
      v-else-if="viewState === 'loading'"
      class="grid gap-3"
      aria-busy="true"
    >
      <OSpinner
        class="self-start"
        :label="t('org.loading')"
      />
      <OSkeleton
        v-for="n in 4"
        :key="n"
        shape="block"
        height="4.5rem"
      />
    </div>

    <div
      v-else
      class="flex flex-col gap-6"
    >
      <OAlert
        v-if="!canManage"
        tone="info"
        icon="lock"
      >
        {{ t('org.members.readOnly') }}
      </OAlert>

      <OTabs
        v-model="tab"
        :items="tabs"
        :label="t('org.members.tabsLabel')"
      >
        <!-- Members -->
        <template #panel-members>
          <div class="flex flex-col gap-4">
            <OAlert
              v-if="viewState === 'empty'"
              tone="info"
              :title="t('org.members.aloneTitle')"
            >
              {{ t('org.members.aloneBody') }}
              <template
                v-if="canManage"
                #actions
              >
                <OButton
                  size="sm"
                  icon-left="plus"
                  @click="openInvite"
                >
                  {{ t('org.members.invite') }}
                </OButton>
              </template>
            </OAlert>

            <!-- Desktop: table -->
            <div class="hidden @3xl:block">
              <OTable
                :columns="columns"
                :rows="shownMembers"
                :row-key="(row: DemoMember) => row.membershipId"
                :caption="t('org.members.tableCaption')"
              >
                <template #cell-member="{ row }">
                  <div class="flex items-center gap-3">
                    <OAvatar :name="row.displayName" />
                    <div class="min-w-0">
                      <p class="font-medium text-ink">
                        {{ row.displayName }}
                        <OBadge
                          v-if="row.isMe"
                          size="sm"
                          tone="info"
                          class="ml-1 align-middle"
                        >
                          {{ t('org.members.you') }}
                        </OBadge>
                      </p>
                      <p class="max-w-56 text-xs wrap-break-word text-muted">
                        {{ contactOf(row) }}
                      </p>
                    </div>
                  </div>
                </template>
                <template #cell-role="{ row }">
                  <p class="font-medium text-ink">
                    {{ t(`org.roles.${row.role}`) }}
                  </p>
                  <p
                    v-if="isLastOwner(row)"
                    class="mt-0.5 text-xs text-muted"
                  >
                    {{ t('org.members.lastOwner') }}
                  </p>
                </template>
                <template #cell-scope="{ row }">
                  <span class="block max-w-44 text-ink">{{ scopeText(row.branchScope) }}</span>
                </template>
                <template #cell-joined="{ row }">
                  <span class="block max-w-40 text-ink">{{ formatDate(row.joinedAt) }}</span>
                </template>
                <template #cell-actions="{ row }">
                  <div class="flex justify-end gap-2">
                    <ODropdownMenu
                      v-if="rowMode(row) === 'manage'"
                      :items="menuItems(row)"
                      :label="t('org.members.menuLabel', { name: row.displayName })"
                    >
                      <template #trigger>
                        <OButton
                          size="sm"
                          variant="secondary"
                          icon-right="down"
                          :aria-label="t('org.members.menuLabel', { name: row.displayName })"
                        >
                          {{ t('org.members.actions') }}
                        </OButton>
                      </template>
                    </ODropdownMenu>
                    <OButton
                      v-if="rowMode(row) === 'self'"
                      size="sm"
                      variant="ghost"
                      :aria-label="t('org.members.leaveLabel')"
                      @click="leaveOpen = true"
                    >
                      {{ t('org.members.leave') }}
                    </OButton>
                  </div>
                </template>
              </OTable>
            </div>

            <!-- Mobile: cards -->
            <ul
              class="grid gap-3 @3xl:hidden"
              :aria-label="t('org.members.tableCaption')"
            >
              <li
                v-for="member in shownMembers"
                :key="member.membershipId"
              >
                <OCard>
                  <div class="flex items-start gap-3">
                    <OAvatar
                      :name="member.displayName"
                      size="lg"
                    />
                    <div class="min-w-0 flex-1">
                      <h3 class="text-base font-semibold wrap-break-word text-ink">
                        {{ member.displayName }}
                        <OBadge
                          v-if="member.isMe"
                          size="sm"
                          tone="info"
                          class="ml-1 align-middle"
                        >
                          {{ t('org.members.you') }}
                        </OBadge>
                      </h3>
                      <p class="text-xs wrap-break-word text-muted">
                        {{ contactOf(member) }}
                      </p>
                    </div>
                  </div>
                  <dl class="grid grid-cols-[auto_minmax(0,1fr)] gap-x-4 gap-y-1.5 text-sm">
                    <dt class="text-muted">
                      {{ t('org.members.columns.role') }}
                    </dt>
                    <dd class="text-ink">
                      {{ t(`org.roles.${member.role}`) }}
                      <span
                        v-if="isLastOwner(member)"
                        class="block text-xs text-muted"
                      >{{ t('org.members.lastOwner') }}</span>
                    </dd>
                    <template v-if="kind === 'CAFE'">
                      <dt class="text-muted">
                        {{ t('org.members.columns.scope') }}
                      </dt>
                      <dd class="text-ink">
                        {{ scopeText(member.branchScope) }}
                      </dd>
                    </template>
                    <dt class="text-muted">
                      {{ t('org.members.columns.joined') }}
                    </dt>
                    <dd class="text-ink">
                      {{ formatDate(member.joinedAt) }}
                    </dd>
                  </dl>
                  <template
                    v-if="rowMode(member) !== 'none'"
                    #footer
                  >
                    <template v-if="rowMode(member) === 'manage'">
                      <OButton
                        size="sm"
                        variant="secondary"
                        :aria-label="t('org.members.editLabel', { name: member.displayName })"
                        @click="openEdit(member)"
                      >
                        {{ t('org.members.edit') }}
                      </OButton>
                      <OButton
                        size="sm"
                        variant="ghost"
                        class="ml-auto"
                        :disabled="isLastOwner(member)"
                        :aria-label="t('org.members.removeLabel', { name: member.displayName })"
                        @click="removeTarget = member"
                      >
                        {{ t('org.members.remove') }}
                      </OButton>
                    </template>
                    <OButton
                      v-else
                      size="sm"
                      variant="ghost"
                      :aria-label="t('org.members.leaveLabel')"
                      @click="leaveOpen = true"
                    >
                      {{ t('org.members.leave') }}
                    </OButton>
                  </template>
                </OCard>
              </li>
            </ul>
          </div>
        </template>

        <!-- Invitations -->
        <template #panel-invitations>
          <OCard
            v-if="shownInvitations.length === 0"
            padding="lg"
          >
            <OEmptyState
              icon="mail"
              :title="t('org.members.invitationsEmptyTitle')"
              :description="t('org.members.invitationsEmptyBody')"
            >
              <template #actions>
                <OButton
                  icon-left="plus"
                  @click="openInvite"
                >
                  {{ t('org.members.invite') }}
                </OButton>
              </template>
            </OEmptyState>
          </OCard>
          <ul
            v-else
            class="grid gap-3"
            :aria-label="t('org.members.tabInvitations')"
          >
            <li
              v-for="invitation in shownInvitations"
              :key="invitation.id"
            >
              <OCard>
                <div class="flex flex-wrap items-center gap-x-4 gap-y-3">
                  <span class="grid size-10 shrink-0 place-items-center rounded-control bg-mint text-action">
                    <OIcon
                      :name="invitation.email ? 'mail' : 'phone'"
                      :size="20"
                    />
                  </span>
                  <div class="min-w-0 flex-1 basis-56">
                    <h3 class="truncate text-base font-semibold text-ink">
                      {{ invitation.email ?? invitation.phone }}
                    </h3>
                    <p class="text-xs text-muted">
                      {{ t(`org.roles.${invitation.role}`) }}<template v-if="kind === 'CAFE'">
                        · {{ scopeText(invitation.branchScope) }}
                      </template>
                    </p>
                    <p class="mt-0.5 text-xs text-muted">
                      {{ t('org.members.invitedBy', { name: invitation.invitedBy }) }} · {{ t('org.members.expires', { date: formatDate(invitation.expiresAt) }) }}
                    </p>
                  </div>
                  <OButton
                    variant="ghost"
                    size="sm"
                    :aria-label="t('org.members.revokeLabel', { contact: invitation.email ?? invitation.phone ?? '' })"
                    @click="revoke(invitation)"
                  >
                    {{ t('org.members.revoke') }}
                  </OButton>
                </div>
              </OCard>
            </li>
          </ul>
        </template>
      </OTabs>
    </div>

    <OMobileAction v-if="canRead && canManage && viewState === 'ready'">
      <OButton
        block
        icon-left="plus"
        @click="openInvite"
      >
        {{ t('org.members.invite') }}
      </OButton>
    </OMobileAction>

    <!-- Invite / change role -->
    <ODialog
      v-model:open="dialogOpen"
      size="lg"
      :title="dialogMode === 'invite' ? t('org.members.dialog.inviteTitle') : t('org.members.dialog.editTitle', { name: editingMember?.displayName ?? '' })"
      :description="dialogMode === 'invite' ? t('org.members.dialog.inviteDescription') : t('org.members.dialog.editDescription')"
    >
      <OForm :form="form">
        <OAlert
          v-if="dialogMode === 'edit' && editingMember && isLastOwner(editingMember)"
          tone="warn"
          :title="t('org.members.lastOwnerTitle')"
        >
          {{ t('org.members.lastOwnerBody') }}
        </OAlert>
        <OFormInput
          v-if="dialogMode === 'invite'"
          name="contact"
          :label="t('org.members.dialog.contact')"
          :hint="t('org.members.dialog.contactHint')"
          autocomplete="off"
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
        <template v-if="scopeApplies">
          <OFormRadioGroup
            name="scopeMode"
            :label="t('org.members.dialog.scope')"
            :hint="t('org.members.dialog.scopeHint')"
            :options="scopeOptions"
            orientation="horizontal"
          />
          <OFormField
            v-if="formScopeMode === 'selected'"
            v-slot="field"
            name="branchIds"
            :label="t('org.members.dialog.branches')"
            fieldset
          >
            <div class="flex flex-col gap-3 rounded-field border border-line bg-canvas p-4">
              <OCheckbox
                v-for="branch in activeBranches"
                :key="branch.id"
                :label="branch.name"
                :model-value="Array.isArray(field.value) && field.value.includes(branch.id)"
                @update:model-value="field.setValue(toggleBranch(field.value, branch.id))"
                @blur="field.onBlur"
              />
            </div>
          </OFormField>
        </template>
        <div class="flex flex-col-reverse gap-2 sm:flex-row sm:justify-end">
          <OButton
            variant="secondary"
            @click="dialogOpen = false"
          >
            {{ t('org.cancel') }}
          </OButton>
          <OFormSubmit>{{ dialogMode === 'invite' ? t('org.members.dialog.sendInvite') : t('org.members.dialog.save') }}</OFormSubmit>
        </div>
      </OForm>
    </ODialog>

    <!-- Remove -->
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
          @click="confirmRemove"
        >
          {{ t('org.members.removeDialog.confirm') }}
        </OButton>
      </div>
    </ODialog>

    <!-- Leave -->
    <ODialog
      v-model:open="leaveOpen"
      :title="t('org.members.leaveDialog.title', { org: session.organization.value.name })"
      :description="t('org.members.leaveDialog.description')"
    >
      <div class="flex flex-col gap-4">
        <OAlert
          v-if="me && isLastOwner(me)"
          tone="warn"
          :title="t('org.members.lastOwnerTitle')"
        >
          {{ t('org.members.leaveDialog.lastOwnerBody') }}
        </OAlert>
        <div class="flex flex-col-reverse gap-2 sm:flex-row sm:justify-end">
          <OButton
            variant="secondary"
            @click="leaveOpen = false"
          >
            {{ t('org.cancel') }}
          </OButton>
          <OButton
            variant="danger"
            :disabled="Boolean(me && isLastOwner(me))"
            @click="confirmLeave"
          >
            {{ t('org.members.leaveDialog.confirm') }}
          </OButton>
        </div>
      </div>
    </ODialog>
  </div>
</template>
