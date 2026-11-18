/**
 * Profile of the supplier organization (`GET/PATCH …/supplier/profile`). `publishedAt === null` means
 * the profile is not verified yet: cafés do not see it and offers cannot be published (D-07).
 */
import type { SupplierProfile, SupplierProfilePatch } from '~/utils/api-types-supplier'

export const useOwnSupplierProfile = () => {
  const api = useSupplierApi()
  const organizationId = useSupplierOrganizationId()
  const remote = useRemote<SupplierProfile>(() => api.getProfile(), [organizationId], { enabled: () => organizationId.value !== null })
  const verified = computed(() => remote.data.value?.publishedAt != null)

  /** Saves with the version the user saw; a 409 `CONCURRENT_MODIFICATION` is for the caller to explain. */
  const save = async (patch: SupplierProfilePatch): Promise<SupplierProfile> => {
    const current = remote.data.value
    if (!current) {
      throw new Error('Profile is not loaded')
    }
    const saved = await api.patchProfile(patch, current.version)
    remote.data.value = saved
    return saved
  }

  return { ...remote, profile: remote.data, verified, save }
}
