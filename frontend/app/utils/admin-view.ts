/** Small helpers of the admin screens: the «all» filter option and the fields shown in lists. */
import type { SelectOption } from './forms'

export const ALL = 'ALL'

export const withAll = (allLabel: string, options: SelectOption[]): SelectOption[] => [{ value: ALL, label: allLabel }, ...options]

/** `ALL` and empty → `undefined`, otherwise the value as the API takes it. */
export const filterValue = <T extends string>(value: string | undefined | null): T | undefined =>
  (value && value !== ALL ? (value as T) : undefined)

export const triState = (value: string | undefined | null): boolean | undefined =>
  (value === 'YES' ? true : value === 'NO' ? false : undefined)

export const shortId = (id: string): string => id.slice(0, 8)

/**
 * Human name of a journal action `<ENTITY>_<VERB>` (docs/api/12-platform-admin.md): a full translation when there is one,
 * else «entity · verb» from the two dictionaries, else the code itself.
 */
export const auditActionLabel = (action: string, t: (key: string) => string, te: (key: string) => boolean): string => {
  if (te(`admin.audit.actions.${action}`)) {
    return t(`admin.audit.actions.${action}`)
  }
  const cut = action.indexOf('_')
  const entity = cut > 0 ? action.slice(0, cut) : ''
  const verb = cut > 0 ? action.slice(cut + 1) : ''
  if (entity && te(`admin.audit.entities.${entity}`) && te(`admin.audit.verbs.${verb}`)) {
    return `${t(`admin.audit.entities.${entity}`)}: ${t(`admin.audit.verbs.${verb}`)}`
  }
  return action
}

/** The changed fields of a journal entry by their human names; the service details (ids, flags) are left out. */
export const auditFieldsLabel = (details: Record<string, unknown> | null, t: (key: string) => string, te: (key: string) => boolean): string =>
  ['fields', 'requisites', 'profile']
    .flatMap(key => (Array.isArray(details?.[key]) ? details[key] as unknown[] : []))
    .map(String)
    .map(field => (te(`admin.audit.fields.${field}`) ? t(`admin.audit.fields.${field}`) : field))
    .join(', ')
