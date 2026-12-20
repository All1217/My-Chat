/** 角色头像工具：校验/读取图片，并把用户手动裁剪的区域输出为方形 data URL。 */

const ALLOWED_TYPES = ['image/png', 'image/jpeg', 'image/webp']
const MAX_FILE_BYTES = 5 * 1024 * 1024
export const AVATAR_OUTPUT_SIZE = 192

/** 校验头像文件类型与大小。 */
export function validateAvatarFile(file: File): void {
  if (!ALLOWED_TYPES.includes(file.type)) {
    throw new Error('仅支持 PNG / JPG / WebP 图片')
  }
  if (file.size > MAX_FILE_BYTES) {
    throw new Error('图片不能超过 5MB')
  }
}

/** 读取本地图片为 data URL，供裁剪弹窗展示原图。 */
export function readAvatarSource(file: File): Promise<string> {
  validateAvatarFile(file)
  return new Promise((resolve, reject) => {
    const reader = new FileReader()
    reader.onload = () => resolve(String(reader.result || ''))
    reader.onerror = () => reject(new Error('读取图片失败'))
    reader.readAsDataURL(file)
  })
}

/** 把已裁剪的图片区域缩放到 192×192，输出 WebP（不支持时回退 JPEG）data URL。 */
export function cropAvatarDataUrl(
  image: CanvasImageSource,
  sx: number,
  sy: number,
  sw: number,
  sh: number,
): string {
  const canvas = document.createElement('canvas')
  canvas.width = AVATAR_OUTPUT_SIZE
  canvas.height = AVATAR_OUTPUT_SIZE
  const context = canvas.getContext('2d')
  if (!context) {
    throw new Error('当前浏览器不支持图片裁剪')
  }
  context.imageSmoothingEnabled = true
  context.imageSmoothingQuality = 'high'
  context.drawImage(image, sx, sy, sw, sh, 0, 0, AVATAR_OUTPUT_SIZE, AVATAR_OUTPUT_SIZE)
  const webp = canvas.toDataURL('image/webp', 0.84)
  if (webp.startsWith('data:image/webp')) {
    return webp
  }
  return canvas.toDataURL('image/jpeg', 0.86)
}
