import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import { flushPromises } from '@vue/test-utils'
import OImageUpload from '~/components/domain/OImageUpload.vue'
import { ImageError } from '~/utils/image-compress'
import type { FileRef } from '~/utils/api-types-supplier'

const uploaded: FileRef = {
  id: 'file-1',
  name: 'photo.webp',
  contentType: 'image/webp',
  size: 1000,
  purpose: 'PRODUCT_IMAGE',
  status: 'READY',
  uploadedAt: '2026-11-19T08:00:00Z',
}

const makeFile = (name: string, type: string) => new File(['x'], name, { type })

type Props = Record<string, unknown>
const mountUpload = (props: Props = {}) =>
  mountSuspended(OImageUpload, { props: { upload: vi.fn(async () => uploaded), ...props } })
type Mounted = Awaited<ReturnType<typeof mountUpload>>

// happy-dom cannot drive a native file dialog: files arrive through the input's `change` or the zone's `drop`.
const choose = async (wrapper: Mounted, file: File) => {
  const input = wrapper.get('input[type="file"]')
  Object.defineProperty(input.element, 'files', { value: [file], configurable: true })
  await input.trigger('change')
  await flushPromises()
}

beforeEach(() => {
  URL.createObjectURL = vi.fn(() => 'blob:preview')
  URL.revokeObjectURL = vi.fn()
})
afterEach(() => {
  vi.restoreAllMocks()
})

describe('OImageUpload', () => {
  it('renders a real button next to a hidden file input that accepts only pictures', async () => {
    const wrapper = await mountUpload()
    const input = wrapper.get('input[type="file"]')
    expect(input.attributes('accept')).toBe('.jpg,.jpeg,.png,.webp')
    expect(input.classes()).toContain('hidden')
    expect(wrapper.get('button').text()).toBe('Выбрать фото')
    expect(wrapper.text()).toContain('2 МБ')
  })

  it('rejects a file that is not a picture and never uploads it', async () => {
    const upload = vi.fn(async () => uploaded)
    const wrapper = await mountUpload({ upload })
    await choose(wrapper, makeFile('prices.pdf', 'application/pdf'))

    expect(upload).not.toHaveBeenCalled()
    expect(wrapper.emitted('update:modelValue')).toBeUndefined()
    expect(wrapper.get('[role="alert"]').text()).toContain('Это не фото')
  })

  it('says so when the photo stays over 2 MB after compression', async () => {
    const upload = vi.fn(async () => uploaded)
    const prepare = vi.fn(async () => {
      throw new ImageError('tooLarge')
    })
    const wrapper = await mountUpload({ upload, prepare })
    await choose(wrapper, makeFile('huge.jpg', 'image/jpeg'))

    expect(upload).not.toHaveBeenCalled()
    expect(wrapper.get('[role="alert"]').text()).toContain('слишком тяжёлое')
    expect(wrapper.get('[role="alert"]').text()).toContain('2 МБ')
  })

  it('shows the server refusal of a file as a message, not as a stored value', async () => {
    const upload = vi.fn(async () => {
      throw Object.assign(new Error('too big'), { status: 413 })
    })
    const wrapper = await mountUpload({ upload, prepare: async (file: File) => file })
    await choose(wrapper, makeFile('a.png', 'image/png'))

    expect(wrapper.emitted('update:modelValue')).toBeUndefined()
    expect(wrapper.get('[role="alert"]').text()).toContain('слишком тяжёлое')
  })

  it('uploads the prepared file and emits the file reference with its id', async () => {
    const upload = vi.fn(async (_file: File) => uploaded)
    const prepared = makeFile('photo.webp', 'image/webp')
    const prepare = vi.fn(async (_file: File) => prepared)
    const wrapper = await mountUpload({ upload, prepare })
    const original = makeFile('IMG_1.jpg', 'image/jpeg')
    await choose(wrapper, original)

    expect(prepare).toHaveBeenCalledWith(original)
    expect(upload).toHaveBeenCalledWith(prepared)
    const emitted = wrapper.emitted('update:modelValue')!
    expect((emitted[0]![0] as FileRef).id).toBe('file-1')
    expect(wrapper.get('img').attributes('src')).toBe('blob:preview')
  })

  it('is busy while the file is on its way and tells the parent', async () => {
    let finish: (value: FileRef) => void = () => {}
    const upload = vi.fn(() => new Promise<FileRef>((resolve) => {
      finish = resolve
    }))
    const wrapper = await mountUpload({ upload, prepare: async (file: File) => file })
    await choose(wrapper, makeFile('a.png', 'image/png'))

    expect(wrapper.emitted('busy')!.at(-1)).toEqual([true])
    expect(wrapper.get('[role="group"]').attributes('aria-busy')).toBe('true')
    expect(wrapper.text()).toContain('Загружаем фото')

    finish(uploaded)
    await flushPromises()
    expect(wrapper.emitted('busy')!.at(-1)).toEqual([false])
    expect(wrapper.get('[role="group"]').attributes('aria-busy')).toBe('false')
  })

  it('lets the user remove the photo: the value becomes null', async () => {
    const wrapper = await mountUpload({ modelValue: uploaded })
    expect(wrapper.get('img').attributes('src')).toBe('/api/files/file-1/content')
    const remove = wrapper.findAll('button').find(button => button.text() === 'Убрать')!
    await remove.trigger('click')
    expect(wrapper.emitted('update:modelValue')![0]).toEqual([null])
  })

  it('takes a dropped picture the same way as a chosen one', async () => {
    const upload = vi.fn(async (_file: File) => uploaded)
    const wrapper = await mountUpload({ upload, prepare: async (file: File) => file })
    await wrapper.get('[role="group"]').trigger('drop', { dataTransfer: { files: [makeFile('drop.png', 'image/png')] } })
    await flushPromises()
    expect(upload).toHaveBeenCalledTimes(1)
  })
})
