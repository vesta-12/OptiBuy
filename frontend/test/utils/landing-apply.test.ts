import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { beforeAll, describe, expect, it, vi } from 'vitest'

/** D-42: the application popup of the static landing, run as the browser runs it. */
const read = (file: string): string => readFileSync(resolve(process.cwd(), 'public/landing', file), 'utf8')

describe('landing application popup', () => {
  beforeAll(() => {
    vi.stubGlobal('fetch', vi.fn(() => Promise.reject(new Error('offline'))))
    HTMLDialogElement.prototype.showModal = function () {
      this.open = true
    }
    document.body.innerHTML = '<button type="button" data-apply>Оставить заявку</button>'
    new Function(read('apply.js'))()
  })

  it('names the problem next to every empty field', () => {
    document.querySelector<HTMLButtonElement>('[data-apply]')!.click()
    document.querySelector('form')!.dispatchEvent(new Event('submit', { cancelable: true, bubbles: true }))
    const errors = [...document.querySelectorAll('.apply-error')].map(node => node.textContent)
    expect(errors).toHaveLength(4)
    expect(errors.every(text => Boolean(text))).toBe(true)
  })

  it('brings a pasted phone to one form', () => {
    const phone = document.querySelector<HTMLInputElement>('#apply-phone')!
    phone.value = '8 (701) 123-45-67'
    phone.dispatchEvent(new Event('input'))
    expect(phone.value).toBe('+7 701 123 45 67')
  })

  it.each(['7011234567', '87011234567', '77011234567'])('keeps every digit of %s typed one by one', (typed) => {
    const phone = document.querySelector<HTMLInputElement>('#apply-phone')!
    phone.value = ''
    phone.dispatchEvent(new Event('focus'))
    for (const digit of typed) {
      phone.value += digit
      phone.dispatchEvent(new Event('input'))
    }
    expect(phone.value).toBe('+7 701 123 45 67')
  })

  it('takes a pasted number without the code and clears an untouched code', () => {
    const phone = document.querySelector<HTMLInputElement>('#apply-phone')!
    phone.value = '777 123 45 67'
    phone.dispatchEvent(new Event('input'))
    expect(phone.value).toBe('+7 777 123 45 67')
    phone.value = '+7 '
    phone.dispatchEvent(new Event('blur'))
    expect(phone.value).toBe('')
  })
})

describe('landing navigation script', () => {
  it('uses only the section links as selectors, so a link to another page cannot break it', () => {
    expect(read('script.js')).toContain('.nav a[href^="#"]')
  })
})
