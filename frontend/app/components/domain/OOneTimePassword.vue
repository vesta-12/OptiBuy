<script setup lang="ts">
import { credentialsMessage } from '~/utils/admin-api'

/**
 * A temporary password after an account was created or its password was reset (D-42). The server returns it ONCE,
 * so the text says that and the screen offers a copy of the password and a ready-to-send message with the sign-in
 * address and the login. Nothing is stored: when the parent drops `password`, it is gone. Copying uses the browser
 * clipboard; when it is unavailable the text stays selectable.
 */
const props = defineProps<{
  login: string
  password: string
  /** Address of the site; the sign-in link is `<siteUrl>/auth/login`. */
  siteUrl: string
}>()

const { t } = useI18n()

const message = computed(() => credentialsMessage({
  siteUrl: props.siteUrl,
  login: props.login,
  password: props.password,
  template: vars => t('admin.password.message', vars),
}))

const copied = ref<'password' | 'message' | 'failed' | null>(null)
let timer: ReturnType<typeof setTimeout> | undefined
const copy = async (what: 'password' | 'message') => {
  try {
    await navigator.clipboard.writeText(what === 'password' ? props.password : message.value)
    copied.value = what
  }
  catch {
    copied.value = 'failed'
  }
  clearTimeout(timer)
  timer = setTimeout(() => {
    copied.value = null
  }, 4000)
}
onBeforeUnmount(() => clearTimeout(timer))
</script>

<template>
  <div
    class="flex min-w-0 flex-col gap-4"
    data-testid="one-time-password"
  >
    <OAlert tone="warn">
      {{ $t('admin.password.once') }}
    </OAlert>
    <div class="flex min-w-0 flex-col gap-2">
      <span class="text-xs text-muted">{{ $t('admin.password.loginLabel') }}</span>
      <span class="text-sm font-semibold wrap-break-word text-ink">{{ props.login }}</span>
    </div>
    <div class="flex min-w-0 flex-col gap-2">
      <span
        id="otp-label"
        class="text-xs text-muted"
      >{{ $t('admin.password.label') }}</span>
      <div class="flex flex-wrap items-center gap-2">
        <code
          aria-labelledby="otp-label"
          data-testid="otp-value"
          class="min-w-0 rounded-field border border-line bg-canvas px-3 py-2 font-mono text-base break-all text-ink select-all"
        >{{ props.password }}</code>
        <OButton
          variant="secondary"
          size="sm"
          icon-left="copy"
          @click="copy('password')"
        >
          {{ $t('admin.password.copy') }}
        </OButton>
      </div>
    </div>
    <div class="flex min-w-0 flex-col gap-2">
      <span
        id="otp-message-label"
        class="text-xs text-muted"
      >{{ $t('admin.password.messageLabel') }}</span>
      <pre
        aria-labelledby="otp-message-label"
        data-testid="otp-message"
        class="rounded-field border border-line bg-canvas p-3 font-sans text-sm whitespace-pre-wrap text-ink select-all"
      >{{ message }}</pre>
      <div>
        <OButton
          variant="secondary"
          size="sm"
          icon-left="copy"
          @click="copy('message')"
        >
          {{ $t('admin.password.copyMessage') }}
        </OButton>
      </div>
    </div>
    <p
      class="text-sm"
      role="status"
      :class="copied === 'failed' ? 'text-error' : 'text-success'"
    >
      <template v-if="copied === 'password'">
        {{ $t('admin.password.copied') }}
      </template>
      <template v-else-if="copied === 'message'">
        {{ $t('admin.password.copiedMessage') }}
      </template>
      <template v-else-if="copied === 'failed'">
        {{ $t('admin.password.copyFailed') }}
      </template>
    </p>
  </div>
</template>
