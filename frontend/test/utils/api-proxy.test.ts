import { Readable } from 'node:stream'
import { describe, expect, it } from 'vitest'
import {
  backendHeaders,
  isBoundedBody,
  payloadTooLarge,
  preferredLanguage,
  readAtMost,
  requestId,
} from '../../server/utils/api-proxy'

/** A stream that counts what was pulled from it, to prove the rest of a large body is never read. */
function countingStream(total: number, chunk = 64 * 1024) {
  let produced = 0
  const stream = new Readable({
    read() {
      if (produced >= total) {
        this.push(null)
        return
      }
      const size = Math.min(chunk, total - produced)
      produced += size
      this.push(Buffer.alloc(size, 0x61))
    },
  })
  return { stream, produced: () => produced }
}

describe('api proxy (B0-08)', () => {
  it('replaces X-Forwarded-For with the address of the connection', () => {
    const headers = backendHeaders(
      { 'X-Forwarded-For': '6.6.6.6, 7.7.7.7', 'x-real-ip': '6.6.6.6', 'cookie': 'OPTIBUY_SESSION=s', 'idempotency-key': 'k' },
      '203.0.113.7',
      { dropLength: false, id: 'r-1' },
    )
    expect(headers['x-forwarded-for']).toBe('203.0.113.7')
    expect(Object.keys(headers).filter(name => name === 'x-forwarded-for')).toHaveLength(1)
    expect(headers.cookie).toBe('OPTIBUY_SESSION=s')
    expect(headers['idempotency-key']).toBe('k')
  })

  it('sends an empty address rather than the client\'s header when the socket has none', () => {
    expect(backendHeaders({ 'x-forwarded-for': '6.6.6.6' }, undefined, { dropLength: false, id: 'r-1' })['x-forwarded-for']).toBe('')
  })

  it('drops the client\'s length when the body is re-sent from memory', () => {
    const headers = backendHeaders({ 'content-length': '99', 'content-type': 'application/json' }, '1.2.3.4', { dropLength: true, id: 'r-1' })
    expect(headers['content-length']).toBeUndefined()
    expect(headers['content-type']).toBe('application/json')
  })

  it('bounds every payload except multipart', () => {
    expect(isBoundedBody('POST', 'application/json')).toBe(true)
    expect(isBoundedBody('put', 'application/x-www-form-urlencoded')).toBe(true)
    expect(isBoundedBody('PATCH', undefined)).toBe(true)
    expect(isBoundedBody('DELETE', 'text/plain')).toBe(true)
    expect(isBoundedBody('POST', ' Multipart/form-data; boundary=x')).toBe(false)
    expect(isBoundedBody('GET', 'application/json')).toBe(false)
  })

  it('reads a body under the limit whole', async () => {
    const { stream } = countingStream(1000)
    expect((await readAtMost(stream, 1025)).length).toBe(1000)
  })

  it('stops reading an oversized body one byte past the limit', async () => {
    const { stream, produced } = countingStream(8 * 1024 * 1024)
    const body = await readAtMost(stream, 1024 * 1024 + 1)
    expect(body.length).toBe(1024 * 1024 + 1)
    // the stream was left paused: far less than the 8 MB were ever produced
    await new Promise(resolve => setTimeout(resolve, 50))
    expect(produced()).toBeLessThan(2 * 1024 * 1024)
  })

  it('reads an empty body', async () => {
    expect((await readAtMost(Readable.from([]), 10)).length).toBe(0)
  })

  it('answers 413 in the contract format and the asked language', () => {
    expect(payloadTooLarge('/api/auth/login?x=1', undefined, 'r-1')).toEqual({
      language: 'ru',
      body: {
        type: 'about:blank',
        title: 'Content Too Large',
        status: 413,
        detail: 'Размер запроса превышает допустимый',
        instance: '/api/auth/login',
        code: 'PAYLOAD_TOO_LARGE',
        requestId: 'r-1',
      },
    })
    expect(payloadTooLarge('/api/x', 'kk-KZ', 'r-1').body.detail).toBe('Сұрау өлшемі рұқсат етілгеннен асып кетті')
  })

  it.each([
    [undefined, 'ru'],
    ['kk', 'kk'],
    ['kk-KZ,ru;q=0.8', 'kk'],
    ['ru;q=0.5,kk;q=0.9', 'kk'],
    ['en,kk;q=0.5', 'kk'],
    ['en', 'ru'],
    ['kk;q=0', 'ru'],
  ])('Accept-Language %s → %s', (header, expected) => {
    expect(preferredLanguage(header)).toBe(expected)
  })
})

describe('api proxy request id (B0-10)', () => {
  const uuid = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/

  it.each(['abc', 'A.b_c-1', '0f8e2c1a-9a43-4c1e-8f43-2a4c8c1d7e55', 'x'.repeat(64)])('keeps the plain token %s', (id) => {
    expect(requestId(id)).toBe(id)
  })

  it.each([undefined, '', 'x'.repeat(65), 'a b', 'line\nbreak', 'a\r\nX-Evil: 1', 'ид', 'a/b', '"quoted"'])(
    'replaces %j with a new UUID',
    (id) => {
      expect(requestId(id)).toMatch(uuid)
    },
  )

  it('replaces a repeated header', () => {
    expect(requestId(['a', 'b'])).toMatch(uuid)
  })

  it('gives every request its own id', () => {
    expect(requestId(undefined)).not.toBe(requestId(undefined))
  })

  it('sends the chosen id instead of the header of the client', () => {
    const headers = backendHeaders({ 'X-Request-Id': 'from client', 'accept': '*/*' }, '1.2.3.4', { dropLength: false, id: 'chosen' })
    expect(headers['x-request-id']).toBe('chosen')
    expect(Object.keys(headers).filter(name => name.toLowerCase() === 'x-request-id')).toEqual(['x-request-id'])
  })

  it('does not pass the no-wait header on to the backend', () => {
    const headers = backendHeaders({ 'x-optibuy-no-wait': '1', 'accept': '*/*' }, '1.2.3.4', { dropLength: false, id: 'chosen' })
    expect(headers).not.toHaveProperty('x-optibuy-no-wait')
  })
})
