/** 角色头像：本地选择图片后居中裁剪为方形并压缩成 data URL，保存到角色卡 avatarUrl。 */

const ALLOWED_TYPES = ['image/png', 'image/jpeg', 'image/webp']
const MAX_FILE_BYTES = 5 * 1024 * 1024
const AVATAR_SIZE = 192

/** FileReader 读取为 data URL。 */
function readAsDataUrl(file: File): Promise<string> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader()
    reader.onload = () => resolve(String(reader.result || ''))
    reader.onerror = () => reject(new Error('读取图片失败'))
    reader.readAsDataURL(file)
  })
}

/** 加载图片并等待解码。 */
function loadImage(src: string): Promise<HTMLImageElement> {
  return new Promise((resolve, reject) => {
    const image = new Image()
    image.onload = () => resolve(image)
    image.onerror = () => reject(new Error('图片解码失败，请更换图片'))
    image.src = src
  })
}

/** 选择并裁剪头像；输出 WebP（不支持时回退 JPEG）data URL。 */
export async function fileToAvatarDataUrl(file: File): Promise<string> {
  if (!ALLOWED_TYPES.includes(file.type)) {
    throw new Error('仅支持 PNG / JPG / WebP 图片')
  }
  if (file.size > MAX_FILE_BYTES) {
    throw new Error('图片不能超过 5MB')
  }
  const source = await readAsDataUrl(file)
  const image = await loadImage(source)
  const width = image.naturalWidth
  const height = image.naturalHeight
  const side = Math.min(width, height)
  if (!side) {
    throw new Error('无法读取图片尺寸')
  }
  const canvas = document.createElement('canvas')
  canvas.width = AVATAR_SIZE
  canvas.height = AVATAR_SIZE
  const context = canvas.getContext('2d')
  if (!context) {
    throw new Error('当前浏览器不支持图片裁剪')
  }
  context.imageSmoothingEnabled = true
  context.imageSmoothingQuality = 'high'
  context.drawImage(
    image,
    (width - side) / 2,
    (height - side) / 2,
    side,
    side,
    0,
    0,
    AVATAR_SIZE,
    AVATAR_SIZE,
  )
  const webp = canvas.toDataURL('image/webp', 0.84)
  if (webp.startsWith('data:image/webp')) {
    return webp
  }
  return canvas.toDataURL('image/jpeg', 0.86)
}
