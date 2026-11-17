/**
 * Branches of the active cafe (F-ORG-03/04) on the real API:
 * `GET/POST/PATCH /api/organizations/{orgId}/branches`, `…/archive`, `…/restore`.
 * The list is shared state (`useState`), so the branch switcher in the shell and `/org/branches` agree.
 * The branch the user works with is remembered per organization in a cookie.
 */
import type { Branch, BranchPatch, NewBranch } from '~/utils/api-types'

export const useBranches = () => {
  const api = useApi()
  const session = useSession()
  const items = useState<Branch[]>('optibuy:branches', () => [])
  /** Organization the list was loaded for; changes with the active organization. */
  const loadedFor = useState<string | null>('optibuy:branches-for', () => null)
  const selectedCookie = useCookie<string | null>('optibuy-branch', {
    sameSite: 'lax',
    maxAge: 60 * 60 * 24 * 365,
    default: () => null,
  })

  const organizationId = computed(() => session.activeMembership.value?.organizationId ?? null)
  const base = (): string => `/api/organizations/${organizationId.value}/branches`

  const active = computed(() => items.value.filter(branch => !branch.archived))
  const archived = computed(() => items.value.filter(branch => branch.archived))
  const defaultBranch = computed(() => active.value.find(branch => branch.isDefault) ?? null)
  const current = computed(() =>
    active.value.find(branch => branch.id === selectedCookie.value) ?? defaultBranch.value ?? active.value[0] ?? null)

  const applyOne = (branch: Branch): Branch => {
    const exists = items.value.some(item => item.id === branch.id)
    items.value = exists ? items.value.map(item => (item.id === branch.id ? branch : item)) : [...items.value, branch]
    return branch
  }

  /** Setting a new default clears the flag on the old one on the server; mirror it locally. */
  const syncDefault = (changed: Branch): void => {
    if (changed.isDefault && !changed.archived) {
      items.value = items.value.map(item => (item.id !== changed.id && item.isDefault ? { ...item, isDefault: false } : item))
    }
  }

  const load = async (force = false): Promise<void> => {
    if (session.kind.value !== 'CAFE' || !organizationId.value) {
      items.value = []
      loadedFor.value = null
      return
    }
    if (!force && loadedFor.value === organizationId.value) {
      return
    }
    // The list includes archived branches: one request serves both tabs of /org/branches.
    const [activeList, archivedList] = await Promise.all([
      api<Branch[]>(base(), { query: { archived: false } }),
      api<Branch[]>(base(), { query: { archived: true } }),
    ])
    items.value = [...activeList, ...archivedList]
    loadedFor.value = organizationId.value
  }

  const create = async (body: NewBranch): Promise<Branch> => {
    const created = await api<Branch>(base(), { method: 'POST', body })
    syncDefault(created)
    return applyOne(created)
  }

  const update = async (id: string, patch: BranchPatch): Promise<Branch> => {
    const updated = await api<Branch>(`${base()}/${id}`, { method: 'PATCH', body: patch })
    syncDefault(updated)
    return applyOne(updated)
  }

  const archive = async (id: string): Promise<Branch> =>
    applyOne(await api<Branch>(`${base()}/${id}/archive`, { method: 'POST' }))

  const restore = async (id: string): Promise<Branch> =>
    applyOne(await api<Branch>(`${base()}/${id}/restore`, { method: 'POST' }))

  const select = (id: string): void => {
    selectedCookie.value = id
  }

  const reset = (): void => {
    items.value = []
    loadedFor.value = null
  }

  return { items, active, archived, defaultBranch, current, load, create, update, archive, restore, select, reset }
}
