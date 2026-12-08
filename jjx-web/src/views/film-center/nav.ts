import { ElMessage } from 'element-plus'
import { useRouter } from 'vue-router'

/** 定稿四页；侧栏旧菜单在121/122验收前由lead保留。 */
export const FILM_CENTER_MENUS = [
  { key: 'products', label: '产品菲林', path: '/film-center/products' },
  { key: 'copies', label: '底片', path: '/film-center/copies' },
  { key: 'plates', label: '网版', path: '/film-center/plates' },
  { key: 'trace', label: '整链追溯', path: '/film-center/trace' },
] as const

type RouterLike = { push: (path: string) => unknown }

/**
 * 模块内跳转。
 * 路由由 lead 通过 sys_menu 挂入；页面自身不修改 router/index.ts，
 * 因此这里只做 push，路由未注册时提示而不是抛错。
 */
export function useFilmCenterNav() {
  const router = useRouter() as unknown as RouterLike | undefined

  function go(path: string) {
    if (router) {
      void router.push(path)
      return
    }
    ElMessage.info(`原型页面路由尚未注册：${path}`)
  }

  return { go }
}
