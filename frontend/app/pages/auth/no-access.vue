<script setup lang="ts">
import { parseAppMode } from '~/utils/app-mode'

/**
 * D-42. Two cases, by `?reason=`:
 *  - `not-staff` (admin build): the account is not OptiBuy staff → «Нет доступа» with sign-out.
 *  - `staff` (public build): staff sign in on the admin address → the session made here is ended and the address is shown.
 */
definePageMeta({ layout: 'auth' })

const { t } = useI18n()
const route = useRoute()
const session = useSession()
const { handle } = useErrorHandling()
const config = useRuntimeConfig()
const adminUrl = String(config.public.adminUrl || '')
const isAdminSide = parseAppMode(config.public.appMode) === 'admin'
const staffHere = computed(() => route.query.reason === 'staff')
useHead({ title: () => (staffHere.value ? t('auth.noAccess.staffTitle') : t('auth.noAccess.title')) })

const signOut = async () => {
  try {
    await session.logout()
  }
  catch (error) {
    handle(error, { title: t('shell.account.logoutFailed') })
  }
  await navigateTo(isAdminSide ? '/auth/login' : '/welcome', { external: true, replace: true })
}

onMounted(() => {
  if (staffHere.value && session.isAuthenticated.value) {
    session.logout().catch(() => undefined)
  }
})
</script>

<template>
  <div>
    <OCard padding="lg">
      <OEmptyState
        :icon="staffHere ? 'shield' : 'lock'"
        :title="staffHere ? t('auth.noAccess.staffTitle') : t('auth.noAccess.title')"
        :description="staffHere ? t('auth.noAccess.staffBody') : t('auth.noAccess.body')"
      >
        <template #actions>
          <OButton
            v-if="staffHere && adminUrl"
            :href="adminUrl"
          >
            {{ t('auth.noAccess.openAdmin') }}
          </OButton>
          <OButton
            v-if="staffHere"
            variant="secondary"
            href="/auth/login"
          >
            {{ t('auth.noAccess.toLogin') }}
          </OButton>
          <OButton
            v-else
            icon-left="external"
            @click="signOut"
          >
            {{ t('auth.noAccess.signOut') }}
          </OButton>
        </template>
      </OEmptyState>
    </OCard>
  </div>
</template>
