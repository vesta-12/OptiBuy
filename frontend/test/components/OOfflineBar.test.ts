import { describe, expect, it } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import OOfflineBar from '~/components/layout/OOfflineBar.vue'

describe('OOfflineBar', () => {
  it('shows the offline text as a status in preview', async () => {
    const wrapper = await mountSuspended(OOfflineBar, { props: { preview: true } })
    await nextTick()
    const bar = wrapper.get('[role="status"]')
    expect(bar.text()).toContain('Нет сети')
    expect(bar.classes()).not.toContain('fixed')
    wrapper.unmount()
  })

  it('renders nothing while online', async () => {
    const wrapper = await mountSuspended(OOfflineBar)
    await nextTick()
    expect(wrapper.find('[role="status"]').exists()).toBe(false)
    wrapper.unmount()
  })

  it('shows once offline and toasts when the connection returns', async () => {
    const wrapper = await mountSuspended(OOfflineBar)
    const { toasts } = useToast()
    toasts.value = []
    window.dispatchEvent(new Event('offline'))
    await nextTick()
    expect(wrapper.get('[role="status"]').classes()).toContain('fixed')
    window.dispatchEvent(new Event('online'))
    await nextTick()
    expect(wrapper.find('[role="status"]').exists()).toBe(false)
    expect(toasts.value.map(item => item.title)).toEqual(['Связь восстановлена'])
    wrapper.unmount()
  })
})
