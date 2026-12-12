/**
 * D-42: which side of OptiBuy this build serves. Pure helpers (no h3), so they are tested alone.
 * - `public`: cafes and suppliers, the landing; /admin/** and /api/admin/** do not exist.
 * - `admin`: the staff panel only; no landing, /api/public/** is not forwarded.
 * - `all`: local stand and tests, everything together.
 */
import { parseAppMode, SESSION_COOKIE, type AppMode } from '../../app/utils/app-mode'

export { parseAppMode, SESSION_COOKIE }
export type { AppMode }

const safeDecode = (value: string): string | null => {
  try {
    return decodeURIComponent(value)
  }
  catch {
    return null
  }
}

/**
 * The path as the backend would see it: query and fragment cut, percent-encoding decoded (also when encoded twice),
 * backslashes read as slashes, `;params` of a segment dropped (Spring ignores them), empty and `.` segments removed,
 * `..` resolved, lower case. `null` when the encoding is broken.
 */
export const normalizeApiPath = (rawPath: string): string | null => {
  let path = rawPath.split(/[?#]/)[0] ?? ''
  for (let round = 0; round < 3; round++) {
    const decoded = safeDecode(path)
    if (decoded === null) return null
    if (decoded === path) break
    path = decoded
  }
  const out: string[] = []
  for (const part of path.replace(/\\/g, '/').split('/')) {
    const segment = (part.split(';')[0] ?? '').trim()
    if (segment === '' || segment === '.') continue
    if (segment === '..') out.pop()
    else out.push(segment.toLowerCase())
  }
  return `/${out.join('/')}`
}

const underApi = (rawPath: string, area: string): boolean => {
  const normalized = normalizeApiPath(rawPath)
  // A path that cannot be read is refused when it even mentions the area.
  if (normalized === null) return rawPath.toLowerCase().includes(area)
  return normalized === `/api/${area}` || normalized.startsWith(`/api/${area}/`)
}

/** /api/admin/** (any spelling) — answered 404 in public mode. */
export const isAdminApiPath = (rawPath: string): boolean => underApi(rawPath, 'admin')
/** /api/public/** — not forwarded in admin mode. */
export const isPublicApiPath = (rawPath: string): boolean => underApi(rawPath, 'public')

/** True when the request is blocked in this mode: the proxy answers 404 without reaching the backend. */
export const blockedApiPath = (mode: AppMode, rawPath: string): boolean =>
  (mode === 'public' && isAdminApiPath(rawPath)) || (mode === 'admin' && isPublicApiPath(rawPath))

export const notFoundProblem = (path: string, id: string) => ({
  type: 'about:blank',
  title: 'Not Found',
  status: 404,
  detail: 'Not found',
  instance: path.split('?')[0],
  code: 'NOT_FOUND',
  requestId: id,
})
