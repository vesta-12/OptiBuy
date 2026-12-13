<script setup lang="ts">
import { useForm } from '@tanstack/vue-form'
import { z } from 'zod'
import { useDemoRole } from '~/mocks/session'
import { toApiError } from '~/utils/api-client'
import { parseAppMode } from '~/utils/app-mode'
import { homePathFor, safeRedirect } from '~/utils/session'

/**
 * F-AUTH-03 · C-01. One short form (e-mail + password) on the real API (`POST /api/auth/login`).
 * Wrong credentials always get the same message (INVALID_CREDENTIALS): the screen never says whether
 * the e-mail exists. Phone, Telegram and Google sign-in are deferred (D-27), so no such buttons here.
 */
definePageMeta({ layout: 'auth' })

const { t } = useI18n()
useHead({ title: () => t('auth.login.meta') })

const route = useRoute()
const session = useSession()
const branches = useBranches()
const demo = useDemoRole()
const { handle } = useErrorHandling()
const config = useRuntimeConfig()
// D-42: the admin build has its own heading and no application link; the public build refuses staff accounts.
const appMode = parseAppMode(config.public.appMode)
const isAdminSide = appMode === 'admin'
const adminUrl = String(config.public.adminUrl || '')
const validation = useIdentityValidation()

type LoginProblem = 'invalid' | 'rate' | 'blocked' | 'staff' | null
const problem = ref<LoginProblem>(null)
const showPassword = ref(false)

const schema = z.object({
  email: validation.email(),
  password: z.string().min(1, t('auth.errors.passwordRequired')),
})

const form = useForm({
  defaultValues: { email: '', password: '' },
  validators: { onBlur: schema, onSubmit: schema },
  // The button stays active: pressing it is how the user sees every remaining error.
  canSubmitWhenInvalid: true,
  onSubmit: async ({ value }) => {
    problem.value = null
    try {
      demo.set(null)
      const me = await session.login(value.email.trim(), value.password)
      if (appMode === 'public' && me.staffRole) {
        // Staff sign in on the admin address: tell them where, and end the session made here.
        await session.logout().catch(() => undefined)
        problem.value = 'staff'
        return
      }
      const kind = me.memberships.length ? session.kind.value : me.staffRole ? 'STAFF' : null
      if (kind === 'CAFE') {
        await branches.load(true).catch(() => undefined)
      }
      const home = !kind || (kind === 'CAFE' && branches.active.value.length === 0)
        ? '/onboarding'
        : safeRedirect(route.query.redirect, homePathFor(kind))
      await navigateTo(home, { replace: true })
    }
    catch (error) {
      const failure = toApiError(error)
      if (failure.code === 'INVALID_CREDENTIALS') {
        problem.value = 'invalid'
      }
      else if (failure.code === 'ACCOUNT_BLOCKED') {
        problem.value = 'blocked'
      }
      else if (failure.code === 'RATE_LIMITED') {
        problem.value = 'rate'
      }
      else {
        handle(failure, { title: t('auth.login.failed') })
      }
    }
  },
})
</script>

<template>
  <div>
    <OPageHeader
      :title="isAdminSide ? t('auth.login.adminTitle') : t('auth.login.title')"
      :description="isAdminSide ? t('auth.login.adminDescription') : t('auth.login.description')"
    />

    <div class="flex flex-col gap-6">
      <OAlert
        v-if="problem === 'invalid'"
        tone="error"
        :title="t('auth.login.invalid.title')"
      >
        {{ t('auth.login.invalid.body') }}
      </OAlert>
      <OAlert
        v-else-if="problem === 'blocked'"
        tone="error"
        :title="t('auth.login.blocked.title')"
      >
        {{ t('auth.login.blocked.body') }}
      </OAlert>
      <OAlert
        v-else-if="problem === 'staff'"
        tone="warn"
        :title="t('auth.login.staff.title')"
      >
        {{ t('auth.login.staff.body') }}
        <template
          v-if="adminUrl"
          #actions
        >
          <OButton
            size="sm"
            variant="secondary"
            :href="adminUrl"
          >
            {{ t('auth.login.staff.open') }}
          </OButton>
        </template>
      </OAlert>
      <OAlert
        v-else-if="problem === 'rate'"
        tone="warn"
        :title="t('auth.login.rate.title')"
      >
        {{ t('auth.login.rate.body') }}
      </OAlert>

      <OForm :form="form">
        <OFormInput
          name="email"
          type="email"
          :label="t('auth.common.email')"
          autocomplete="email"
          inputmode="email"
          autocapitalize="none"
          spellcheck="false"
        />
        <OFormField
          v-slot="field"
          name="password"
          :label="t('auth.common.password')"
        >
          <OInput
            :id="field.id"
            :model-value="(field.value as string)"
            :type="showPassword ? 'text' : 'password'"
            autocomplete="current-password"
            :described-by="field.describedBy"
            :invalid="field.invalid"
            @update:model-value="field.setValue"
            @blur="field.onBlur"
          />
        </OFormField>
        <OButton
          variant="ghost"
          size="sm"
          icon-left="eye"
          :aria-pressed="showPassword"
          class="-mt-1 -ml-3 self-start"
          @click="showPassword = !showPassword"
        >
          {{ showPassword ? t('auth.common.hidePassword') : t('auth.common.showPassword') }}
        </OButton>
        <OFormSubmit
          block
          size="lg"
        >
          {{ t('auth.login.submit') }}
        </OFormSubmit>
      </OForm>

      <p
        v-if="!isAdminSide"
        class="text-center text-sm text-muted"
      >
        {{ t('auth.login.noAccount') }}
        <a
          href="/#apply"
          class="font-semibold text-action hover:underline"
        >
          {{ t('auth.login.createAccount') }}
        </a>
      </p>
    </div>
  </div>
</template>
