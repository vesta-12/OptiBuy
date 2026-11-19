/**
 * Client-side preparation of a product photo (D-32, docs/api/07-files.md): the picture is scaled down to
 * 1600 px on the longest side and re-encoded (WEBP, or JPEG where the browser cannot write WEBP) so it
 * fits the 2 MB limit. A convenience for the user only: the server re-checks the type by content and the size.
 * A photo that is already small enough is sent as it is.
 */
export const IMAGE_MAX_SIDE = 1600
export const IMAGE_MAX_BYTES = 2 * 1024 * 1024
export const IMAGE_TYPES = ['image/jpeg', 'image/png', 'image/webp'] as const
export const IMAGE_ACCEPT = '.jpg,.jpeg,.png,.webp'
const QUALITIES = [0.85, 0.7, 0.55]

export type ImageProblem = 'notImage' | 'tooLarge'

export class ImageError extends Error {
  readonly problem: ImageProblem

  constructor(problem: ImageProblem) {
    super(problem)
    this.name = 'ImageError'
    this.problem = problem
  }
}

/** Size that fits `max` px on the longest side, keeping the proportions; never enlarges. */
export const fitWithin = (width: number, height: number, max: number = IMAGE_MAX_SIDE): { width: number, height: number } => {
  const longest = Math.max(width, height)
  if (longest <= max) {
    return { width, height }
  }
  const scale = max / longest
  return { width: Math.max(1, Math.round(width * scale)), height: Math.max(1, Math.round(height * scale)) }
}

const isAllowedType = (type: string): boolean => (IMAGE_TYPES as readonly string[]).includes(type)

const withExtension = (name: string, extension: string): string => `${name.replace(/\.[^./\\]+$/, '') || 'photo'}.${extension}`

const toBlob = (canvas: HTMLCanvasElement, type: string, quality: number): Promise<Blob | null> =>
  new Promise(resolve => canvas.toBlob(resolve, type, quality))

type Decoded = { source: CanvasImageSource, width: number, height: number, release: () => void }

const decode = async (file: File): Promise<Decoded> => {
  try {
    if (typeof createImageBitmap === 'function') {
      const bitmap = await createImageBitmap(file)
      return { source: bitmap, width: bitmap.width, height: bitmap.height, release: () => bitmap.close() }
    }
    const url = URL.createObjectURL(file)
    const image = new Image()
    image.src = url
    await image.decode()
    return { source: image, width: image.naturalWidth, height: image.naturalHeight, release: () => URL.revokeObjectURL(url) }
  }
  catch {
    // The bytes are not a picture even though the name or type claims it.
    throw new ImageError('notImage')
  }
}

/**
 * Returns the file to upload. Throws `ImageError('notImage')` for something that is not a JPG/PNG/WEBP picture
 * and `ImageError('tooLarge')` when even the strongest compression stays above 2 MB.
 */
export const prepareProductImage = async (file: File): Promise<File> => {
  if (!isAllowedType(file.type)) {
    throw new ImageError('notImage')
  }
  const decoded = await decode(file)
  try {
    const target = fitWithin(decoded.width, decoded.height)
    const resized = target.width !== decoded.width || target.height !== decoded.height
    if (!resized && file.size <= IMAGE_MAX_BYTES) {
      return file
    }
    const canvas = document.createElement('canvas')
    canvas.width = target.width
    canvas.height = target.height
    const context = canvas.getContext('2d')
    if (!context) {
      throw new ImageError('notImage')
    }
    // JPEG has no transparency: a white background keeps transparent PNG logos readable.
    context.fillStyle = 'white'
    context.fillRect(0, 0, target.width, target.height)
    context.drawImage(decoded.source, 0, 0, target.width, target.height)

    for (const quality of QUALITIES) {
      let blob = await toBlob(canvas, 'image/webp', quality)
      if (!blob || blob.type !== 'image/webp') {
        blob = await toBlob(canvas, 'image/jpeg', quality)
      }
      if (blob && blob.size <= IMAGE_MAX_BYTES) {
        return new File([blob], withExtension(file.name, blob.type === 'image/webp' ? 'webp' : 'jpg'), { type: blob.type })
      }
    }
    throw new ImageError('tooLarge')
  }
  finally {
    decoded.release()
  }
}
