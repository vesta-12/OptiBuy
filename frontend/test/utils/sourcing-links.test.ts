import { describe, expect, it } from 'vitest'
import { mailtoLink, safeHttpUrl, telegramLink, telLink, whatsappLink } from '../../app/utils/sourcing-links'

describe('sourcing links', () => {
  it('whatsapp: digits only in the number, text encoded (Cyrillic, newline, plus)', () => {
    const link = whatsappLink('+7 701 123-45-67', 'Здравствуйте!\nНужны сливки 33 % + доставка')
    expect(link.startsWith('https://wa.me/77011234567?text=')).toBe(true)
    const text = new URL(link).searchParams.get('text')
    expect(text).toBe('Здравствуйте!\nНужны сливки 33 % + доставка')
    expect(link).not.toContain('\n')
    expect(link).toContain('%0A')
    expect(link).toContain('%2B')
  })

  it('mailto: subject and body encoded', () => {
    const link = mailtoLink('a@b.kz', 'Запрос: сливки', 'Строка 1\nСтрока 2 & ещё')
    expect(link.startsWith('mailto:a@b.kz?subject=')).toBe(true)
    expect(link).toContain('&body=')
    expect(decodeURIComponent(link.split('&body=')[1]!)).toBe('Строка 1\nСтрока 2 & ещё')
    expect(link).not.toContain(' ')
  })

  it('telegram: no @, username only', () => {
    expect(telegramLink('supplier_kz')).toBe('https://t.me/supplier_kz')
    expect(telegramLink('@supplier_kz')).toBe('https://t.me/supplier_kz')
  })

  it('tel: +digits', () => {
    expect(telLink('+7 (701) 123-45-67')).toBe('tel:+77011234567')
  })

  it('safeHttpUrl lets only http(s) through', () => {
    expect(safeHttpUrl('https://example.kz/p')).toBe('https://example.kz/p')
    expect(safeHttpUrl('javascript:alert(1)')).toBeNull()
    expect(safeHttpUrl('not a url')).toBeNull()
    expect(safeHttpUrl(null)).toBeNull()
  })
})
