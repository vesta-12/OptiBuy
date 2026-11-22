import { describe, expect, it, vi } from 'vitest'
import { switchLocale } from '~/utils/locale-switch'

describe('switchLocale', () => {
  it('does nothing for the current locale', async () => {
    const store = vi.fn()
    const reload = vi.fn()
    expect(await switchLocale('kk', 'kk', store, reload)).toBe(false)
    expect(store).not.toHaveBeenCalled()
    expect(reload).not.toHaveBeenCalled()
  })

  it('stores the locale and then reloads', async () => {
    const order: string[] = []
    const store = vi.fn(async () => {
      order.push('store')
    })
    const reload = vi.fn(() => {
      order.push('reload')
    })
    expect(await switchLocale('ru', 'kk', store, reload)).toBe(true)
    expect(store).toHaveBeenCalledWith('kk')
    expect(order).toEqual(['store', 'reload'])
  })
})
