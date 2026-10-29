import { describe, expect, it } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import OSpinner from '~/components/ui/OSpinner.vue'
import OSkeleton from '~/components/ui/OSkeleton.vue'
import OProgress from '~/components/ui/OProgress.vue'

describe('OSpinner', () => {
  it('is a status with the visually hidden common.loading label', async () => {
    const wrapper = await mountSuspended(OSpinner)
    expect(wrapper.attributes('role')).toBe('status')
    expect(wrapper.get('.sr-only').text()).toBe('Загрузка…')
    expect(wrapper.get('svg').attributes('aria-hidden')).toBe('true')
    expect(wrapper.html()).toContain('animate-spin')
  })

  it('accepts a custom label and size', async () => {
    const wrapper = await mountSuspended(OSpinner, { props: { size: 32, label: 'Проверяем предложения' } })
    expect(wrapper.get('.sr-only').text()).toBe('Проверяем предложения')
    expect(wrapper.get('svg').attributes('width')).toBe('32')
  })
})

describe('OSkeleton', () => {
  it('is hidden from assistive tech', async () => {
    const wrapper = await mountSuspended(OSkeleton)
    expect(wrapper.attributes('aria-hidden')).toBe('true')
    expect(wrapper.classes()).toContain('animate-pulse')
  })

  it('treats numbers as px and strings as CSS lengths', async () => {
    const wrapper = await mountSuspended(OSkeleton, { props: { width: 120, height: '2rem' } })
    expect(wrapper.attributes('style')).toContain('width: 120px')
    expect(wrapper.attributes('style')).toContain('height: 2rem')
  })

  it('keeps a circle round when only one dimension is given', async () => {
    const wrapper = await mountSuspended(OSkeleton, { props: { shape: 'circle', width: 40 } })
    expect(wrapper.attributes('style')).toContain('width: 40px')
    expect(wrapper.attributes('style')).toContain('height: 40px')
  })

  it('uses the component radius for blocks and a capsule for lines', async () => {
    const block = await mountSuspended(OSkeleton, { props: { shape: 'block' } })
    expect(block.classes()).toContain('rounded-component')
    const line = await mountSuspended(OSkeleton, { props: { shape: 'line' } })
    expect(line.classes()).toContain('rounded-control')
  })
})

describe('OProgress', () => {
  it('exposes a named progressbar with value and max', async () => {
    const wrapper = await mountSuspended(OProgress, { props: { value: 60, max: 100, label: 'Импорт демо-прайса' } })
    const bar = wrapper.get('[role="progressbar"]')
    expect(bar.attributes('aria-valuenow')).toBe('60')
    expect(bar.attributes('aria-valuemax')).toBe('100')
    const labelId = bar.attributes('aria-labelledby')
    expect(labelId).toBeTruthy()
    expect(wrapper.get(`[id="${labelId}"]`).text()).toBe('Импорт демо-прайса')
    expect(wrapper.text()).toContain('60%')
  })

  it('computes the percentage from a custom max and clamps it', async () => {
    const wrapper = await mountSuspended(OProgress, { props: { value: 150, max: 200, label: 'Строки' } })
    expect(wrapper.text()).toContain('75%')
    const over = await mountSuspended(OProgress, { props: { value: 500, max: 200, label: 'Строки' } })
    expect(over.text()).toContain('100%')
  })

  it('can keep the label screen-reader only', async () => {
    const wrapper = await mountSuspended(OProgress, { props: { value: 35, label: 'Скрытая подпись', hideLabel: true } })
    expect(wrapper.get('.sr-only').text()).toBe('Скрытая подпись')
  })

  it('is indeterminate for a null value and shows no percentage', async () => {
    const wrapper = await mountSuspended(OProgress, { props: { value: null, label: 'Ждём ответ' } })
    expect(wrapper.get('[role="progressbar"]').attributes('data-state')).toBe('indeterminate')
    expect(wrapper.text()).not.toContain('%')
  })
})
