/**
 * 工程图片缩略图（任务 dev-20261205-023）：前端降采样 + IndexedDB 本地缓存。
 *
 * 背景：附件下载接口返回 Cache-Control: no-store，页面缩略图直接用原图
 * （库内最大 4.9MB / 6142×8758）。一屏 12 张缩略图加 1 张预览，解码内存可达 GiB 级，
 * 表现为切页、切产品、拖动预览时明显卡顿。
 *
 * 做法：按 attachmentId + 目标宽度生成 JPEG 缩略图，写 IndexedDB；页面只渲染缩略图。
 * 翻页/切产品/重开弹窗命中本地缓存后 0 请求、0 解码。生成失败（浏览器不支持
 * createImageBitmap、非图片、取流失败）回退原图 URL，功能不回退。
 */
import { reactive } from 'vue'
import request from '@/utils/request'
import { attachmentApi } from '@/api/system/attachment'

const DB_NAME = 'jjx-image-thumbs'
const DB_VERSION = 1
const STORE = 'thumbs'
/** 同时解码的图片数：大图解码是主线程长任务，串行度低一点避免连续掉帧。 */
const CONCURRENCY = 2
/** 内存里保留的 objectURL 上限（每个约 20-40KB）。 */
const MEMORY_LIMIT = 160
const JPEG_QUALITY = 0.82

type QueueItem = { run: () => void }

const memory = new Map<string, string>()
const pending = new Map<string, Promise<string>>()
const queue: QueueItem[] = []
let running = 0
let dbPromise: Promise<IDBDatabase | null> | null = null

function keyOf(attachmentId: number, width: number) {
  return `${attachmentId}@${width}`
}

function originalUrl(attachmentId: number) {
  return attachmentApi.downloadUrl(attachmentId)
}

function openDb(): Promise<IDBDatabase | null> {
  if (dbPromise) return dbPromise
  dbPromise = new Promise((resolve) => {
    if (typeof indexedDB === 'undefined') {
      resolve(null)
      return
    }
    try {
      const handle = indexedDB.open(DB_NAME, DB_VERSION)
      handle.onupgradeneeded = () => {
        const db = handle.result
        if (!db.objectStoreNames.contains(STORE)) db.createObjectStore(STORE)
      }
      handle.onsuccess = () => resolve(handle.result)
      handle.onerror = () => resolve(null)
    } catch {
      resolve(null)
    }
  })
  return dbPromise
}

async function readCache(key: string): Promise<Blob | null> {
  const db = await openDb()
  if (!db) return null
  return new Promise((resolve) => {
    try {
      const request = db.transaction(STORE, 'readonly').objectStore(STORE).get(key)
      request.onsuccess = () => resolve(request.result instanceof Blob ? request.result : null)
      request.onerror = () => resolve(null)
    } catch {
      resolve(null)
    }
  })
}

async function writeCache(key: string, blob: Blob): Promise<void> {
  const db = await openDb()
  if (!db) return
  return new Promise((resolve) => {
    try {
      const tx = db.transaction(STORE, 'readwrite')
      tx.objectStore(STORE).put(blob, key)
      tx.oncomplete = () => resolve()
      tx.onerror = () => resolve()
    } catch {
      resolve()
    }
  })
}

/** 记住 objectURL；超出上限按最久未用淘汰并释放。 */
function remember(key: string, url: string): string {
  memory.delete(key)
  memory.set(key, url)
  while (memory.size > MEMORY_LIMIT) {
    const oldest = memory.keys().next().value as string | undefined
    if (!oldest) break
    const stale = memory.get(oldest)
    memory.delete(oldest)
    if (stale && stale.startsWith('blob:')) URL.revokeObjectURL(stale)
  }
  return url
}

/** 简单并发闸门：同一时刻最多 CONCURRENCY 个任务在跑。 */
function schedule<T>(job: () => Promise<T>): Promise<T> {
  return new Promise<T>((resolve, reject) => {
    const run = () => {
      running += 1
      job()
        .then((value) => resolve(value))
        .catch((cause) => reject(cause))
        .finally(() => {
          running -= 1
          const next = queue.shift()
          if (next) next.run()
        })
    }
    if (running < CONCURRENCY) run()
    else queue.push({ run })
  })
}

/** 用 createImageBitmap 的 resizeWidth 在解码阶段降采样，避免先解出整张大图。 */
async function shrink(blob: Blob, width: number): Promise<Blob | null> {
  if (typeof createImageBitmap !== 'function') return null
  let bitmap: ImageBitmap | null = null
  try {
    bitmap = await createImageBitmap(blob, { resizeWidth: width, resizeQuality: 'medium' })
    const canvas = document.createElement('canvas')
    canvas.width = bitmap.width
    canvas.height = bitmap.height
    const context = canvas.getContext('2d')
    if (!context) return null
    context.drawImage(bitmap, 0, 0)
    return await new Promise<Blob | null>((resolve) => {
      canvas.toBlob((value) => resolve(value), 'image/jpeg', JPEG_QUALITY)
    })
  } catch {
    return null
  } finally {
    bitmap?.close()
  }
}

async function fetchAndShrink(attachmentId: number, width: number): Promise<string> {
  const blob = (await request.get(`/system/attachment/download/${attachmentId}`, {
    responseType: 'blob',
  })) as unknown as Blob
  if (!(blob instanceof Blob) || !blob.size) return originalUrl(attachmentId)
  const thumb = await shrink(blob, width)
  if (!thumb) return originalUrl(attachmentId)
  await writeCache(keyOf(attachmentId, width), thumb)
  return URL.createObjectURL(thumb)
}

/**
 * 缩略图 composable。
 * @param defaultWidth 默认目标宽度（px）；列表缩略图 320，预览 2048，弹窗行 160。
 */
export function useImageThumbnails(defaultWidth = 320) {
  const urls = reactive<Record<string, string>>({})
  const failed = reactive<Record<string, boolean>>({})

  /**
   * 取缩略图 URL；未就绪返回空串（调用方用 v-if 控制，不要给 img 空 src）。
   * @param originalWidth 原图像素宽（接口已返回）；明确不超过目标宽度时直接用原图。
   *   老数据 image_width 基本为空（库内仅 0.8% 有值），这种情况按大图处理走降采样。
   */
  function urlOf(attachmentId: number, width = defaultWidth, originalWidth?: number): string {
    if (!attachmentId || attachmentId <= 0) return ''
    const key = keyOf(attachmentId, width)
    if (urls[key]) return urls[key]
    if (failed[key]) return originalUrl(attachmentId)
    if (originalWidth && originalWidth <= width) return originalUrl(attachmentId)
    if (!pending.has(key)) {
      const job = schedule(async () => {
        const cached = await readCache(key)
        if (cached) return remember(key, URL.createObjectURL(cached))
        return fetchAndShrink(attachmentId, width)
      })
        .then((url) => {
          urls[key] = remember(key, url)
          return url
        })
        .catch(() => {
          failed[key] = true
          urls[key] = originalUrl(attachmentId)
          return urls[key]
        })
        .finally(() => pending.delete(key))
      pending.set(key, job)
    }
    return ''
  }

  return { urlOf }
}
