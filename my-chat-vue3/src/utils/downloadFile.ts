/** 浏览器文件下载辅助：文本导出与 base64 二进制导出共用。 */

/** 下载 UTF-8 文本文件。 */
export function downloadTextFile(filename: string, content: string, contentType = 'text/plain;charset=utf-8') {
  downloadBlob(filename, new Blob([content], { type: contentType }))
}

/** 下载服务端返回的 base64 二进制文件（例如 ZIP 打包的 CSV）。 */
export function downloadBase64File(filename: string, base64: string, contentType: string) {
  const binary = atob(base64)
  const bytes = new Uint8Array(binary.length)
  for (let i = 0; i < binary.length; i += 1) {
    bytes[i] = binary.charCodeAt(i)
  }
  downloadBlob(filename, new Blob([bytes], { type: contentType }))
}

function downloadBlob(filename: string, blob: Blob) {
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = filename
  document.body.appendChild(link)
  link.click()
  link.remove()
  URL.revokeObjectURL(url)
}
