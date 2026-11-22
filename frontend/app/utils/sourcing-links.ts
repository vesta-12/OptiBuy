/**
 * Pure link builders of «Найти поставщика». The text is built on the client from the message the user
 * edited; the server never sees it. Opening a link does not mean the supplier got anything.
 */

const digits = (e164: string): string => e164.replace(/\D/g, '')

export const whatsappLink = (e164: string, text: string): string =>
  `https://wa.me/${digits(e164)}?text=${encodeURIComponent(text)}`

export const mailtoLink = (email: string, subject: string, body: string): string =>
  `mailto:${email.trim()}?subject=${encodeURIComponent(subject)}&body=${encodeURIComponent(body)}`

export const telegramLink = (username: string): string =>
  `https://t.me/${encodeURIComponent(username.trim().replace(/^@/, ''))}`

export const telLink = (e164: string): string => `tel:+${digits(e164)}`

/** Found pages are data from the internet: only http(s) is ever put into an `href`. */
export const safeHttpUrl = (value: string | null | undefined): string | null => {
  if (!value) {
    return null
  }
  try {
    const url = new URL(value)
    return url.protocol === 'https:' || url.protocol === 'http:' ? url.href : null
  }
  catch {
    return null
  }
}
