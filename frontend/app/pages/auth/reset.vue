<script setup lang="ts">
import { useForm } from '@tanstack/vue-form'
import { z } from 'zod'

/**
 * F-AUTH-04. The link from the recovery e-mail opens `/auth/reset?token=…`: new password + confirmation,
 * then «Войти». After the change every other session of the account is ended (docs/api/01-identity.md).
 * Preview: `?state=error` (TOKEN_INVALID), `?state=success`.
 */
definePageMeta({ layout: 'auth' })

const { t } = useI18n()
useHead({ title: () => t('auth.reset.meta') })

const route = useRoute()
const { toast } = useToast()
const validation = useIdentityValidation()

type ResetState = 'form' | 'invalid' | 'done'
const view = ref<ResetState>(route.query.state === 'error' ? 'invalid' : route.query.state === 'success' ? 'done' : 'form')
const showPassword = ref(false)

const schema = z.object({
  password: validation.newPassword(),
  confirm: z.string().min(1, t('auth.errors.confirmRequired')),
}).refine(value => value.password === value.confirm, {
  path: ['confirm'],
  message: t('auth.errors.passwordMismatch'),
})

const form = useForm({
  defaultValues: { password: '', confirm: '' },
  validators: { onBlur: schema, onSubmit: schema },
  canSubmitWhenInvalid: true,
  onSubmit: () => {
    toast({ title: t('auth.mock.title'), description: t('auth.mock.notSent'), tone: 'info' })
    view.value = 'done'
  },
})
</script>

<template>
  <div>
    <template v-if="view === 'form'">
      <OPageHeader
        :title="t('auth.reset.title')"
        :description="t('auth.reset.description')"
      />
      <OForm :form="form">
        <OFormField
          v-slot="field"
          name="password"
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
        <OFormSubmit
          block
          size="lg"
        >
          {{ t('auth.reset.submit') }}
        </OFormSubmit>
      </OForm>
    </template>

    <template v-else-if="view === 'invalid'">
      <OPageHeader
        :title="t('auth.reset.invalidTitle')"
        :description="t('auth.reset.invalidDescription')"
      />
      <div class="flex flex-col gap-6">
        <OAlert
          tone="error"
          :title="t('auth.verify.tokenInvalid')"
        >
          {{ t('auth.reset.invalidBody') }}
        </OAlert>
        <OButton
          to="/auth/forgot"
          block
          size="lg"
        >
          {{ t('auth.reset.requestNew') }}
        </OButton>
      </div>
    </template>

    <template v-else>
      <OPageHeader
        :title="t('auth.reset.doneTitle')"
        :description="t('auth.reset.doneDescription')"
      />
      <div class="flex flex-col gap-6">
        <div class="flex items-center gap-4 rounded-component bg-success-bg p-4">
          <span class="grid size-12 shrink-0 place-items-center rounded-control bg-surface text-success">
            <OIcon
              name="checkcircle"
              :size="24"
            />
          </span>
          <p class="min-w-0 text-sm text-ink">
            {{ t('auth.reset.doneHint') }}
          </p>
        </div>
        <OButton
          to="/auth/login"
          block
          size="lg"
        >
          {{ t('auth.verify.signIn') }}
        </OButton>
      </div>
    </template>
  </div>
</template>
