import { effectScope } from 'vue'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { usePolling } from '../usePolling'

describe('usePolling', () => {
  let scope
  let read
  let proceed
  let polling
  let hidden

  beforeEach(() => {
    vi.useFakeTimers()
    hidden = false
    vi.spyOn(document, 'hidden', 'get').mockImplementation(() => hidden)
    proceed = true
    read = vi.fn(async () => {})
    scope = effectScope()
    polling = scope.run(() => usePolling(read, () => proceed))
  })

  afterEach(() => {
    scope.stop()
    vi.restoreAllMocks()
    vi.useRealTimers()
  })

  const wait = (ms) => vi.advanceTimersByTimeAsync(ms)

  function setHidden(value) {
    hidden = value
    document.dispatchEvent(new Event('visibilitychange'))
  }

  it('每次讀取完成後隔 5 秒再讀取，不需要繼續時停止', async () => {
    await polling.refresh()
    expect(polling.active.value).toBe(true)
    await wait(4999)
    expect(read).toHaveBeenCalledTimes(1)
    await wait(1)
    expect(read).toHaveBeenCalledTimes(2)
    proceed = false
    await wait(5000)
    expect(read).toHaveBeenCalledTimes(3)
    expect(polling.active.value).toBe(false)
    await wait(60_000)
    expect(read).toHaveBeenCalledTimes(3)
  })

  it('讀取較久時不重疊', async () => {
    let respond
    read.mockImplementation(() => new Promise((resolve) => (respond = resolve)))
    polling.refresh()
    await wait(60_000)
    expect(read).toHaveBeenCalledTimes(1)
    respond()
    await wait(5000)
    expect(read).toHaveBeenCalledTimes(2)
  })

  it('分頁在背景時暫停，回到前景立即讀取', async () => {
    await polling.refresh()
    setHidden(true)
    await wait(60_000)
    expect(read).toHaveBeenCalledTimes(1)
    setHidden(false)
    await wait(0)
    expect(read).toHaveBeenCalledTimes(2)
    await wait(5000)
    expect(read).toHaveBeenCalledTimes(3)
  })

  it('暫停時作廢還沒回來的讀取，繼續後再開始', async () => {
    let respond
    let isCurrent
    read.mockImplementationOnce((check) => {
      isCurrent = check
      return new Promise((resolve) => (respond = resolve))
    })
    polling.refresh()
    polling.pause()
    expect(isCurrent()).toBe(false)
    respond()
    await wait(60_000)
    setHidden(false)
    await wait(0)
    expect(read).toHaveBeenCalledTimes(1)
    polling.resume()
    await wait(5000)
    expect(read).toHaveBeenCalledTimes(2)
  })

  it('離開畫面後停止，還沒回來的讀取也作廢', async () => {
    let isCurrent
    read.mockImplementation(async (check) => (isCurrent = check))
    await polling.refresh()
    scope.stop()
    expect(isCurrent()).toBe(false)
    await wait(60_000)
    setHidden(false)
    await wait(5000)
    expect(read).toHaveBeenCalledTimes(1)
  })
})
