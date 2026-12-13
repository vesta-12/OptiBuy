/**
 * One place where admin screens show a failed action. A version conflict (`409 CONCURRENT_MODIFICATION`) is explained
 * and the caller's `reload` runs, so the operator sees the current data before repeating the action.
 */
import { toApiError } from '~/utils/api-client'

export const useAdminErrors = () => {
  const { t, te } = useI18n()
  const { handle } = useErrorHandling()

  /** `messages`: texts of screen-specific codes. Returns true when the error was a version conflict. */
  const report = async (raised: unknown, options: { reload?: () => unknown, messages?: Record<string, string> } = {}): Promise<boolean> => {
    const error = toApiError(raised)
    const conflict = error.code === 'CONCURRENT_MODIFICATION'
    const known: Record<string, string> = { ...options.messages }
    if (conflict) {
      known.CONCURRENT_MODIFICATION = t('admin.common.conflict')
    }
    else if (!known[error.code] && te(`admin.errors.${error.code}`)) {
      known[error.code] = t(`admin.errors.${error.code}`)
    }
    handle(error, { messages: known })
    if (conflict || error.code === 'NOT_FOUND') {
      await options.reload?.()
    }
    return conflict
  }
  return { report }
}
