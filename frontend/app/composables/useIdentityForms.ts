/**
 * Shared helpers of the sign-in, account and organization mockups (F-AUTH-*, F-ORG-*):
 * Zod rules with Russian messages and a countdown for «send again» buttons.
 * The real rules live on the server (docs/api/01-identity.md); these only give instant feedback.
 */
import { z } from 'zod'

export const PASSWORD_MIN_LENGTH = 12
/** bcrypt limit: the password is cut at 72 bytes of UTF-8 (a Cyrillic letter takes 2 bytes). */
export const PASSWORD_MAX_BYTES = 72

export const utf8Length = (value: string): number => new TextEncoder().encode(value).length

/** `+7 700 000 00 00`, `8 (700) 000-00-00`, `87000000000` → true. Server normalises to E.164. */
export const isKazakhstanPhone = (value: string): boolean => {
  const digits = value.replace(/\D/g, '')
  return /^[78]\d{10}$/.test(digits)
}

export const useIdentityValidation = () => {
  const { t } = useI18n()

  const email = () => z.string().trim()
    .min(1, t('auth.errors.emailRequired'))
    .pipe(z.email(t('auth.errors.emailInvalid')))

  /** Rules for choosing a NEW password (register, reset, change). */
  const newPassword = () => z.string()
    .min(1, t('auth.errors.passwordRequired'))
    .min(PASSWORD_MIN_LENGTH, t('auth.errors.passwordMin', { min: PASSWORD_MIN_LENGTH }))
    .refine(value => utf8Length(value) <= PASSWORD_MAX_BYTES, t('auth.errors.passwordBytes', { max: PASSWORD_MAX_BYTES }))

  const displayName = () => z.string().trim()
    .min(1, t('auth.errors.nameRequired'))
    .max(80, t('auth.errors.nameMax'))

  const phone = () => z.string()
    .refine(value => isKazakhstanPhone(value), t('auth.errors.phoneInvalid'))

  const code = () => z.string().trim()
    .regex(/^\d{6}$/, t('auth.errors.codeFormat'))

  const accountType = () => z.enum(['CAFE', 'SUPPLIER'], { error: t('auth.errors.accountTypeRequired') })

  const accepted = () => z.boolean().refine(value => value, t('auth.errors.termsRequired'))

  /** БИН: ровно 12 цифр. Empty is allowed where the field is optional. */
  const bin = (optional = true) => z.string().trim()
    .refine(value => (optional && value === '') || /^\d{12}$/.test(value), t('auth.errors.binInvalid'))

  return { email, newPassword, displayName, phone, code, accountType, accepted, bin }
}

/**
 * Countdown for «Отправить ещё раз». `restart()` starts it; `remaining` counts down to 0;
 * `canResend` is true when it is not running. Runs in the browser only.
 */
export const useResendTimer = (seconds = 60) => {
  const remaining = ref(0)
  const { pause, resume } = useIntervalFn(() => {
    remaining.value = Math.max(0, remaining.value - 1)
    if (remaining.value === 0) {
      pause()
    }
  }, 1000, { immediate: false })

  const restart = (from: number = seconds) => {
    remaining.value = from
    resume()
  }

  return { remaining, canResend: computed(() => remaining.value === 0), restart }
}
