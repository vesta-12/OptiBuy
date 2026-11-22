/**
 * Calls of docs/api/10-sourcing.md without Nuxt (unit-tested). The server gets only what the cafe
 * typed in the form and the channel it pressed «Написать» on — never the edited message text.
 */
import type { RequestOptions } from './api-client'
import type {
  CreateSourcingRequest,
  MarkableChannel,
  SourcingCandidate,
  SourcingRequest,
} from './api-types-sourcing'

export type SourcingRequester = <T>(url: string, options?: RequestOptions) => Promise<T>

export const createSourcingApi = (request: SourcingRequester) => {
  const base = (orgId: string): string => `/api/organizations/${orgId}/sourcing-requests`

  return {
    createRequest: (orgId: string, body: CreateSourcingRequest): Promise<SourcingRequest> =>
      request<SourcingRequest>(base(orgId), { method: 'POST', body }),
    getRequest: (orgId: string, requestId: string): Promise<SourcingRequest> =>
      request<SourcingRequest>(`${base(orgId)}/${requestId}`),
    markContacted: (orgId: string, requestId: string, candidateId: string, channel: MarkableChannel): Promise<SourcingCandidate> =>
      request<SourcingCandidate>(`${base(orgId)}/${requestId}/candidates/${candidateId}/contacts`, { method: 'POST', body: { channel } }),
  }
}
