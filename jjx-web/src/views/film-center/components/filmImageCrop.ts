export interface CropRect { x: number; y: number; width: number; height: number }
export interface FilmCropResult {
  rowKey: number | string
  source: string
  image: string
  rect: CropRect
}

export function clampCrop(rect: CropRect, imageWidth: number, imageHeight: number): CropRect {
  const integer = (value: number) => Number.isFinite(value) ? Math.round(value) : 0
  const x = Math.max(0, Math.min(imageWidth, integer(rect.x)))
  const y = Math.max(0, Math.min(imageHeight, integer(rect.y)))
  return {
    x, y,
    width: Math.max(0, Math.min(imageWidth - x, integer(rect.width))),
    height: Math.max(0, Math.min(imageHeight - y, integer(rect.height))),
  }
}

/** 从原图读像素到一个全新 canvas；不向母图或展示用画布回写裁剪结果。 */
export function cropToDataUrl(image: HTMLImageElement, rect: CropRect): string {
  const bounded = clampCrop(rect, image.naturalWidth, image.naturalHeight)
  if (!bounded.width || !bounded.height) throw new Error('请先框选有效区域')
  const output = document.createElement('canvas')
  output.width = bounded.width
  output.height = bounded.height
  const context = output.getContext('2d')
  if (!context) throw new Error('浏览器不支持图片裁剪')
  context.drawImage(image, bounded.x, bounded.y, bounded.width, bounded.height, 0, 0, bounded.width, bounded.height)
  const result = output.toDataURL('image/png')
  if (!result.startsWith('data:image/png;base64,')) throw new Error('图片裁剪失败，请缩小选区后重试')
  return result
}
