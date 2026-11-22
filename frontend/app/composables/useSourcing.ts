/**
 * «Найти поставщика» API (`~/utils/sourcing-api`) bound to the request client. Throws `ApiError`;
 * the page decides what the user sees.
 */
import { createSourcingApi } from '~/utils/sourcing-api'

export const useSourcing = () => createSourcingApi(useApi())
