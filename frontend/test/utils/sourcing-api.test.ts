import { describe, expect, it, vi } from 'vitest'
import { createSourcingApi } from '../../app/utils/sourcing-api'

describe('sourcing api', () => {
  const setup = () => {
    const request = vi.fn(async () => ({}))
    return { request, api: createSourcingApi(request as never) }
  }

  it('creates a request: POST with the form body only', async () => {
    const { request, api } = setup()
    await api.createRequest('org-1', { query: 'сливки 33 %', quantity: '20 л в неделю' })
    expect(request).toHaveBeenCalledWith('/api/organizations/org-1/sourcing-requests', {
      method: 'POST',
      body: { query: 'сливки 33 %', quantity: '20 л в неделю' },
    })
  })

  it('reads a request by id', async () => {
    const { request, api } = setup()
    await api.getRequest('org-1', 'r-1')
    expect(request).toHaveBeenCalledWith('/api/organizations/org-1/sourcing-requests/r-1')
  })

  it('marks a contact: only the channel is sent, never the message text', async () => {
    const { request, api } = setup()
    await api.markContacted('org-1', 'r-1', 'c-1', 'WHATSAPP')
    expect(request).toHaveBeenCalledWith('/api/organizations/org-1/sourcing-requests/r-1/candidates/c-1/contacts', {
      method: 'POST',
      body: { channel: 'WHATSAPP' },
    })
  })
})
