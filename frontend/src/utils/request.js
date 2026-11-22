import axios from 'axios'
import { ElMessage } from 'element-plus'
import router from '@/router'
import { useUserStore } from '@/stores/user'

const service = axios.create({ baseURL: '/api', timeout: 10000 })

service.interceptors.request.use(cfg => {
  const store = useUserStore()
  if (store.accessToken) {
    cfg.headers.Authorization = `Bearer ${store.accessToken}`
  }
  return cfg
})

let refreshing = null // 在途的刷新 Promise：并发 401 只刷一次

service.interceptors.response.use(
  async res => {
    const body = res.data
    if (body.code === 0) return body.data
    if (body.code === 10010) { // 被踢下线（禁用/其他设备登录）
      useUserStore().reset()
      router.replace({ path: '/login', query: { kick: 1 } })
      return Promise.reject(body)
    }
    if (body.code === 10011 && !res.config._permRetried) { // 权限变更 → 换 token 重放一次
      res.config._permRetried = true
      if (await useUserStore().refresh()) return service(res.config)
      useUserStore().reset()
      router.replace('/login')
      return Promise.reject(body)
    }
    ElMessage.error(body.message || '请求失败')
    return Promise.reject(body)
  },
  async err => {
    const { response, config } = err
    const body = response?.data
    // 10002 是"密码错误"，不能触发续签，否则登录页会无限刷新
    if (response?.status === 401 && !config._retried && body?.code !== 10002) {
      config._retried = true // 每个请求只重试一次，防死循环
      refreshing = refreshing || useUserStore().refresh()
      const ok = await refreshing.finally(() => { refreshing = null })
      if (ok) {
        config.headers.Authorization = `Bearer ${useUserStore().accessToken}`
        return service(config) // 重放原请求
      }
      useUserStore().reset()
      router.replace('/login')
      return Promise.reject(err)
    }
    if (body?.message && body?.code !== 10002) {
      ElMessage.error(body.message)
    }
    return Promise.reject(err)
  }
)

export default service
