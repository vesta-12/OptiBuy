import type { Readable } from 'node:stream'

/**
 * Helpers of the /api/** proxy (server/routes/api/[...path].ts), kept free of h3 so they can be tested alone.
 * B0-08, docs/development/tasks/B0-08.md.
 */

/** The same bound as the backend's MAX_REQUEST_BODY_SIZE (1 MB by default); keep the two equal. */
export const DEFAULT_API_MAX_BODY_BYTES = 1024 * 1024

const PAYLOAD_METHODS = new Set(['POST', 'PUT', 'PATCH', 'DELETE'])

/**
 * Bodies that the proxy reads itself, at most the limit: every payload except multipart, whose upload limits come
 * with the files (B0-11) and which keeps streaming.
 */
export function isBoundedBody(method: string, contentType: string | undefined): boolean {
  return PAYLOAD_METHODS.has(method.toUpperCase()) && !(contentType ?? '').trim().toLowerCase().startsWith('multipart/')
}

/**
 * Reads at most `max` bytes. Once they are there it stops listening, so the rest of an oversized body is never
 * buffered: the socket simply stops being read.
 */
export function readAtMost(stream: Readable, max: number): Promise<Buffer> {
  return new Promise((resolve, reject) => {
    const chunks: Buffer[] = []
    let size = 0
    const finish = () => {
      stream.off('data', onData)
      stream.off('end', finish)
      stream.off('error', onError)
      stream.pause()
      resolve(Buffer.concat(chunks, size).subarray(0, max))
    }
    const onData = (chunk: Buffer) => {
      chunks.push(chunk)
      size += chunk.length
      if (size >= max) finish()
    }
    const onError = (error: Error) => {
      stream.off('data', onData)
      stream.off('end', finish)
      reject(error)
    }
    stream.on('data', onData)
    stream.on('end', finish)
    stream.on('error', onError)
  })
}

/**
 * Headers for the backend: the client's own, without the length of a body that is now re-sent from memory, and
 * with X-Forwarded-For replaced by the address of the connection the proxy received, the only one the client cannot
 * choose. The backend believes it only from TRUSTED_PROXIES.
 */
export function backendHeaders(
  incoming: Record<string, string | undefined>,
  clientAddress: string | undefined,
  { dropLength }: { dropLength: boolean },
): Record<string, string> {
  const headers: Record<string, string> = {}
  for (const [name, value] of Object.entries(incoming)) {
    const lower = name.toLowerCase()
    if (value === undefined || lower === 'x-forwarded-for' || (dropLength && lower === 'content-length')) continue
    headers[lower] = value
  }
  headers['x-forwarded-for'] = clientAddress ?? ''
  return headers
}

const TOO_LARGE_TEXT: Record<'ru' | 'kk', string> = {
  ru: 'Размер запроса превышает допустимый',
  kk: 'Сұрау өлшемі рұқсат етілгеннен асып кетті',
}

/** ru or kk from Accept-Language by preference, as the backend chooses (B0-04); ru when neither is asked for. */
export function preferredLanguage(acceptLanguage: string | undefined): 'ru' | 'kk' {
  const ranked = (acceptLanguage ?? '')
    .split(',')
    .map((part, index) => {
      const [tag = '', ...params] = part.trim().split(';')
      const q = params.map(p => p.trim()).find(p => p.startsWith('q='))
      return { language: tag.trim().toLowerCase().split('-')[0], q: q ? Number(q.slice(2)) : 1, index }
    })
    .filter(entry => (entry.language === 'ru' || entry.language === 'kk') && entry.q > 0)
    .sort((a, b) => b.q - a.q || a.index - b.index)
  return (ranked[0]?.language as 'ru' | 'kk' | undefined) ?? 'ru'
}

/** The 413 of the API contract (PAYLOAD_TOO_LARGE), as the backend would write it. */
export function payloadTooLarge(path: string, acceptLanguage: string | undefined) {
  const language = preferredLanguage(acceptLanguage)
  return {
    language,
    body: {
      type: 'about:blank',
      title: 'Content Too Large',
      status: 413,
      detail: TOO_LARGE_TEXT[language],
      instance: path.split('?')[0],
      code: 'PAYLOAD_TOO_LARGE',
    },
  }
}
