<script setup>
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import { useUserStore } from '@/stores/user'
import { User, Key, Avatar } from '@element-plus/icons-vue'

const route = useRoute()
const store = useUserStore()

const menus = computed(() => {
  const list = [{ path: '/dashboard', title: '首页', icon: Avatar }]
  if (store.perms.includes('user:read')) {
    list.push({ path: '/system/user', title: '用户管理', icon: User })
  }
  if (store.perms.includes('role:manage')) {
    list.push({ path: '/system/role', title: '角色权限', icon: Key })
  }
  return list
})

async function handleLogout() {
  await store.logout()
  // 整页跳转：清空 SPA 内存态并重建路由表（防止上一账号的动态路由残留）
  window.location.href = '/login'
}
</script>

<template>
  <el-container style="height: 100vh">
    <el-aside width="220px" style="background: #001529">
      <div style="color:#fff;text-align:center;padding:20px 0;font-weight:600;letter-spacing:2px">
        用户中心
      </div>
      <el-menu :default-active="route.path" router background-color="#001529"
               text-color="#a6adb4" active-text-color="#fff">
        <el-menu-item v-for="m in menus" :key="m.path" :index="m.path">
          <el-icon><component :is="m.icon" /></el-icon>
          <span>{{ m.title }}</span>
        </el-menu-item>
      </el-menu>
    </el-aside>
    <el-container>
      <el-header style="display:flex;align-items:center;justify-content:space-between;border-bottom:1px solid #eee">
        <span style="color:#666">{{ route.meta.title || '' }}</span>
        <el-dropdown>
          <span style="cursor:pointer">
            {{ store.user?.nickname || store.user?.username }}
            <el-tag v-for="r in store.roles" :key="r" size="small" style="margin-left:6px">{{ r }}</el-tag>
          </span>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item @click="handleLogout">退出登录</el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
      </el-header>
      <el-main>
        <router-view />
      </el-main>
    </el-container>
  </el-container>
</template>
