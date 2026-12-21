/**
 * 背景图本机存储与压缩（ch29 Task 6）。
 *
 * IndexedDB 只存本机，不上传服务器；所有 IO 函数都接受可注入的
 * `idbFactory`（默认 globalThis.indexedDB），jsdom 测试用假实现注入。
 */

export const BG_DB_NAME = 'appearance-bg'
export const BG_STORE = 'images'
export const BG_MAX_BYTES = 20 * 1024 * 1024
export const BG_MAX_SIDE = 1920
export const BG_JPEG_QUALITY = 0.82

function sizeMb(size) {
  return (size / 1024 / 1024).toFixed(1)
}

/** 把底层错误统一包成带“IndexedDB 不可用”字样的错误，便于上层提示。 */
function wrapUnavailable(err) {
  if (err && typeof err.message === 'string' && err.message.includes('IndexedDB 不可用')) return err
  return new Error(`IndexedDB 不可用，背景图无法保存：${err?.message || err || '未知错误'}`)
}

/**
 * 打开（必要时创建）背景图库。
 * @param {IDBFactory} [idbFactory] 可注入的 indexedDB 工厂
 * @returns {Promise<IDBDatabase>}
 */
export function openBgDb(idbFactory = globalThis.indexedDB) {
  return new Promise((resolve, reject) => {
    if (!idbFactory || typeof idbFactory.open !== 'function') {
      reject(new Error('IndexedDB 不可用，背景图功能无法使用'))
      return
    }
    let req
    try {
      // 显式版本号 1：给将来升级 store 结构留版本管理抓手
      req = idbFactory.open(BG_DB_NAME, 1)
    } catch (err) {
      reject(wrapUnavailable(err))
      return
    }
    req.onupgradeneeded = (event) => {
      const db = event.target.result
      if (db.objectStoreNames && !db.objectStoreNames.contains(BG_STORE)) {
        db.createObjectStore(BG_STORE)
      }
    }
    req.onsuccess = () => resolve(req.result)
    req.onerror = () => reject(wrapUnavailable(req.error))
  })
}

/**
 * 打开库 → 开事务 → 执行 store 操作 → 等事务完成，统一收口 close。
 * @param {IDBFactory} idbFactory
 * @param {IDBTransactionMode} mode
 * @param {(store: IDBObjectStore) => IDBRequest} operate
 */
function runStoreOp(idbFactory, mode, operate) {
  return openBgDb(idbFactory).then(
    (db) =>
      new Promise((resolve, reject) => {
        let settled = false
        const finish = (fn, value) => {
          if (settled) return
          settled = true
          try {
            db.close?.()
          } catch {
            /* 关闭失败不影响结果 */
          }
          fn(value)
        }
        let tx
        try {
          tx = db.transaction(BG_STORE, mode)
        } catch (err) {
          finish(reject, wrapUnavailable(err))
          return
        }
        let request
        try {
          request = operate(tx.objectStore(BG_STORE))
        } catch (err) {
          finish(reject, err)
          return
        }
        tx.oncomplete = () => finish(resolve, request?.result)
        tx.onerror = () => finish(reject, wrapUnavailable(tx.error))
        tx.onabort = () => finish(reject, wrapUnavailable(tx.error || new Error('事务被中止')))
        if (request) {
          request.onerror = () => finish(reject, wrapUnavailable(request.error))
        }
      })
  )
}

/**
 * 保存背景图 Blob，返回本机主键。
 * @param {Blob} blob
 * @param {IDBFactory} [idbFactory]
 * @returns {Promise<string>}
 */
export async function saveBgImage(blob, idbFactory = globalThis.indexedDB) {
  if (!blob) throw new Error('背景图内容为空，请重新选择')
  if (blob.size > BG_MAX_BYTES) {
    throw new Error(`背景图不能超过 20MB（当前 ${sizeMb(blob.size)}MB），请换一张更小的图片`)
  }
  const id = `bg_${Date.now().toString(36)}_${Math.random().toString(36).slice(2, 10)}`
  await runStoreOp(idbFactory, 'readwrite', (store) => store.put(blob, id))
  return id
}

/**
 * 读取背景图，不存在时返回 null。
 * @param {string} id
 * @param {IDBFactory} [idbFactory]
 * @returns {Promise<Blob|null>}
 */
export async function loadBgImage(id, idbFactory = globalThis.indexedDB) {
  if (typeof id !== 'string' || !id) return null
  const result = await runStoreOp(idbFactory, 'readonly', (store) => store.get(id))
  return result ?? null
}

/**
 * 删除背景图；主键为空时静默跳过。
 * @param {string} id
 * @param {IDBFactory} [idbFactory]
 * @returns {Promise<void>}
 */
export async function deleteBgImage(id, idbFactory = globalThis.indexedDB) {
  if (typeof id !== 'string' || !id) return
  await runStoreOp(idbFactory, 'readwrite', (store) => store.delete(id))
}

/** 解码图片源：优先 createImageBitmap，旧环境退回 Image + objectURL。 */
function decodeImageSource(file) {
  if (typeof createImageBitmap === 'function') {
    return Promise.resolve(createImageBitmap(file))
  }
  const url = URL.createObjectURL(file)
  return new Promise((resolve, reject) => {
    const img = new Image()
    img.onload = () => resolve(img)
    img.onerror = () => reject(new Error('图片解码失败，请换一张图片'))
    img.src = url
  }).finally(() => revokeBgUrl(url))
}

function createCanvas(width, height) {
  if (typeof OffscreenCanvas === 'function') {
    try {
      const offscreen = new OffscreenCanvas(width, height)
      if (offscreen.getContext('2d')) return offscreen
    } catch {
      /* 落到 DOM canvas 兜底 */
    }
  }
  const canvas = document.createElement('canvas')
  canvas.width = width
  canvas.height = height
  return canvas
}

function canvasToBlob(canvas, quality) {
  if (typeof canvas.convertToBlob === 'function') {
    return canvas.convertToBlob({ type: 'image/jpeg', quality })
  }
  return new Promise((resolve, reject) => {
    canvas.toBlob((blob) => {
      if (blob) resolve(blob)
      else reject(new Error('图片压缩失败，请换一张图片'))
    }, 'image/jpeg', quality)
  })
}

/**
 * 把用户选择的图片压成不超过 BG_MAX_SIDE 边长的 JPEG。
 * @param {File|Blob} file
 * @param {{ maxSide?: number, quality?: number }} [options]
 * @returns {Promise<Blob>}
 */
export async function compressImage(file, { maxSide = BG_MAX_SIDE, quality = BG_JPEG_QUALITY } = {}) {
  if (!file || typeof file.type !== 'string' || !file.type.startsWith('image/')) {
    throw new Error('只能选择图片文件（不是图片），请重新选择')
  }
  if (file.size > BG_MAX_BYTES) {
    throw new Error(`图片不能超过 20MB（当前 ${sizeMb(file.size)}MB），请换一张更小的图片`)
  }
  const source = await decodeImageSource(file)
  // ImageBitmap 用 width/height，HTMLImageElement 兜底时用 naturalWidth/naturalHeight
  const srcWidth = source.naturalWidth || source.width
  const srcHeight = source.naturalHeight || source.height
  const scale = Math.min(1, maxSide / Math.max(srcWidth, srcHeight))
  const width = Math.max(1, Math.round(srcWidth * scale))
  const height = Math.max(1, Math.round(srcHeight * scale))
  const canvas = createCanvas(width, height)
  const ctx = canvas.getContext('2d')
  ctx.drawImage(source, 0, 0, width, height)
  source.close?.()
  return canvasToBlob(canvas, quality)
}

/** 释放 objectURL；空值静默跳过。 */
export function revokeBgUrl(url) {
  if (!url) return
  if (typeof URL === 'undefined' || typeof URL.revokeObjectURL !== 'function') return
  try {
    URL.revokeObjectURL(url)
  } catch {
    /* 释放失败不影响主流程 */
  }
}
