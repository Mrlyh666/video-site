import { describe, it, expect, beforeEach, vi } from 'vitest'
import {
  BG_DB_NAME,
  BG_STORE,
  BG_MAX_BYTES,
  BG_MAX_SIDE,
  BG_JPEG_QUALITY,
  openBgDb,
  saveBgImage,
  loadBgImage,
  deleteBgImage,
  compressImage,
  revokeBgUrl
} from '../appearanceBg'

/** jsdom 没有 IndexedDB：做一个 Map 支撑的最小假实现。
 *  只覆盖 appearanceBg.js 用到的 request / transaction / objectStore 表面。 */
function createFakeIdbFactory() {
  const data = new Map()
  const writtenKeys = []

  function makeRequest(settle) {
    const req = { result: undefined, error: null, onsuccess: null, onerror: null, onupgradeneeded: null }
    queueMicrotask(() => {
      try {
        req.result = settle()
      } catch (err) {
        req.error = err
        req.onerror?.({ target: req })
        return
      }
      req.onsuccess?.({ target: req })
    })
    return req
  }

  const store = {
    put(value, key) {
      writtenKeys.push(key)
      data.set(key, value)
      return makeRequest(() => key)
    },
    get(key) {
      return makeRequest(() => (data.has(key) ? data.get(key) : undefined))
    },
    delete(key) {
      data.delete(key)
      return makeRequest(() => undefined)
    }
  }

  const db = {
    close: vi.fn(),
    objectStoreNames: { contains: () => true },
    createObjectStore(name) {
      return name === BG_STORE ? store : null
    },
    transaction() {
      const tx = { objectStore: () => store, error: null, onerror: null, oncomplete: null }
      // 真实 IDB 里事务在所有请求成功后才 complete：多排一层微任务保证时序
      queueMicrotask(() => {
        queueMicrotask(() => tx.oncomplete?.({ target: tx }))
      })
      return tx
    }
  }

  const openCalls = []
  const factory = {
    __data: data,
    __writtenKeys: writtenKeys,
    __openCalls: openCalls,
    open(name, version) {
      openCalls.push({ name, version })
      const req = { result: undefined, error: null, onsuccess: null, onerror: null, onupgradeneeded: null }
      queueMicrotask(() => {
        try {
          req.result = db
          req.onupgradeneeded?.({ target: req })
          if (name !== BG_DB_NAME) throw new Error('wrong db name')
        } catch (err) {
          req.error = err
          req.onerror?.({ target: req })
          return
        }
        req.onsuccess?.({ target: req })
      })
      return req
    }
  }
  return factory
}

const PNG_BLOB = () => new Blob([new Uint8Array([0x89, 0x50, 0x4e, 0x47])], { type: 'image/png' })

describe('appearanceBg 常量', () => {
  it('导出存储与压缩上限常量', () => {
    expect(BG_DB_NAME).toBe('appearance-bg')
    expect(BG_STORE).toBe('images')
    expect(BG_MAX_BYTES).toBe(20 * 1024 * 1024)
    expect(BG_MAX_SIDE).toBe(1920)
    expect(BG_JPEG_QUALITY).toBe(0.82)
  })
})

describe('appearanceBg IndexedDB 存取', () => {
  let idbFactory
  beforeEach(() => {
    idbFactory = createFakeIdbFactory()
  })

  it('openBgDb 打开名为 appearance-bg 的库', async () => {
    const db = await openBgDb(idbFactory)
    expect(db).toBeTruthy()
    expect(db.close).not.toHaveBeenCalled()
  })

  it('openBgDb 以显式版本号 1 打开库', async () => {
    await openBgDb(idbFactory)
    expect(idbFactory.__openCalls).toEqual([{ name: BG_DB_NAME, version: 1 }])
  })

  it('openBgDb 没有 IndexedDB 时拒绝，错误包含 IndexedDB 不可用', async () => {
    await expect(openBgDb(undefined)).rejects.toThrow(/IndexedDB 不可用/)
  })

  it('saveBgImage 后 loadBgImage 能取回同一个 Blob', async () => {
    const blob = PNG_BLOB()
    const id = await saveBgImage(blob, idbFactory)
    expect(typeof id).toBe('string')
    expect(id.length).toBeGreaterThan(0)
    const loaded = await loadBgImage(id, idbFactory)
    expect(loaded).toBe(blob)
  })

  it('saveBgImage 记录写入的主键', async () => {
    const id = await saveBgImage(PNG_BLOB(), idbFactory)
    expect(idbFactory.__writtenKeys).toContain(id)
  })

  it('deleteBgImage 之后 loadBgImage 返回 null', async () => {
    const id = await saveBgImage(PNG_BLOB(), idbFactory)
    await deleteBgImage(id, idbFactory)
    await expect(loadBgImage(id, idbFactory)).resolves.toBeNull()
  })

  it('loadBgImage 空主键直接返回 null（不碰数据库）', async () => {
    await expect(loadBgImage('', idbFactory)).resolves.toBeNull()
  })

  it('loadBgImage 不存在的主键返回 null', async () => {
    await expect(loadBgImage('missing', idbFactory)).resolves.toBeNull()
  })

  it('saveBgImage 超过 BG_MAX_BYTES 拒绝，错误包含 20MB，且不写库', async () => {
    const tooBig = new Blob([new Uint8Array(BG_MAX_BYTES + 1)], { type: 'image/png' })
    await expect(saveBgImage(tooBig, idbFactory)).rejects.toThrow(/20MB/)
    expect(idbFactory.__writtenKeys).toEqual([])
  })
})

describe('compressImage', () => {
  /** jsdom 没有 createImageBitmap / OffscreenCanvas：注入可断言的假实现 */
  let canvases
  let bitmap

  class FakeOffscreenCanvas {
    constructor(width, height) {
      this.width = width
      this.height = height
      this.contexts = []
      canvases.push(this)
    }
    getContext() {
      const ctx = { drawImage: vi.fn() }
      this.contexts.push(ctx)
      return ctx
    }
    convertToBlob = vi.fn(async () => new Blob([new Uint8Array([0xff, 0xd8])], { type: 'image/jpeg' }))
  }

  beforeEach(() => {
    canvases = []
    bitmap = { width: 100, height: 50, close: vi.fn() }
    globalThis.createImageBitmap = vi.fn(async () => bitmap)
    globalThis.OffscreenCanvas = FakeOffscreenCanvas
  })

  it('非图片文件拒绝，错误包含 不是图片', async () => {
    const file = new Blob(['plain'], { type: 'text/plain' })
    file.name = 'a.txt'
    await expect(compressImage(file)).rejects.toThrow(/不是图片/)
  })

  it('超过 BG_MAX_BYTES 的图片拒绝，错误包含 20MB', async () => {
    const file = new Blob([new Uint8Array(BG_MAX_BYTES + 1)], { type: 'image/png' })
    file.name = 'big.png'
    await expect(compressImage(file)).rejects.toThrow(/20MB/)
  })

  it('小图不缩放，导出 image/jpeg 且质量为 BG_JPEG_QUALITY', async () => {
    const file = new Blob([new Uint8Array([1, 2, 3])], { type: 'image/png' })
    file.name = 'small.png'
    const out = await compressImage(file)
    expect(out).toBeInstanceOf(Blob)
    expect(out.type).toBe('image/jpeg')
    expect(canvases).toHaveLength(1)
    expect(canvases[0].width).toBe(100)
    expect(canvases[0].height).toBe(50)
    expect(canvases[0].convertToBlob).toHaveBeenCalledWith({ type: 'image/jpeg', quality: BG_JPEG_QUALITY })
    expect(bitmap.close).toHaveBeenCalled()
  })

  it('超大图按 BG_MAX_SIDE 等比缩小', async () => {
    bitmap.width = 3840
    bitmap.height = 2160
    const file = new Blob([new Uint8Array([1, 2, 3])], { type: 'image/jpeg' })
    file.name = 'huge.jpg'
    await compressImage(file)
    expect(canvases).toHaveLength(1)
    expect(canvases[0].width).toBe(BG_MAX_SIDE)
    expect(canvases[0].height).toBe(1080)
  })
})

describe('revokeBgUrl', () => {
  /** jsdom 没有 revokeObjectURL：先补一个可 spy 的存根 */
  function stubRevoke() {
    if (typeof URL.revokeObjectURL !== 'function') {
      URL.revokeObjectURL = () => {}
    }
    return vi.spyOn(URL, 'revokeObjectURL').mockImplementation(() => {})
  }

  it('调用 URL.revokeObjectURL 释放地址', () => {
    const spy = stubRevoke()
    revokeBgUrl('blob:https://example.com/abc')
    expect(spy).toHaveBeenCalledWith('blob:https://example.com/abc')
    spy.mockRestore()
  })

  it('空值不抛错也不调用', () => {
    const spy = stubRevoke()
    expect(() => revokeBgUrl(null)).not.toThrow()
    expect(() => revokeBgUrl('')).not.toThrow()
    expect(spy).not.toHaveBeenCalled()
    spy.mockRestore()
  })
})
