<script setup lang="ts">
import { useForm } from '@tanstack/vue-form'
import { z } from 'zod'
import { demoSessions, type DemoSession } from '~/mocks/org'
import { useDemoViewState } from '~/mocks/state'

/**
 * F-AUTH-10, F-AUTH-11, F-AUTH-12 · D-06. Password and active sessions.
 * Changing the password ends every other session (docs/api/01-identity.md → POST /api/auth/me/password).
 * A person who signs in only by phone or Google has no current password: the form then sets the first one.
 * Preview: `?state=loading|error|empty` (empty = only this device), `?state=no-password`.
 */
const { t } = useI18n()
useHead({ title: () => t('account.security.meta') })

const route = useRoute()
const { toast } = useToast()
const validation = useIdentityValidation()
const viewState = useDemoViewState()

const hasPassword = route.query.state !== 'no-password'
const showPassword = ref(false)
const mockSent = () => toast({ title: t('account.mock.title'), description: t('account.mock.notSent'), tone: 'info' })

/* ------------------------------------------------------------------ password */

const passwordSchema = z.object({
  currentPassword: hasPassword ? z.string().min(1, t('auth.errors.passwordRequired')) : z.string(),
  newPassword: validation.newPassword(),
  confirm: z.string().min(1, t('auth.errors.confirmRequired')),
}).refine(value => value.newPassword === value.confirm, {
  path: ['confirm'],
  message: t('auth.errors.passwordMismatch'),
})
const passwordForm = useForm({
  defaultValues: { currentPassword: '', newPassword: '', confirm: '' },
  validators: { onBlur: passwordSchema, onSubmit: passwordSchema },
  canSubmitWhenInvalid: true,
  onSubmit: () => {
    mockSent()
    toast({ title: t('account.security.passwordChanged'), description: t('account.security.passwordChangedBody'), tone: 'success' })
    passwordForm.reset()
    // Other devices are signed out together with the password change.
    sessions.value = sessions.value.filter(item => item.current)
  },
})

/* ------------------------------------------------------------------ sessions */

const sessions = ref<DemoSession[]>(
  route.query.state === 'empty' ? demoSessions.filter(item => item.current) : demoSessions.map(item => ({ ...item })),
)
const others = computed(() => sessions.value.filter(item => !item.current))
const endAllOpen = ref(false)

const endOne = (target: DemoSession) => {
  mockSent()
  sessions.value = sessions.value.filter(item => item.id !== target.id)
  toast({ title: t('account.security.ended', { device: target.device }), tone: 'success' })
}
const endAll = () => {
  mockSent()
  sessions.value = sessions.value.filter(item => item.current)
  endAllOpen.value = false
  toast({ title: t('account.security.endedAll'), tone: 'success' })
}

const deviceIcon = (device: string) => (/iphone|android|ipad/i.test(device) ? 'mobile' : 'monitor')
</script>

<template>
  <div>
    <OPageHeader
      :back="{ to: '/account', label: t('account.security.back') }"
      :title="t('account.security.title')"
      :description="t('account.security.description')"
    />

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
          to="/account/security"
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
        shape="block"
        height="14rem"
      />
      <OSkeleton
        shape="block"
        height="12rem"
      />
    </div>

    <div
      v-else
      class="grid max-w-3xl gap-6"
    >
      <!-- Password -->
      <OCard
        as="section"
        aria-labelledby="security-password"
        padding="lg"
      >
        <div>
          <h2
            id="security-password"
            class="font-display text-lg font-semibold text-ink"
          >
            {{ hasPassword ? t('account.security.passwordTitle') : t('account.security.passwordSetTitle') }}
          </h2>
          <p class="mt-1 text-sm text-muted">
            {{ hasPassword ? t('account.security.passwordDescription') : t('account.security.passwordSetDescription') }}
          </p>
        </div>
        <OForm :form="passwordForm">
          <OFormField
            v-if="hasPassword"
            v-slot="field"
            name="currentPassword"
            :label="t('account.security.currentPassword')"
            required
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
          <OFormField
            v-slot="field"
            name="newPassword"
            :label="t('auth.reset.newPassword')"
            :hint="t('auth.common.passwordRules')"
            required
          >
            <OInput
              :id="field.id"
              :model-value="(field.value as string)"
              :type="showPassword ? 'text' : 'password'"
              autocomplete="new-password"
              :described-by="field.describedBy"
              :invalid="field.invalid"
              @update:model-value="field.setValue"
              @blur="field.onBlur"
            />
          </OFormField>
          <OFormField
            v-slot="field"
            name="confirm"
            :label="t('auth.reset.confirm')"
            required
          >
            <OInput
              :id="field.id"
              :model-value="(field.value as string)"
              :type="showPassword ? 'text' : 'password'"
              autocomplete="new-password"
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
            class="-mt-2 -ml-3 self-start"
            @click="showPassword = !showPassword"
          >
            {{ showPassword ? t('auth.common.hidePassword') : t('auth.common.showPassword') }}
          </OButton>
          <OFormSubmit class="self-start">
            {{ hasPassword ? t('account.security.passwordSubmit') : t('account.security.passwordSetSubmit') }}
          </OFormSubmit>
        </OForm>
        <p class="text-xs text-muted">
          {{ t('account.security.passwordNote') }}
        </p>
      </OCard>

      <!-- Sessions -->
      <OCard
        as="section"
        aria-labelledby="security-sessions"
        padding="lg"
      >
        <div class="flex flex-wrap items-start justify-between gap-3">
          <div class="min-w-0">
            <h2
              id="security-sessions"
              class="font-display text-lg font-semibold text-ink"
            >
              {{ t('account.security.sessionsTitle') }}
            </h2>
            <p class="mt-1 text-sm text-muted">
              {{ t('account.security.sessionsDescription') }}
            </p>
          </div>
          <OButton
            variant="secondary"
            size="sm"
            :disabled="others.length === 0"
            @click="endAllOpen = true"
          >
            {{ t('account.security.endAll') }}
          </OButton>
        </div>
        <ul class="divide-y divide-line">
          <li
            v-for="item in sessions"
            :key="item.id"
            class="flex flex-wrap items-center gap-x-4 gap-y-2 py-4 first:pt-0 last:pb-0"
          >
            <span class="grid size-10 shrink-0 place-items-center rounded-control bg-mint text-action">
              <OIcon
                :name="deviceIcon(item.device)"
                :size="20"
              />
            </span>
            <div class="min-w-0 flex-1 basis-48">
              <p class="truncate text-sm font-medium text-ink">
                {{ item.device }}
              </p>
              <p class="text-xs text-muted">
                {{ item.current ? t('account.security.activeNow') : t('account.security.lastSeen', { date: formatDate(item.lastSeenAt) }) }}
              </p>
            </div>
            <OBadge
              v-if="item.current"
              tone="info"
              icon="check"
            >
              {{ t('account.security.thisDevice') }}
            </OBadge>
            <OButton
              v-else
              variant="secondary"
              size="sm"
              :aria-label="t('account.security.endOne', { device: item.device })"
              @click="endOne(item)"
            >
              {{ t('account.security.end') }}
            </OButton>
          </li>
        </ul>
        <p
          v-if="others.length === 0"
          class="text-sm text-muted"
        >
          {{ t('account.security.noOthers') }}
        </p>
      </OCard>
    </div>

    <ODialog
      v-model:open="endAllOpen"
      size="sm"
      :title="t('account.security.endAllTitle')"
      :description="t('account.security.endAllBody', { count: others.length })"
    >
      <div class="flex flex-col-reverse gap-2 sm:flex-row sm:justify-end">
        <OButton
          variant="secondary"
          @click="endAllOpen = false"
        >
          {{ t('account.cancel') }}
        </OButton>
        <OButton
          variant="danger"
          @click="endAll"
        >
          {{ t('account.security.endAllConfirm') }}
        </OButton>
      </div>
    </ODialog>
  </div>
</template>
