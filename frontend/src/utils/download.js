/** 下載需要 Authorization header，因此先取得檔案，再以暫時的網址觸發瀏覽器下載。 */
export function saveFile(blob, filename) {
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = filename
  document.body.append(link)
  link.click()
  link.remove()
  // 瀏覽器開始下載後才能釋放
  setTimeout(() => URL.revokeObjectURL(url), 10_000)
}
