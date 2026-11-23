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
    <el-aside width="220px" class="sidebar">
      <div class="logo">
        <div class="logo-badge">U</div>
        <span>用户中心</span>
      </div>
      <el-menu :default-active="route.path" router class="side-menu">
        <el-menu-item v-for="m in menus" :key="m.path" :index="m.path">
          <el-icon><component :is="m.icon" /></el-icon>
          <span>{{ m.title }}</span>
        </el-menu-item>
      </el-menu>
    </el-aside>
    <el-container>
      <el-header class="topbar">
        <span class="page-title">{{ route.meta.title || '' }}</span>
        <el-dropdown>
          <span class="user-chip">
            <span class="avatar">{{ (store.user?.nickname || store.user?.username || '?').charAt(0) }}</span>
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
      <el-main class="main-area">
        <router-view />
      </el-main>
    </el-container>
  </el-container>
</template>

<style scoped>
.sidebar {
  background: linear-gradient(180deg, var(--sidebar-from), var(--sidebar-to));
}
.logo {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 20px 18px;
  color: #fff;
  font-weight: 600;
  font-size: 17px;
  letter-spacing: 2px;
}
.logo-badge {
  width: 34px; height: 34px;
  border-radius: 10px;
  background: linear-gradient(135deg, var(--brand-from), var(--brand-to));
  display: flex; align-items: center; justify-content: center;
  font-size: 17px; font-weight: 700;
  box-shadow: 0 4px 12px rgba(92, 107, 240, 0.45);
}
.side-menu {
  border-right: none;
  background: transparent;
  --el-menu-text-color: #aab1d6;
  --el-menu-hover-bg-color: rgba(255, 255, 255, 0.08);
  --el-menu-active-color: #fff;
  --el-menu-bg-color: transparent;
}
.side-menu .el-menu-item {
  margin: 4px 12px;
  border-radius: 8px;
}
.side-menu .el-menu-item.is-active {
  background: linear-gradient(90deg, var(--brand-from), var(--brand-to));
  box-shadow: 0 4px 12px rgba(79, 110, 247, 0.35);
}
.topbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  background: #fff;
  box-shadow: 0 1px 8px rgba(31, 45, 90, 0.08);
  z-index: 1;
}
.page-title { color: #303a5a; font-weight: 600; font-size: 15px; }
.user-chip {
  display: flex;
  align-items: center;
  gap: 8px;
  cursor: pointer;
  color: #303a5a;
  font-weight: 500;
}
.avatar {
  width: 30px; height: 30px;
  border-radius: 50%;
  background: linear-gradient(135deg, var(--brand-from), var(--brand-to));
  color: #fff;
  display: inline-flex; align-items: center; justify-content: center;
  font-size: 14px; font-weight: 600;
}
.main-area { background: var(--page-bg); }
</style>
