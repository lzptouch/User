import { createRouter, createWebHistory } from 'vue-router'
import { useUserStore } from '@/stores/user'

const routes = [
  { path: '/login', component: () => import('@/views/login/index.vue') },
  { path: '/register', component: () => import('@/views/register/index.vue') },
  { path: '/403', component: () => import('@/views/error/403.vue') },
  {
    path: '/',
    name: 'Layout',
    component: () => import('@/layout/Index.vue'),
    redirect: '/dashboard',
    children: [
      { path: 'dashboard', component: () => import('@/views/dashboard/index.vue') }
    ]
  }
]

// 动态路由：按权限过滤后 addRoute
export const asyncRoutes = [
  {
    path: 'system/user',
    component: () => import('@/views/system/user/index.vue'),
    meta: { title: '用户管理', perm: 'user:read' }
  },
  {
    path: 'system/role',
    component: () => import('@/views/system/role/index.vue'),
    meta: { title: '角色权限', perm: 'role:manage' }
  }
]

const router = createRouter({
  history: createWebHistory(),
  routes
})

// 404 通配必须最后添加（等动态路由注册完再补）
let notFoundAdded = false
function addNotFound() {
  if (!notFoundAdded) {
    router.addRoute({ path: '/:pathMatch(.*)*', redirect: '/403' })
    notFoundAdded = true
  }
}

// 已注册的动态路由 path（幂等防重复 addRoute 告警）
const registered = new Set()
function buildDynamicRoutes(perms) {
  asyncRoutes
    .filter(r => !r.meta?.perm || perms.includes(r.meta.perm))
    .filter(r => !registered.has(r.path))
    .forEach(r => {
      router.addRoute('Layout', r)
      registered.add(r.path)
    })
}

const whiteList = ['/login', '/register', '/403']

router.beforeEach(async (to) => {
  const store = useUserStore()
  if (whiteList.includes(to.path)) return true
  if (!store.accessToken) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }
  if (!store.loaded) { // 刷新页面：先恢复权限，再放行
    try {
      await store.fetchProfile()
    } catch {
      return '/login'
    }
  }
  // 无论登录态还是刷新态都要保证动态路由已注册（幂等）
  buildDynamicRoutes(store.perms)
  addNotFound()
  if (to.meta.perm && !store.perms.includes(to.meta.perm)) return '/403'
  // 动态路由刚注册时，当前导航可能匹配不到 → 重定向一次触发重新匹配
  if (to.matched.length === 0) return { ...to, replace: true }
  return true
})

export default router
