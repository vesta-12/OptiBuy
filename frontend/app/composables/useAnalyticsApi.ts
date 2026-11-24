/** Analytics API (`~/utils/analytics-api`) bound to the request client. Throws `ApiError`. */
import { createAnalyticsApi } from '~/utils/analytics-api'

export const useAnalyticsApi = () => createAnalyticsApi(useApi())
