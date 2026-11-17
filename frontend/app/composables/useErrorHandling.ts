/**
 * One place that turns an `ApiError` into what the user sees (docs/api/README.md, errors):
 * validation problems go to the form fields (`Problem.errors[]`), everything else becomes an
 * error toast whose details show the `requestId` so the user can quote it to support.
 */
import type { AnyFormApi } from '@tanstack/vue-form'
import { toApiError } from '~/utils/api-client'

export type HandleOptions = {
  /** Form that receives field errors. */
  form?: AnyFormApi
  /** Human messages for known codes; they replace the toast text. */
  messages?: Record<string, string>
  /** Codes shown as a field error instead of a toast: `{ EMAIL_TAKEN: 'email' }`. */
  fieldCodes?: Record<string, string>
  /** Toast title (defaults to the generic one). */
  title?: string
  /** Maps a server field path (`address.street`) to the form field name (`street`). */
  mapField?: (field: string) => string
}

export const useErrorHandling = () => {
  const { t, te } = useI18n()
  const { toast } = useToast()

  /** Returns true when the error was shown at a field (the caller needs no extra banner). */
  const handle = (raw: unknown, options: HandleOptions = {}): boolean => {
    const error = toApiError(raw)
    const known = options.messages?.[error.code]

    const fieldErrors = error.problem?.errors ?? []
    if (options.form && fieldErrors.length > 0) {
      const mapField = options.mapField ?? ((field: string) => field)
      applyServerErrors(options.form, {
        ...error.problem!,
        errors: fieldErrors.map(item => ({ ...item, field: mapField(item.field) })),
      })
      return true
    }

    const fieldName = options.fieldCodes?.[error.code]
    if (options.form && fieldName && known) {
      applyServerErrors(options.form, { status: error.status, code: error.code, errors: [{ field: fieldName, message: known }] })
      return true
    }

    const fallback = error.status === 0
      ? t('errors.network')
      : error.status >= 500 ? t('errors.server') : t('errors.generic')
    const description = known
      ?? (te(`errors.codes.${error.code}`) ? t(`errors.codes.${error.code}`) : fallback)
    toast({
      title: options.title ?? t('errors.title'),
      description: error.requestId ? `${description} ${t('errors.requestId', { id: error.requestId })}` : description,
      tone: 'error',
    })
    return false
  }

  return { handle }
}
