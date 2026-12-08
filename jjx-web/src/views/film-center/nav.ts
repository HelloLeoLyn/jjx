import { ElMessage } from 'element-plus'
import { useRouter } from 'vue-router'

/** 菲林中心 9 个页面的导航顺序（与 lead 插菜单的 order_num 一致）。 */
export const FILM_CENTER_MENUS = [
  { key: 'products', label: '菲林台账', path: '/film-center/products' },
  { key: 'styles', label: '色版明细', path: '/film-center/styles' },
  { key: 'changes', label: '变更单', path: '/film-center/changes' },
  { key: 'impact', label: '影响面', path: '/film-center/impact' },
  { key: 'issue', label: '出片', path: '/film-center/issue' },
  { key: 'copies', label: '实体片', path: '/film-center/copies' },
  { key: 'plates', label: '晒版与网版', path: '/film-center/plates' },
  { key: 'kit', label: '齐套匹配', path: '/film-center/kit' },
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
