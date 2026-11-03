import { describe, expect, it } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import OFileUpload from '~/components/ui/OFileUpload.vue'

const baseProps = { accept: '.pdf,.jpg,.jpeg,.png', maxSizeMb: 10, label: 'Прайс-лист или счёт' }

const makeFile = (name: string, sizeBytes?: number) => {
  const file = new File(['x'], name)
  if (sizeBytes !== undefined) {
    Object.defineProperty(file, 'size', { value: sizeBytes })
  }
  return file
}

const mountUpload = (props: Record<string, unknown> = {}) =>
  mountSuspended(OFileUpload, { props: { ...baseProps, ...props } })

type Mounted = Awaited<ReturnType<typeof mountUpload>>

// happy-dom cannot drive a native file dialog, so files arrive through the same
// handlers the browser would call: the input's `change` and the zone's `drop`.
const chooseFiles = async (wrapper: Mounted, files: File[]) => {
  const input = wrapper.get('input[type="file"]')
  Object.defineProperty(input.element, 'files', { value: files, configurable: true })
  await input.trigger('change')
}

const dropFiles = async (wrapper: Mounted, files: File[]) => {
  await wrapper.get('[role="group"]').trigger('drop', { dataTransfer: { files } })
}

describe('OFileUpload', () => {
  it('renders label, hint, limits and a real button next to a hidden file input', async () => {
    const wrapper = await mountUpload({ hint: 'Файл не публикуется' })
    expect(wrapper.text()).toContain('Прайс-лист или счёт')
    expect(wrapper.text()).toContain('Файл не публикуется')
    expect(wrapper.text()).toContain('До 10 МБ на файл')
    const button = wrapper.get('button')
    expect(button.text()).toBe('Выбрать файл')
    expect(button.attributes('type')).toBe('button')
    const input = wrapper.get('input[type="file"]')
    expect(input.attributes('accept')).toBe('.pdf,.jpg,.jpeg,.png')
    expect(input.classes()).toContain('hidden')
    expect(input.attributes('tabindex')).toBe('-1')
  })

  it('does not turn the drop area into a fake button', async () => {
    const wrapper = await mountUpload()
    const area = wrapper.get('[role="group"]')
    expect(area.attributes('tabindex')).toBeUndefined()
    expect(area.element.tagName).toBe('DIV')
    expect(wrapper.findAll('button')).toHaveLength(1)
  })

  it('opens the native picker from the button', async () => {
    const wrapper = await mountUpload()
    let clicked = 0
    wrapper.get('input[type="file"]').element.addEventListener('click', () => {
      clicked += 1
    })
    await wrapper.get('button').trigger('click')
    expect(clicked).toBe(1)
  })

  it('emits select with accepted files, compared by extension case-insensitively', async () => {
    const wrapper = await mountUpload({ multiple: true })
    const pdf = makeFile('Прайс.PDF')
    const jpg = makeFile('scan.jpg')
    await chooseFiles(wrapper, [pdf, jpg])

    expect(wrapper.emitted('select')).toHaveLength(1)
    expect(wrapper.emitted('select')![0]).toEqual([[pdf, jpg]])
    expect(wrapper.emitted('reject')).toBeUndefined()
    expect(wrapper.find('[role="alert"]').exists()).toBe(false)
  })

  it('rejects a file with a wrong extension and says why', async () => {
    const wrapper = await mountUpload()
    const exe = makeFile('a.exe')
    await chooseFiles(wrapper, [exe])

    expect(wrapper.emitted('select')).toBeUndefined()
    expect(wrapper.emitted('reject')![0]).toEqual([[{ file: exe, reason: 'type' }]])
    const alert = wrapper.get('[role="alert"]')
    expect(alert.text()).toContain('a.exe')
    expect(alert.text()).toContain('тип файла не подходит')
  })

  it('rejects a file over the size limit and says why', async () => {
    const wrapper = await mountUpload()
    const big = makeFile('big.pdf', 11 * 1024 * 1024)
    await chooseFiles(wrapper, [big])

    expect(wrapper.emitted('select')).toBeUndefined()
    expect(wrapper.emitted('reject')![0]).toEqual([[{ file: big, reason: 'size' }]])
    expect(wrapper.get('[role="alert"]').text()).toContain('больше 10 МБ')
  })

  it('accepts a file exactly at the limit', async () => {
    const wrapper = await mountUpload()
    const edge = makeFile('edge.pdf', 10 * 1024 * 1024)
    await chooseFiles(wrapper, [edge])
    expect(wrapper.emitted('select')![0]).toEqual([[edge]])
  })

  it('splits a mixed selection into select and reject, then clears errors on the next valid pick', async () => {
    const wrapper = await mountUpload({ multiple: true })
    const good = makeFile('ok.png')
    const bad = makeFile('x.exe')
    await chooseFiles(wrapper, [good, bad])
    expect(wrapper.emitted('select')![0]).toEqual([[good]])
    expect(wrapper.emitted('reject')![0]).toEqual([[{ file: bad, reason: 'type' }]])
    expect(wrapper.find('[role="alert"]').exists()).toBe(true)

    await chooseFiles(wrapper, [makeFile('again.pdf')])
    expect(wrapper.find('[role="alert"]').exists()).toBe(false)
  })

  it('handles dropped files the same way and keeps one file for a single-file zone', async () => {
    const wrapper = await mountUpload()
    const first = makeFile('first.pdf')
    const second = makeFile('second.pdf')
    await dropFiles(wrapper, [first, second])
    expect(wrapper.emitted('select')![0]).toEqual([[first]])
  })

  it('highlights the area while a file is dragged over it', async () => {
    const wrapper = await mountUpload()
    const area = wrapper.get('[role="group"]')
    expect(area.classes()).toContain('border-line-strong')

    await area.trigger('dragenter')
    expect(area.classes()).toContain('border-action')
    expect(area.classes()).toContain('bg-tint')

    await area.trigger('dragleave')
    expect(area.classes()).toContain('border-line-strong')
  })

  it('ignores drops and disables the button when disabled', async () => {
    const wrapper = await mountUpload({ disabled: true })
    expect(wrapper.get('button').attributes('disabled')).toBeDefined()
    await dropFiles(wrapper, [makeFile('a.pdf')])
    expect(wrapper.emitted('select')).toBeUndefined()

    await wrapper.get('[role="group"]').trigger('dragenter')
    expect(wrapper.get('[role="group"]').classes()).not.toContain('border-action')
  })

  it('names the group by its label and the button text follows `multiple`', async () => {
    const wrapper = await mountUpload({ multiple: true })
    const group = wrapper.get('[role="group"]')
    const labelledBy = group.attributes('aria-labelledby')
    expect(labelledBy).toBeTruthy()
    expect(wrapper.get(`[id="${labelledBy}"]`).text()).toBe('Прайс-лист или счёт')
    expect(wrapper.get('button').text()).toBe('Выбрать файлы')
  })
})
