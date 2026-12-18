// src/permission.ts
import router from './router'
import { useUserStore } from '@/store/modules/user'
import { usePermissionStore } from '@/store/modules/permission'
import { hasRoutePermission } from '@/utils/routePermission'
import { ElMessage, ElLoading } from 'element-plus'
import NProgress from 'nprogress'
import 'nprogress/nprogress.css'

NProgress.configure({ showSpinner: false })

const whiteList = ['/login', '/404', '/401', '/redirect']

/**
 * 初始化权限系统（加载动态路由）
 * 只执行一次，第二次调用直接返回
 */
let initPromise: Promise<void> | null = null

async function initPermissionSystem(): Promise<void> {
  if (initPromise) return initPromise

  initPromise = (async () => {
    const userStore = useUserStore()
    const permissionStore = usePermissionStore()

    const loading = ElLoading.service({
      fullscreen: true,
      text: '正在加载系统资源...',
      background: 'rgba(0, 0, 0, 0.7)',
    })

    try {
      // 1. 确保用户信息已加载
      if (!userStore.userInfo) {
        await userStore.getUserInfo()
      }

      // 2. 确保权限已加载
      if (userStore.permissions.length === 0) {
        const userInfoStr = localStorage.getItem('userInfo')
        if (userInfoStr) {
          try {
            const userInfo = JSON.parse(userInfoStr)
            if (userInfo.permissions?.length > 0) {
              userStore.setPermissions(userInfo.permissions)
            }
          } catch { /* ignore */ }
        }
      }
      if (userStore.permissions.length === 0) {
        userStore.setPermissions(['*'])
      }

      // 3. 从后端拉取并生成动态路由
      const { routes, routeNames } = await permissionStore.generateRoutes()

      // 4. 先添加新的动态路由（防止中间态路由断档）
      for (const route of routes) {
        router.addRoute(route)
      }

      // 5. 再删除旧的动态路由（新路由已就绪，不会断档）
      const oldNames = permissionStore.getTrackedRouteNames
      for (const name of oldNames) {
        if (router.hasRoute(name) && !routeNames.includes(name)) {
          router.removeRoute(name)
        }
      }

      // 6. （2026-09-21 删除）此处原有一段「添加 404 兜底」动态 catch-all，
      //    因 router.hasRoute('NotFound') 恒为 true（静态 /404 路由就叫 NotFound）而**从未生效**；
      //    而真正加上 catch-all 会在动态路由注册前抢先匹配，导致守卫 next({...to}) 按 name 重解析、
      //    深链接失效。未匹配路由的 404 兜底改由 src/permission.ts 守卫里的
      //    `to.matched.length === 0 → next('/404')` 负责。

      // 7. 记录本次添加的路由 name，方便下次清理
      permissionStore.setTrackedRouteNames(routeNames)
    } catch (error) {
      console.error('权限系统初始化失败:', error)
      ElMessage.error('系统初始化失败，请重新登录')
      throw error
    } finally {
      loading.close()
      initPromise = null
    }
  })()

  return initPromise
}

/**
 * 重置权限系统（登出时调用）
 */
export function resetPermissionSystem(): void {
  initPromise = null
  const permissionStore = usePermissionStore()
  // 清理已添加的动态路由
  const names = permissionStore.getTrackedRouteNames
  for (const name of names) {
    if (router.hasRoute(name)) {
      router.removeRoute(name)
    }
  }
  // 清理 404 路由
  if (router.hasRoute('NotFound')) {
    router.removeRoute('NotFound')
  }
  permissionStore.reset()
}

/**
 * 路由守卫
 */
router.beforeEach(async (to, from, next) => {
  NProgress.start()
  const userStore = useUserStore()
  const permissionStore = usePermissionStore()
  const hasToken = !!userStore.token

  // 页面标题（系统名称从配置读取，登录页加载后写入 localStorage）
  if (to.meta?.title) {
    const sysName = localStorage.getItem('system_name') || 'ERP管理系统'
    document.title = `${to.meta.title} - ${sysName}`
  }

  // ── 登录页 ──
  if (to.path === '/login') {
    if (hasToken) {
      next({ path: '/' })
    } else {
      next()
    }
    return
  }

  // ── 移动端 /m/*（2026-09-04）：未登录跳 /m/login；已登录直接放行（不走 PC 动态路由/菜单权限）──
  if (to.path.startsWith('/m/')) {
    if (to.path === '/m/login') {
      next()
      return
    }
    if (!hasToken) {
      next(`/m/login?redirect=${encodeURIComponent(to.fullPath)}`)
      return
    }
    next()
    return
  }

  // ── 白名单 ──
  if (whiteList.includes(to.path)) {
    next()
    return
  }

  // ── 未登录 ──
  if (!hasToken) {
    next(`/login?redirect=${encodeURIComponent(to.fullPath)}`)
    return
  }

  // ── 已登录，路由未初始化 ──
  if (!permissionStore.isLoaded) {
    try {
      await initPermissionSystem()
      // 重点：重新进入目标路由（此时新路由已注册，Vue Router 能匹配到）
      next({ ...to, replace: true })
      return
    } catch {
      userStore.resetToken()
      resetPermissionSystem()
      next(`/login?redirect=${encodeURIComponent(to.fullPath)}`)
      return
    }
  }

  // ── 权限验证（字符串=单权限；数组=任一命中，供来源相关入口做 OR）──
  if (to.meta?.permission) {
    const required = to.meta.permission as string | string[]
    const hasPerm = hasRoutePermission(required, userStore)
    if (!hasPerm) {
      ElMessage.warning('您没有权限访问该页面')
      next('/401')
      return
    }
  }

  // ── 路由已初始化但没有任何匹配 → 明确给 404 页（2026-09-21 新增）──
  // 此前未匹配路径会渲染成空白页，用户误判为“页面不可达/系统坏了”；
  // 常见诱因：菜单只授子级未授父级 → 后端菜单树丢弃孤儿节点 → 前端没注册该路由。
  // 注：这里刻意不用 router 级 catch-all（它会在动态路由注册前抢先匹配，
  // 导致 next({...to}) 按 name 重解析而丢失深链接）。
  if (to.matched.length === 0) {
    next('/404')
    return
  }

  next()
})

// 路由完成后关闭进度条
router.afterEach(() => {
  NProgress.done()
})

// 路由错误处理
router.onError((error) => {
  console.error('路由错误:', error)
  if (/Loading chunk \d+ failed/g.test(error.message)) {
    window.location.reload()
  }
})
