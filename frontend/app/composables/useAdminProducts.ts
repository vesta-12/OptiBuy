/** Operator product moderation API (D-32): the queue, «verify» and «merge». */
import { createAdminProductApi } from '~/utils/product-api'

export const useAdminProducts = () => createAdminProductApi(useApi())
