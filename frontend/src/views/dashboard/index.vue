<script setup>
import { computed } from 'vue'
import { useUserStore } from '@/stores/user'
const store = useUserStore()
const greeting = computed(() => {
  const h = new Date().getHours()
  if (h < 6) return '夜深了'
  if (h < 12) return '早上好'
  if (h < 14) return '中午好'
  if (h < 18) return '下午好'
  return '晚上好'
})
</script>

<template>
  <div>
    <div class="banner">
      <div>
        <div class="banner-title">{{ greeting }}，{{ store.user?.nickname || store.user?.username }}</div>
        <div class="banner-sub">欢迎使用用户中心 · 统一认证 / RBAC / 数据权限一体化管理</div>
      </div>
      <div class="banner-badge">{{ (store.user?.nickname || store.user?.username || '?').charAt(0) }}</div>
    </div>
    <el-row :gutter="16">
      <el-col :span="10">
        <el-card>
          <template #header>个人信息</template>
          <el-descriptions :column="1" border>
            <el-descriptions-item label="用户名">{{ store.user?.username }}</el-descriptions-item>
            <el-descriptions-item label="昵称">{{ store.user?.nickname || '-' }}</el-descriptions-item>
            <el-descriptions-item label="手机号">{{ store.user?.phone || '-' }}</el-descriptions-item>
            <el-descriptions-item label="邮箱">{{ store.user?.email || '-' }}</el-descriptions-item>
            <el-descriptions-item label="最近登录">{{ store.user?.lastLoginAt || '-' }}</el-descriptions-item>
          </el-descriptions>
        </el-card>
      </el-col>
      <el-col :span="14">
        <el-card>
          <template #header>我的权限</template>
          <div style="margin-bottom:12px">
            <span style="color:#666;margin-right:8px">角色：</span>
            <el-tag v-for="r in store.roles" :key="r" style="margin-right:6px">{{ r }}</el-tag>
          </div>
          <div>
            <span style="color:#666;margin-right:8px">权限点：</span>
            <el-tag v-for="p in store.perms" :key="p" type="info" style="margin:0 6px 6px 0">{{ p }}</el-tag>
          </div>
        </el-card>
      </el-col>
    </el-row>
  </div>
</template>

<style scoped>
.banner {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 26px 30px;
  margin-bottom: 16px;
  border-radius: 12px;
  color: #fff;
  background: linear-gradient(120deg, #1d2b64 0%, #4f6ef7 60%, #7c5cf0 100%);
  box-shadow: 0 8px 24px rgba(63, 81, 181, 0.25);
}
.banner-title { font-size: 20px; font-weight: 600; }
.banner-sub { margin-top: 6px; font-size: 13px; opacity: 0.85; }
.banner-badge {
  width: 54px; height: 54px;
  border-radius: 50%;
  background: rgba(255, 255, 255, 0.18);
  border: 2px solid rgba(255, 255, 255, 0.55);
  display: flex; align-items: center; justify-content: center;
  font-size: 24px; font-weight: 700;
}
</style>

