/**
 * Where catalog requests go: the active café organization and the branch the user works with
 * (selected in the switcher, else the default one). The branch gives zone coverage on cards and
 * offers; without a branch the screens still work, coverage is then «не определено».
 * `ready` becomes true once the branch list is loaded (or failed to load — then there is no branch).
 */
export const useCatalogScope = () => {
  const session = useSession()
  const branches = useBranches()
  const ready = ref(false)

  const organizationId = computed(() => session.activeMembership.value?.organizationId ?? null)
  const branch = computed(() => branches.current.value)
  const branchId = computed(() => branch.value?.id ?? null)
  const base = computed(() => (organizationId.value ? `/api/organizations/${organizationId.value}/catalog` : null))

  onMounted(async () => {
    try {
      await branches.load()
    }
    catch {
      // No branch list: the catalog works without a branch.
    }
    ready.value = true
  })

  return { organizationId, branch, branchId, base, ready }
}
