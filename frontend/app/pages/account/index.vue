<script setup lang="ts">
import { useForm } from '@tanstack/vue-form'
import { z } from 'zod'
import { demoIdentities, useDemoProviders, type DemoIdentity, type SignInMethod } from '~/mocks/org'
import { useDemoSession } from '~/mocks/session'
import { useDemoViewState } from '~/mocks/state'
import type { IconName } from '~/utils/icons'

/**
 * F-AUTH-10, F-AUTH-13 · D-06, D-17. Profile of the person (not of the organization): name, interface language,
 * e-mail with confirmation status, phone, sign-in methods (link / unlink, never the last one) and account deletion.
 * Preview: `?state=loading|error`, `?state=unverified` (e-mail not confirmed), `?state=single` (only one sign-in method).
 * Deletion by a sole owner of an organization with other members is refused (SOLE_OWNER) — shown for owner roles.
 */
const { t, locale } = useI18n()
const { switchTo } = useLocaleSwitch()
useHead({ title: () => t('account.meta') })

const route = useRoute()
const { toast } = useToast()
const session = useDemoSession()
const providers = useDemoProviders()
const validation = useIdentityValidation()
const viewState = useDemoViewState()

/* ------------------------------------------------------------------ profile */

const emailVerified = ref(route.query.state !== 'unverified')
const pendingEmail = ref<string | null>(null)
const phone = ref<string | null>(null)

const mockSent = () => toast({ title: t('account.mock.title'), description: t('account.mock.notSent'), tone: 'info' })

const profileSchema = z.object({
  displayName: validation.displayName(),
  locale: z.enum(['ru', 'kk']),
})
const profileForm = useForm({
  defaultValues: { displayName: session.me.value.displayName, locale: (locale.value === 'kk' ? 'kk' : 'ru') as string },
  validators: { onBlur: profileSchema, onSubmit: profileSchema },
  canSubmitWhenInvalid: true,
  onSubmit: async ({ value }) => {
    const next = value.locale === 'kk' ? 'kk' : 'ru'
    if (next !== locale.value) {
      // The page reloads in the new language, so no toast.
      await switchTo(next)
      return
    }
    toast({ title: t('account.profile.saved'), description: t('account.mock.notSent'), tone: 'info' })
  },
})
const localeOptions = [
  { value: 'ru', label: 'Русский' },
  { value: 'kk', label: 'Қазақша' },
]

/* ------------------------------------------------------------------ e-mail change */

const emailOpen = ref(false)
const emailSchema = z.object({
  newEmail: validation.email(),
  currentPassword: z.string().min(1, t('auth.errors.passwordRequired')),
})
const emailForm = useForm({
  defaultValues: { newEmail: '', currentPassword: '' },
  validators: { onBlur: emailSchema, onSubmit: emailSchema },
  canSubmitWhenInvalid: true,
  onSubmit: ({ value }) => {
    mockSent()
    pendingEmail.value = value.newEmail.trim()
    emailOpen.value = false
  },
})
watch(emailOpen, (isOpen) => {
  if (!isOpen) {
    emailForm.reset()
  }
})
const resendConfirmation = () => {
  mockSent()
  toast({ title: t('account.contacts.confirmSent'), tone: 'success' })
}

/* ------------------------------------------------------------------ phone attach */

const phoneOpen = ref(false)
const phoneStep = ref<'number' | 'code'>('number')
const phoneDraft = ref('')
const phoneSchema = z.object({ phone: validation.phone() })
const phoneForm = useForm({
  defaultValues: { phone: '+7 ' },
  validators: { onBlur: phoneSchema, onSubmit: phoneSchema },
  canSubmitWhenInvalid: true,
  onSubmit: ({ value }) => {
    phoneDraft.value = value.phone.trim()
    phoneStep.value = 'code'
  },
})
const codeSchema = z.object({ code: validation.code() })
const codeForm = useForm({
  defaultValues: { code: '' },
  validators: { onBlur: codeSchema, onSubmit: codeSchema },
  canSubmitWhenInvalid: true,
  onSubmit: ({ value }) => {
    if (value.code !== '123456') {
      applyServerErrors(codeForm, {
        status: 400,
        code: 'CODE_INVALID',
        errors: [{ field: 'code', message: t('auth.phone.codeInvalid', { n: 2 }) }],
      })
      return
    }
    mockSent()
    phone.value = phoneDraft.value
    phoneOpen.value = false
    // Phone becomes a sign-in method once attached.
    identities.value = identities.value.map(item => item.method === 'PHONE'
      ? { ...item, label: phoneDraft.value, linkedAt: '2026-11-03T12:00:00Z' }
      : item)
  },
})
watch(phoneOpen, (isOpen) => {
  if (!isOpen) {
    phoneStep.value = 'number'
    phoneForm.reset()
    codeForm.reset()
  }
})

/* ------------------------------------------------------------------ sign-in methods */

const identities = ref<DemoIdentity[]>(demoIdentities.map(item => ({ ...item })))
if (route.query.state === 'single') {
  identities.value = identities.value.map(item => item.method === 'GOOGLE' ? { ...item, label: null, linkedAt: null } : item)
}

const methodIcons: Record<SignInMethod, IconName> = {
  PASSWORD: 'lock',
  PHONE: 'phone',
  GOOGLE: 'user',
  TELEGRAM: 'link',
  APPLE: 'shield',
}
const visibleIdentities = computed(() => identities.value.filter((item) => {
  if (item.method === 'APPLE') {
    return providers.value.apple || item.linkedAt !== null
  }
  if (item.method === 'TELEGRAM') {
    return providers.value.telegram.enabled || item.linkedAt !== null
  }
  return true
}))
const linkedCount = computed(() => identities.value.filter(item => item.linkedAt !== null).length)
const isLastMethod = computed(() => linkedCount.value <= 1)

const link = async (method: SignInMethod) => {
  if (method === 'PHONE') {
    phoneOpen.value = true
    return
  }
  if (method === 'PASSWORD') {
    await navigateTo('/account/security')
    return
  }
  // A real page sends the browser to /api/auth/oauth/{provider}/authorize?mode=link.
  await navigateTo('/auth/callback?status=linked')
}

const unlinkTarget = ref<DemoIdentity | null>(null)
const unlinkOpen = computed({
  get: () => unlinkTarget.value !== null,
  set: (value) => {
    if (!value) {
      unlinkTarget.value = null
    }
  },
})
const confirmUnlink = () => {
  const target = unlinkTarget.value
  if (!target) {
    return
  }
  mockSent()
  identities.value = identities.value.map(item => item.method === target.method ? { ...item, label: null, linkedAt: null } : item)
  unlinkTarget.value = null
}

/* ------------------------------------------------------------------ anonymous statistics (D-40) */

const { enabled: analyticsEnabled, setEnabled: setAnalyticsEnabled } = useAnalyticsPreference()

/* ------------------------------------------------------------------ delete account */

const CONFIRM_WORD = 'УДАЛИТЬ'
const deleteOpen = ref(false)
const confirmation = ref('')
// An owner who is the only owner of an organization with other members cannot leave (SOLE_OWNER).
const soleOwner = computed(() => session.role.value.endsWith('_OWNER'))
const canDelete = computed(() => confirmation.value === CONFIRM_WORD && !soleOwner.value)
watch(deleteOpen, (isOpen) => {
  if (!isOpen) {
    confirmation.value = ''
  }
})
const deleteAccount = async () => {
  if (!canDelete.value) {
    return
  }
  mockSent()
  deleteOpen.value = false
  await navigateTo('/auth/login')
}
</script>

<template>
  <div>
    <OPageHeader
      :title="t('account.title')"
      :description="t('account.description')"
    >
      <template #actions>
        <OButton
          to="/account/security"
          variant="secondary"
          icon-left="lock"
        >
          {{ t('account.toSecurity') }}
        </OButton>
      </template>
    </OPageHeader>

    <OAlert
      v-if="viewState === 'error'"
      tone="error"
      :title="t('account.error.title')"
    >
      {{ t('account.error.body') }}
      <template #actions>
        <OButton
          size="sm"
          variant="secondary"
          icon-left="refresh"
          to="/account"
        >
          {{ t('account.error.retry') }}
        </OButton>
      </template>
    </OAlert>

    <div
      v-else-if="viewState === 'loading'"
      class="grid max-w-3xl gap-6"
      aria-busy="true"
    >
      <OSpinner
        class="self-start"
        :label="t('account.loading')"
      />
      <OSkeleton
        v-for="n in 3"
        :key="n"
        shape="block"
        height="9rem"
      />
    </div>

    <div
      v-else
      class="grid max-w-3xl gap-6"
    >
      <!-- Profile -->
      <OCard
        as="section"
        aria-labelledby="account-profile"
        padding="lg"
      >
        <h2
          id="account-profile"
          class="font-display text-lg font-semibold text-ink"
        >
          {{ t('account.profile.title') }}
        </h2>
        <OForm :form="profileForm">
          <OFormInput
            name="displayName"
            :label="t('account.profile.displayName')"
            :hint="t('account.profile.displayNameHint')"
            autocomplete="name"
            required
          />
          <OFormSelect
            name="locale"
            :label="t('account.profile.locale')"
            :hint="t('account.profile.localeHint')"
            :options="localeOptions"
          />
          <OFormSubmit class="self-start">
            {{ t('account.profile.save') }}
          </OFormSubmit>
        </OForm>
      </OCard>

      <!-- E-mail and phone -->
      <OCard
        as="section"
        aria-labelledby="account-contacts"
        padding="lg"
      >
        <h2
          id="account-contacts"
          class="font-display text-lg font-semibold text-ink"
        >
          {{ t('account.contacts.title') }}
        </h2>
        <ul class="divide-y divide-line">
          <li class="flex flex-wrap items-center gap-x-4 gap-y-2 py-4 first:pt-0">
            <span class="grid size-10 shrink-0 place-items-center rounded-control bg-mint text-action">
              <OIcon
                name="mail"
                :size="20"
              />
            </span>
            <div class="min-w-0 flex-1 basis-48">
              <p class="text-xs text-muted">
                {{ t('account.contacts.email') }}
              </p>
              <p class="truncate text-sm font-medium text-ink">
                {{ session.me.value.email }}
              </p>
              <p
                v-if="pendingEmail"
                class="mt-1 text-xs text-muted"
              >
                {{ t('account.contacts.pendingEmail', { email: pendingEmail }) }}
              </p>
            </div>
            <OBadge
              :tone="emailVerified ? 'success' : 'warn'"
              :icon="emailVerified ? 'checkcircle' : 'question'"
            >
              {{ emailVerified ? t('account.contacts.verified') : t('account.contacts.unverified') }}
            </OBadge>
            <div class="flex flex-wrap gap-2">
              <OButton
                v-if="!emailVerified"
                variant="ghost"
                size="sm"
                @click="resendConfirmation"
              >
                {{ t('account.contacts.resend') }}
              </OButton>
              <OButton
                variant="secondary"
                size="sm"
                @click="emailOpen = true"
              >
                {{ t('account.contacts.change') }}
              </OButton>
            </div>
          </li>
          <li class="flex flex-wrap items-center gap-x-4 gap-y-2 py-4 last:pb-0">
            <span class="grid size-10 shrink-0 place-items-center rounded-control bg-mint text-action">
              <OIcon
                name="phone"
                :size="20"
              />
            </span>
            <div class="min-w-0 flex-1 basis-48">
              <p class="text-xs text-muted">
                {{ t('account.contacts.phone') }}
              </p>
              <p
                v-if="phone"
                class="truncate text-sm font-medium text-ink"
              >
                {{ phone }}
              </p>
              <p
                v-else
                class="text-sm text-muted italic"
              >
                {{ t('account.contacts.phoneNone') }}
              </p>
            </div>
            <OBadge
              v-if="phone"
              tone="success"
              icon="checkcircle"
            >
              {{ t('account.contacts.phoneVerified') }}
            </OBadge>
            <OButton
              variant="secondary"
              size="sm"
              @click="phoneOpen = true"
            >
              {{ phone ? t('account.contacts.change') : t('account.contacts.attach') }}
            </OButton>
          </li>
        </ul>
      </OCard>

      <!-- Sign-in methods -->
      <OCard
        as="section"
        aria-labelledby="account-methods"
        padding="lg"
      >
        <div>
          <h2
            id="account-methods"
            class="font-display text-lg font-semibold text-ink"
          >
            {{ t('account.methods.title') }}
          </h2>
          <p class="mt-1 text-sm text-muted">
            {{ t('account.methods.description') }}
          </p>
        </div>
        <ul class="divide-y divide-line">
          <li
            v-for="item in visibleIdentities"
            :key="item.method"
            class="flex flex-wrap items-center gap-x-4 gap-y-2 py-4 first:pt-0 last:pb-0"
          >
            <span class="grid size-10 shrink-0 place-items-center rounded-control bg-mint text-action">
              <OIcon
                :name="methodIcons[item.method]"
                :size="20"
              />
            </span>
            <div class="min-w-0 flex-1 basis-48">
              <p class="text-sm font-medium text-ink">
                {{ t(`account.methods.names.${item.method}`) }}
              </p>
              <p
                v-if="item.linkedAt"
                class="truncate text-xs text-muted"
              >
                {{ item.label }} · {{ t('account.methods.linkedAt', { date: formatDate(item.linkedAt) }) }}
              </p>
              <p
                v-else
                class="text-xs text-muted"
              >
                {{ t('account.methods.notLinked') }}
              </p>
            </div>
            <template v-if="item.linkedAt">
              <OButton
                variant="danger"
                size="sm"
                :disabled="isLastMethod"
                @click="unlinkTarget = item"
              >
                {{ t('account.methods.unlink') }}
              </OButton>
            </template>
            <OButton
              v-else
              variant="secondary"
              size="sm"
              @click="link(item.method)"
            >
              {{ item.method === 'PASSWORD' ? t('account.methods.setPassword') : t('account.methods.link') }}
            </OButton>
          </li>
        </ul>
        <OAlert
          v-if="isLastMethod"
          tone="info"
          :title="t('account.methods.lastTitle')"
        >
          {{ t('account.methods.lastBody') }}
        </OAlert>
      </OCard>

      <!-- Anonymous product statistics (D-40) -->
      <OCard
        as="section"
        aria-labelledby="account-analytics"
        padding="lg"
      >
        <h2
          id="account-analytics"
          class="font-display text-lg font-semibold text-ink"
        >
          {{ t('account.analytics.title') }}
        </h2>
        <OSwitch
          :model-value="analyticsEnabled"
          :label="t('account.analytics.switchLabel')"
          :description="t('account.analytics.description')"
          data-test="analytics-switch"
          @update:model-value="setAnalyticsEnabled"
        />
        <p class="text-xs text-muted">
          {{ t('account.analytics.deviceNote') }} {{ t('account.analytics.activityNote') }}
        </p>
      </OCard>

      <!-- Danger zone -->
      <section
        aria-labelledby="account-danger"
        class="flex flex-col gap-3 rounded-component border border-error/40 bg-error-bg p-5 @3xl:p-8"
      >
        <h2
          id="account-danger"
          class="font-display text-lg font-semibold text-error"
        >
          {{ t('account.danger.title') }}
        </h2>
        <p class="text-sm text-ink">
          {{ t('account.danger.description') }}
        </p>
        <OButton
          variant="danger"
          icon-left="trash"
          class="self-start border-error/40"
          @click="deleteOpen = true"
        >
          {{ t('account.danger.delete') }}
        </OButton>
      </section>
    </div>

    <!-- E-mail change -->
    <ODialog
      v-model:open="emailOpen"
      :title="t('account.emailDialog.title')"
      :description="t('account.emailDialog.description')"
    >
      <OForm :form="emailForm">
        <OFormInput
          name="newEmail"
          type="email"
          :label="t('account.emailDialog.newEmail')"
          autocomplete="email"
          inputmode="email"
          autocapitalize="none"
          spellcheck="false"
          required
        />
        <OFormInput
          name="currentPassword"
          type="password"
          :label="t('account.emailDialog.currentPassword')"
          :hint="t('account.emailDialog.passwordHint')"
          autocomplete="current-password"
          required
        />
        <div class="flex flex-col-reverse gap-2 sm:flex-row sm:justify-end">
          <OButton
            variant="secondary"
            @click="emailOpen = false"
          >
            {{ t('account.cancel') }}
          </OButton>
          <OFormSubmit>{{ t('account.emailDialog.submit') }}</OFormSubmit>
        </div>
      </OForm>
    </ODialog>

    <!-- Phone attach -->
    <ODialog
      v-model:open="phoneOpen"
      :title="t('account.phoneDialog.title')"
      :description="phoneStep === 'number' ? t('account.phoneDialog.numberDescription') : t('account.phoneDialog.codeDescription', { phone: phoneDraft })"
    >
      <OForm
        v-if="phoneStep === 'number'"
        :form="phoneForm"
      >
        <OFormInput
          name="phone"
          type="tel"
          :label="t('auth.common.phone')"
          :hint="t('auth.common.phoneHint')"
          placeholder="+7 700 000 00 00"
          autocomplete="tel"
          inputmode="tel"
          required
        />
        <div class="flex flex-col-reverse gap-2 sm:flex-row sm:justify-end">
          <OButton
            variant="secondary"
            @click="phoneOpen = false"
          >
            {{ t('account.cancel') }}
          </OButton>
          <OFormSubmit>{{ t('account.phoneDialog.getCode') }}</OFormSubmit>
        </div>
      </OForm>
      <OForm
        v-else
        :form="codeForm"
      >
        <OFormInput
          name="code"
          :label="t('auth.phone.codeLabel')"
          :hint="t('auth.phone.codeHint')"
          placeholder="000000"
          autocomplete="one-time-code"
          inputmode="numeric"
          :maxlength="6"
          required
        />
        <div class="flex flex-col-reverse gap-2 sm:flex-row sm:justify-end">
          <OButton
            variant="secondary"
            @click="phoneStep = 'number'"
          >
            {{ t('account.phoneDialog.changeNumber') }}
          </OButton>
          <OFormSubmit>{{ t('account.phoneDialog.submit') }}</OFormSubmit>
        </div>
      </OForm>
    </ODialog>

    <!-- Unlink -->
    <ODialog
      v-model:open="unlinkOpen"
      size="sm"
      :title="t('account.unlinkDialog.title', { method: unlinkTarget ? t(`account.methods.names.${unlinkTarget.method}`) : '' })"
      :description="t('account.unlinkDialog.description')"
    >
      <div class="flex flex-col-reverse gap-2 sm:flex-row sm:justify-end">
        <OButton
          variant="secondary"
          @click="unlinkOpen = false"
        >
          {{ t('account.cancel') }}
        </OButton>
        <OButton
          variant="danger"
          @click="confirmUnlink"
        >
          {{ t('account.unlinkDialog.confirm') }}
        </OButton>
      </div>
    </ODialog>

    <!-- Delete account -->
    <ODialog
      v-model:open="deleteOpen"
      :title="t('account.deleteDialog.title')"
      :description="t('account.deleteDialog.description')"
    >
      <div class="flex flex-col gap-4">
        <OAlert
          v-if="soleOwner"
          tone="warn"
          :title="t('account.deleteDialog.soleOwnerTitle')"
        >
          {{ t('account.deleteDialog.soleOwnerBody', { org: session.organization.value.name }) }}
          <template #actions>
            <OButton
              to="/org/members"
              size="sm"
              variant="secondary"
              @click="deleteOpen = false"
            >
              {{ t('account.deleteDialog.toMembers') }}
            </OButton>
          </template>
        </OAlert>
        <OInput
          v-model="confirmation"
          :label="t('account.deleteDialog.confirmLabel', { word: CONFIRM_WORD })"
          :disabled="soleOwner"
          autocomplete="off"
          autocapitalize="characters"
          spellcheck="false"
        />
        <div class="flex flex-col-reverse gap-2 sm:flex-row sm:justify-end">
          <OButton
            variant="secondary"
            @click="deleteOpen = false"
          >
            {{ t('account.cancel') }}
          </OButton>
          <OButton
            variant="danger"
            :disabled="!canDelete"
            @click="deleteAccount"
          >
            {{ t('account.deleteDialog.confirm') }}
          </OButton>
        </div>
      </div>
    </ODialog>
  </div>
</template>
