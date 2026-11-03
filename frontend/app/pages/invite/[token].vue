<script setup lang="ts">
import {
  demoInvitationPreview,
  roleRights,
  rolesFor,
  type InvitationPreview,
  type MembershipRole,
  type OrgKind,
} from '~/mocks/org'
import { homePathFor, useDemoSession } from '~/mocks/session'

/**
 * F-ORG-06 · D-14, K-5. The page a person opens from an invitation e-mail or SMS (`/invite/:token`).
 * It says who invites, to what, with which role and what that role can and cannot do, then offers accept / decline.
 * The token only identifies the invitation; the server checks that the signed-in account matches the recipient.
 * Preview: `?state=guest|expired|used|mismatch|type-mismatch`, `?role=ANALYST`, `?kind=supplier`.
 */
definePageMeta({ layout: 'auth' })

const { t } = useI18n()
useHead({ title: () => t('auth.invite.meta') })

type InviteView = 'pending' | 'guest' | 'expired' | 'used' | 'mismatch' | 'type-mismatch'
const VIEWS: InviteView[] = ['pending', 'guest', 'expired', 'used', 'mismatch', 'type-mismatch']

const route = useRoute()
const { toast } = useToast()
const session = useDemoSession()

const view = computed<InviteView>(() => {
  const raw = route.query.state
  return typeof raw === 'string' && VIEWS.includes(raw as InviteView) ? (raw as InviteView) : 'pending'
})

const invitation = computed<InvitationPreview>(() => {
  const kind: OrgKind = route.query.kind === 'supplier' ? 'SUPPLIER' : demoInvitationPreview.organizationType
  const rawRole = route.query.role
  const requested = typeof rawRole === 'string' && rolesFor(kind).includes(rawRole as MembershipRole) ? (rawRole as MembershipRole) : null
  const fallbackRole: MembershipRole = kind === 'SUPPLIER' ? 'CATALOG_MANAGER' : demoInvitationPreview.role
  return {
    ...demoInvitationPreview,
    organizationType: kind,
    organizationName: kind === 'SUPPLIER' ? 'Поставщик A' : demoInvitationPreview.organizationName,
    role: requested ?? fallbackRole,
  }
})

const rights = computed(() => roleRights(invitation.value.organizationType, invitation.value.role))
const baseRight = computed(() => (invitation.value.organizationType === 'CAFE' ? 'viewCafe' : 'viewSupplier'))

const details = computed(() => [
  { term: t('auth.invite.organization'), value: invitation.value.organizationName, hint: t(`auth.invite.type.${invitation.value.organizationType}`) },
  { term: t('auth.invite.role'), value: t(`org.roles.${invitation.value.role}`), hint: t(`org.roleSummary.${invitation.value.organizationType}.${invitation.value.role}`) },
  { term: t('auth.invite.invitedBy'), value: invitation.value.invitedBy },
  { term: t('auth.invite.expires'), value: formatDate(invitation.value.expiresAt) },
])

const BLOCKED_TITLES: Partial<Record<InviteView, string>> = {
  'expired': 'auth.invite.expiredTitle',
  'used': 'auth.invite.usedTitle',
  'mismatch': 'auth.invite.mismatchTitle',
  'type-mismatch': 'auth.invite.typeMismatchTitle',
}
const blockedTitle = computed(() => {
  const key = BLOCKED_TITLES[view.value]
  return key ? t(key) : null
})

const declineOpen = ref(false)

const accept = async () => {
  toast({ title: t('auth.mock.title'), description: t('auth.mock.notSent'), tone: 'info' })
  await navigateTo(homePathFor(invitation.value.organizationType))
}

const decline = async () => {
  declineOpen.value = false
  toast({ title: t('auth.mock.title'), description: t('auth.invite.declinedMock'), tone: 'info' })
  await navigateTo(homePathFor(session.kind.value))
}
</script>

<template>
  <div>
    <h1
      v-if="blockedTitle"
      class="sr-only"
    >
      {{ blockedTitle }}
    </h1>

    <!-- Cannot be accepted -->
    <template v-if="view === 'expired'">
      <OCard padding="lg">
        <OEmptyState
          icon="clock"
          :title="t('auth.invite.expiredTitle')"
          :description="t('auth.invite.expiredBody')"
        >
          <template #actions>
            <OButton
              to="/"
              variant="secondary"
            >
              {{ t('auth.invite.toHome') }}
            </OButton>
          </template>
        </OEmptyState>
      </OCard>
    </template>

    <template v-else-if="view === 'used'">
      <OCard padding="lg">
        <OEmptyState
          icon="checkcircle"
          :title="t('auth.invite.usedTitle')"
          :description="t('auth.invite.usedBody')"
        >
          <template #actions>
            <OButton :to="homePathFor(session.kind.value)">
              {{ t('auth.invite.toCabinet') }}
            </OButton>
          </template>
        </OEmptyState>
      </OCard>
    </template>

    <template v-else-if="view === 'mismatch'">
      <OCard padding="lg">
        <OEmptyState
          icon="lock"
          :title="t('auth.invite.mismatchTitle')"
          :description="t('auth.invite.mismatchBody', { email: session.me.value.email })"
        >
          <template #actions>
            <OButton to="/auth/login">
              {{ t('auth.invite.switchAccount') }}
            </OButton>
          </template>
        </OEmptyState>
      </OCard>
    </template>

    <template v-else-if="view === 'type-mismatch'">
      <OCard padding="lg">
        <OEmptyState
          icon="shield"
          :title="t('auth.invite.typeMismatchTitle')"
          :description="t('auth.invite.typeMismatchBody')"
        >
          <template #actions>
            <OButton to="/auth/register">
              {{ t('auth.invite.createOther') }}
            </OButton>
          </template>
        </OEmptyState>
      </OCard>
    </template>

    <!-- Can be accepted (signed in) or needs sign-in first (guest) -->
    <template v-else>
      <OPageHeader
        :eyebrow="t('auth.invite.eyebrow')"
        :title="t('auth.invite.title', { org: invitation.organizationName })"
        :description="t('auth.invite.description', { name: invitation.invitedBy })"
      />
      <div class="flex flex-col gap-6">
        <OCard>
          <ODescriptionList
            :items="details"
            layout="stacked"
          />
        </OCard>

        <section
          aria-labelledby="invite-rights"
          class="flex flex-col gap-3"
        >
          <h2
            id="invite-rights"
            class="text-sm font-semibold text-ink"
          >
            {{ t('auth.invite.rightsTitle') }}
          </h2>
          <ul class="grid gap-2 text-sm">
            <li class="flex items-start gap-2 text-ink">
              <OIcon
                name="check"
                :size="16"
                class="mt-0.5 shrink-0 text-success"
              />
              <span>{{ t(`org.rights.${baseRight}`) }}</span>
            </li>
            <li
              v-for="key in rights.can"
              :key="key"
              class="flex items-start gap-2 text-ink"
            >
              <OIcon
                name="check"
                :size="16"
                class="mt-0.5 shrink-0 text-success"
              />
              <span>{{ t(`org.rights.${key}`) }}</span>
            </li>
            <li
              v-for="key in rights.cannot"
              :key="key"
              class="flex items-start gap-2 text-muted"
            >
              <OIcon
                name="x"
                :size="16"
                class="mt-0.5 shrink-0"
              />
              <span>{{ t(`org.rights.${key}`) }}<span class="sr-only"> — {{ t('auth.invite.notAllowed') }}</span></span>
            </li>
          </ul>
        </section>

        <p class="text-xs text-muted">
          {{ t('auth.invite.recipientNote') }}
        </p>

        <div
          v-if="view === 'guest'"
          class="flex flex-col gap-3"
        >
          <OButton
            to="/auth/login"
            block
            size="lg"
          >
            {{ t('auth.invite.signIn') }}
          </OButton>
          <OButton
            to="/auth/register"
            variant="secondary"
            block
          >
            {{ t('auth.invite.register') }}
          </OButton>
        </div>
        <div
          v-else
          class="flex flex-col gap-3"
        >
          <p class="text-xs text-muted">
            {{ t('auth.invite.signedInAs', { name: session.me.value.displayName, email: session.me.value.email }) }}
          </p>
          <OButton
            block
            size="lg"
            @click="accept"
          >
            {{ t('auth.invite.accept') }}
          </OButton>
          <OButton
            variant="secondary"
            block
            @click="declineOpen = true"
          >
            {{ t('auth.invite.decline') }}
          </OButton>
        </div>
      </div>
    </template>

    <ODialog
      v-model:open="declineOpen"
      size="sm"
      :title="t('auth.invite.declineTitle')"
      :description="t('auth.invite.declineBody', { org: invitation.organizationName })"
    >
      <template #footer>
        <OButton
          variant="secondary"
          @click="declineOpen = false"
        >
          {{ t('auth.invite.declineKeep') }}
        </OButton>
        <OButton
          variant="danger"
          @click="decline"
        >
          {{ t('auth.invite.declineConfirm') }}
        </OButton>
      </template>
    </ODialog>
  </div>
</template>
