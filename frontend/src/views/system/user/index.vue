<script setup>
import { reactive, ref, onMounted, computed } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { pageUsers, updateUserStatus, resetPassword } from '@/api/user'
import { useUserStore } from '@/stores/user'
import UserFormDialog from './UserFormDialog.vue'

const store = useUserStore()
const canManage = computed(() => store.perms.includes('user:manage'))

const query = reactive({ pageNum: 1, pageSize: 10, keyword: '', status: null })
const rows = ref([])
const total = ref(0)
const loading = ref(false)

const dialog = reactive({ visible: false, mode: 'create', user: null })

async function load() {
  loading.value = true
  try {
    const d = await pageUsers(query)
    rows.value = d.records
    total.value = d.total
  } finally {
    loading.value = false
  }
}

async function toggleStatus(row) {
  try {
    await updateUserStatus(row.id, row.status)
    ElMessage.success(row.status === 1 ? '已启用' : '已禁用')
  } catch (e) {
    row.status = row.status === 1 ? 0 : 1 // 失败回滚开关
  }
}

async function handleResetPwd(row) {
  await ElMessageBox.confirm(`确定重置「${row.username}」的密码？重置后该用户将被强制下线。`, '重置密码', { type: 'warning' })
  const d = await resetPassword(row.id)
  ElMessageBox.alert(`新密码：${d.newPassword}`, '请立即告知用户', { confirmButtonText: '我已记录' })
}

function openCreate() { dialog.mode = 'create'; dialog.user = null; dialog.visible = true }
function openEdit(row) { dialog.mode = 'edit'; dialog.user = row; dialog.visible = true }
function openRoles(row) { dialog.mode = 'roles'; dialog.user = row; dialog.visible = true }

onMounted(load)
</script>

<template>
  <el-card>
    <el-form inline>
      <el-form-item label="关键字">
        <el-input v-model="query.keyword" clearable placeholder="用户名/昵称/手机号" style="width:220px"
                  @keyup.enter="query.pageNum = 1; load()" />
      </el-form-item>
      <el-form-item label="状态">
        <el-select v-model="query.status" clearable placeholder="全部" style="width:120px">
          <el-option label="启用" :value="1" />
          <el-option label="禁用" :value="0" />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" @click="query.pageNum = 1; load()">查询</el-button>
        <el-button v-perm="'user:manage'" type="success" @click="openCreate">新增用户</el-button>
      </el-form-item>
    </el-form>

    <el-table v-loading="loading" :data="rows" border>
      <el-table-column prop="username" label="用户名" width="140" />
      <el-table-column prop="nickname" label="昵称" width="120" />
      <el-table-column prop="phone" label="手机号" width="130">
        <template #default="{ row }">{{ row.phone || '-' }}</template>
      </el-table-column>
      <el-table-column label="角色" min-width="160">
        <template #default="{ row }">
          <el-tag v-for="r in row.roles" :key="r.id" size="small" style="margin-right:4px">{{ r.roleName }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="90">
        <template #default="{ row }">
          <el-switch v-model="row.status" :active-value="1" :inactive-value="0"
                     :disabled="!canManage" @change="toggleStatus(row)" />
        </template>
      </el-table-column>
      <el-table-column prop="lastLoginAt" label="最近登录" width="170">
        <template #default="{ row }">{{ row.lastLoginAt || '-' }}</template>
      </el-table-column>
      <el-table-column label="操作" width="230" fixed="right">
        <template #default="{ row }">
          <el-button v-perm="'user:manage'" link type="primary" @click="openEdit(row)">编辑</el-button>
          <el-button v-perm="'user:manage'" link type="primary" @click="openRoles(row)">分配角色</el-button>
          <el-button v-perm="'user:manage'" link type="danger" @click="handleResetPwd(row)">重置密码</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-pagination :current-page="query.pageNum" :page-size="query.pageSize"
                   :total="total" :page-sizes="[10, 20, 50, 100]"
                   layout="total, sizes, prev, pager, next, jumper"
                   style="margin-top:16px;justify-content:flex-end"
                   @update:current-page="v => query.pageNum = v"
                   @update:page-size="v => query.pageSize = v"
                   @change="load" />

    <UserFormDialog v-model="dialog.visible" :mode="dialog.mode" :user="dialog.user" @success="load" />
  </el-card>
</template>
