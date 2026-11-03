<script setup lang="ts">
import { homePathFor, useDemoSession } from '~/mocks/session'
import type { IconName } from '~/utils/icons'

/**
 * F-AUTH-05, F-AUTH-07, F-AUTH-08 · D-06. Return point after Google/Apple (the backend redirects here):
 * `?status=signed_in|registration_required|linked|error&code=<ERROR_CODE>&returnTo=<path>`. No tokens in the URL.
 * A real page redirects at once; the mockup shows the state and the button instead.
 * Preview: `?status=error&code=ACCOUNT_EXISTS_LINK_REQUIRED` (also PROVIDER_DISABLED, REGISTRATION_EXPIRED, RATE_LIMITED).
 */
definePageMeta({ layout: 'auth' })

const { t } = useI18n()
useHead({ title: () => t('auth.callback.meta') })

type Status = 'signed_in' | 'registration_required' | 'linked' | 'error'
const STATUSES: Status[] = ['signed_in', 'registration_required', 'linked', 'error']
const KNOWN_CODES = ['ACCOUNT_EXISTS_LINK_REQUIRED', 'PROVIDER_DISABLED', 'REGISTRATION_EXPIRED', 'RATE_LIMITED']

const route = useRoute()
const session = useDemoSession()

const status = computed<Status>(() => {
  const raw = route.query.status
  return typeof raw === 'string' && STATUSES.includes(raw as Status) ? (raw as Status) : 'error'
})
const errorCode = computed(() => {
  const raw = route.query.code
  return typeof raw === 'string' && KNOWN_CODES.includes(raw) ? raw : 'UNKNOWN'
})
const source = computed(() => (typeof route.query.source === 'string' ? route.query.source : 'google'))

// Only a relative path inside the app is accepted; the server discards anything else too.
const returnTo = computed(() => {
  const raw = route.query.returnTo
  return typeof raw === 'string' && raw.startsWith('/') && !raw.startsWith('//') ? raw : null
})

const loading = ref(status.value !== 'error')
onMounted(() => {
  if (loading.value) {
    setTimeout(() => {
      loading.value = false
    }, 1200)
  }
})

type Result = { icon: IconName, tone: 'success' | 'info', title: string, body: string, action: { to: string, label: string } }

const result = computed<Result | null>(() => {
  switch (status.value) {
    case 'signed_in':
      return { icon: 'checkcircle', tone: 'success', title: t('auth.callback.signedIn.title'), body: t('auth.callback.signedIn.body'), action: { to: returnTo.value ?? homePathFor(session.kind.value), label: t('auth.callback.signedIn.action') } }
    case 'registration_required':
      return { icon: 'user', tone: 'info', title: t('auth.callback.registration.title'), body: t('auth.callback.registration.body'), action: { to: `/auth/complete?source=${source.value}`, label: t('auth.callback.registration.action') } }
    case 'linked':
      return { icon: 'link', tone: 'success', title: t('auth.callback.linked.title'), body: t('auth.callback.linked.body'), action: { to: '/account', label: t('auth.callback.linked.action') } }
    default:
      return null
  }
})
</script>

<template>
  <div aria-live="polite">
    <template v-if="loading">
      <OPageHeader
        :title="t('auth.callback.loadingTitle')"
        :description="t('auth.callback.loadingDescription')"
      />
      <div class="flex items-center gap-3 rounded-component bg-mint p-4 text-sm text-ink">
        <OSpinner
          :size="24"
          :label="t('auth.callback.loadingTitle')"
        />
        {{ t('auth.callback.loadingHint') }}
      </div>
    </template>

    <template v-else-if="result">
      <OPageHeader
        :title="result.title"
        :description="result.body"
      />
      <div class="flex flex-col gap-6">
        <div :class="['flex items-center gap-4 rounded-component p-4', result.tone === 'success' ? 'bg-success-bg' : 'bg-mint']">
          <span :class="['grid size-12 shrink-0 place-items-center rounded-control bg-surface', result.tone === 'success' ? 'text-success' : 'text-action']">
            <OIcon
              :name="result.icon"
              :size="24"
            />
          </span>
          <p class="min-w-0 text-sm text-muted">
            {{ t('auth.callback.redirectNote') }}
          </p>
        </div>
        <OButton
          :to="result.action.to"
          block
          size="lg"
        >
          {{ result.action.label }}
        </OButton>
      </div>
    </template>

    <template v-else>
      <OPageHeader
        :title="t('auth.callback.errorTitle')"
        :description="t('auth.callback.errorDescription')"
      />
      <div class="flex flex-col gap-6">
        <OAlert
          tone="error"
          :title="t(`auth.callback.errors.${errorCode}.title`)"
        >
          {{ t(`auth.callback.errors.${errorCode}.body`) }}
        </OAlert>
        <div class="flex flex-col gap-3">
          <OButton
            to="/auth/login"
            block
            size="lg"
          >
            {{ errorCode === 'ACCOUNT_EXISTS_LINK_REQUIRED' ? t('auth.callback.signInOldWay') : t('auth.callback.toLogin') }}
          </OButton>
          <OButton
            v-if="errorCode === 'ACCOUNT_EXISTS_LINK_REQUIRED'"
            to="/auth/forgot"
            variant="ghost"
            block
          >
            {{ t('auth.callback.forgotOldWay') }}
          </OButton>
        </div>
      </div>
    </template>
  </div>
</template>
