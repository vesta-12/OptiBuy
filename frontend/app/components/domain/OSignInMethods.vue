<script setup lang="ts">
import type { AuthProviders, SignInMethodId } from '~/types/auth'

/** C-01: only available methods; agreed order SMS/Telegram → WhatsApp → e-mail.
 * Availability comes from the caller, so the component is reusable with GET /auth/providers.
 * Selecting a method never claims a successful login or sends a message.
 */
const props = defineProps<{ providers: AuthProviders, emailOpen?: boolean }>()
const emit = defineEmits<{ select: [method: SignInMethodId] }>()
const methods = computed(() => [
  { id: 'sms' as const, enabled: props.providers.phone.sms, key: 'withPhone', icon: 'phone' as const },
  { id: 'telegram' as const, enabled: props.providers.telegram.enabled, key: 'withTelegram', icon: 'telegram' as const },
  { id: 'whatsapp' as const, enabled: props.providers.phone.whatsapp, key: 'withWhatsApp', icon: 'whatsapp' as const },
  { id: 'email' as const, enabled: props.providers.password, key: 'withEmail', icon: 'mail' as const },
  // These providers have no new release priority; display only when explicitly enabled.
  { id: 'google' as const, enabled: props.providers.google, key: 'withGoogle' },
  { id: 'apple' as const, enabled: props.providers.apple, key: 'withApple' },
].filter(method => method.enabled))
</script>

<template>
  <div
    v-if="methods.length"
    class="flex flex-col gap-3"
    role="group"
    :aria-label="$t('auth.login.methodsLabel')"
  >
    <OButton
      v-for="(method, index) in methods"
      :key="method.id"
      :variant="index === 0 ? 'pear' : 'secondary'"
      :icon-left="method.icon"
      :aria-expanded="method.id === 'email' ? Boolean(props.emailOpen) : undefined"
      :aria-controls="method.id === 'email' ? 'email-sign-in' : undefined"
      block
      size="lg"
      @click="emit('select', method.id)"
    >
      {{ $t(`auth.login.${method.key}`) }}
    </OButton>
  </div>
  <OAlert
    v-else
    tone="warn"
    :title="$t('auth.login.unavailableTitle')"
  >
    {{ $t('auth.login.unavailableBody') }}
  </OAlert>
</template>
