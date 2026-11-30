import { describe, it, expect } from 'vitest'
import { mapWithLimit, revokeObjectUrls } from './image-batch'

describe('image-batch', () => {
  it('mapWithLimit 保持结果顺序', async () => {
    const items = [30, 20, 10, 5]
    const result = await mapWithLimit(items, 2, async (ms, i) => {
      await new Promise(resolve => setTimeout(resolve, ms))
      return `r${i}`
    })
    expect(result).toEqual(['r0', 'r1', 'r2', 'r3'])
  })

  it('mapWithLimit 同时执行数不超过 limit', async () => {
    let running = 0
    let peak = 0
    const items = [1, 2, 3, 4, 5, 6, 7]
    await mapWithLimit(items, 3, async () => {
      running += 1
      peak = Math.max(peak, running)
      await new Promise(resolve => setTimeout(resolve, 5))
      running -= 1
      return true
    })
    expect(peak).toBeLessThanOrEqual(3)
  })

  it('单张失败返回空串，不阻断其他图片', async () => {
    const result = await mapWithLimit([1, 2, 3], 2, async v => {
      if (v === 2) throw new Error('download failed')
      return `ok${v}`
    })
    expect(result).toEqual(['ok1', '', 'ok3'])
  })

  it('空列表直接返回空数组', async () => {
    expect(await mapWithLimit(null, 3, async () => 'x')).toEqual([])
  })

  it('revokeObjectUrls 只释放 blob: 地址且不抛异常', () => {
    const revoked = []
    const original = globalThis.URL.revokeObjectURL
    globalThis.URL.revokeObjectURL = url => revoked.push(url)
    try {
      revokeObjectUrls(['blob:http://x/1', '/api/files/a.jpg', null, 'blob:http://x/2'])
      expect(revoked).toEqual(['blob:http://x/1', 'blob:http://x/2'])
      expect(() => revokeObjectUrls(null)).not.toThrow()
    } finally {
      globalThis.URL.revokeObjectURL = original
    }
  })
})
