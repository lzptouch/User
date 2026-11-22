import { useUserStore } from '@/stores/user'

// 按钮级权限：v-perm="'user:manage'" 或 v-perm="['a','b']"（任一即可）
export default {
  mounted(el, binding) {
    const { perms } = useUserStore()
    const need = Array.isArray(binding.value) ? binding.value : [binding.value]
    if (!need.some(p => perms.includes(p))) {
      el.parentNode?.removeChild(el)
    }
  }
}
