<script setup>
import { useUserStore } from '@/stores/user'
const store = useUserStore()
</script>

<template>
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
</template>
