import { ElMessage } from 'element-plus'
import { useRouter } from 'vue-router'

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
