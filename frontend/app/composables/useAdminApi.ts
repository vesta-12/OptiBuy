/** Admin panel API (D-42): applications, accounts, suppliers, products, offers, settings, journal. */
import { createAdminApi } from '~/utils/admin-api'

export const useAdminApi = () => createAdminApi(useApi())
