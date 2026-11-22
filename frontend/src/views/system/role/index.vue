<script setup>
import { reactive, ref, onMounted, computed } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { listRoles, createRole, updateRole, deleteRole, bindPerms, listPermissions, createPermission, deletePermission, listOrgs, saveRoleDataScope } from '@/api/role'

const roles = ref([])
const perms = ref([])
const loading = ref(false)
const currentRole = ref(null)

const roleDialog = reactive({ visible: false, mode: 'create', id: null, roleCode: '', roleName: '', remark: '' })
// 数据权限（行级）：1全部 2本机构 3本机构及下级 4仅本人 5自定义
const scopeDialog = reactive({ visible: false, roleId: null, roleName: '', dataScope: 4, orgIds: [] })
const orgs = ref([])
const SCOPE_OPTIONS = [
  { value: 1, label: '全部数据（管理员）' },
  { value: 2, label: '本机构数据' },
  { value: 3, label: '本机构及下级' },
  { value: 4, label: '仅本人数据' },
  { value: 5, label: '自定义机构范围' }
]
const permDialog = reactive({ visible: false, permCode: '', permName: '', module: '' })

const treeRef = ref()
const checkedRole = ref(null)

// 权限树：按 module 分组
const permTree = computed(() => {
  const groups = {}
  perms.value.forEach(p => {
    groups[p.module] = groups[p.module] || { id: `m-${p.module}`, label: p.module, children: [] }
    groups[p.module].children.push({ id: p.id, label: `${p.permName}（${p.permCode}）`, perm: p })
  })
  return Object.values(groups)
})

async function loadOrgs() {
  try {
    orgs.value = await listOrgs()
  } catch (e) {
    orgs.value = []
  }
}

/** 打开角色的数据范围配置（行级权限） */
function openDataScope(row) {
  scopeDialog.roleId = row.id
  scopeDialog.roleName = row.roleName
  scopeDialog.dataScope = row.dataScope || 4
  scopeDialog.orgIds = (row.dataScopeOrgIds || []).slice()
  scopeDialog.visible = true
}

async function submitDataScope() {
  await saveRoleDataScope(scopeDialog.roleId, {
    dataScope: scopeDialog.dataScope,
    orgIds: scopeDialog.dataScope === 5 ? scopeDialog.orgIds : []
  })
  ElMessage.success('数据范围已更新（相关用户旧 token 下次请求将失效）')
  scopeDialog.visible = false
  load()
}

async function load() {
  loading.value = true
  try {
    ;[roles.value, perms.value] = await Promise.all([listRoles(), listPermissions()])
  } finally {
    loading.value = false
  }
}

function pickRole(row) {
  checkedRole.value = row
  // 只设置叶子节点，父节点由 tree 自动半选
  const leafIds = (row.permIds || []).filter(id => perms.value.some(p => p.id === id))
  treeRef.value?.setCheckedKeys(leafIds)
}

async function savePerms() {
  if (!checkedRole.value) {
    ElMessage.warning('请先选择角色')
    return
  }
  // 半选（父节点 module）不需要提交，但子节点全选时后端只要叶子 id
  const ids = treeRef.value.getCheckedKeys(true).filter(k => typeof k === 'number')
  await bindPerms(checkedRole.value.id, ids)
  ElMessage.success('权限已保存')
  load()
}

function openCreateRole() {
  Object.assign(roleDialog, { visible: true, mode: 'create', id: null, roleCode: '', roleName: '', remark: '' })
}

function openEditRole(row) {
  Object.assign(roleDialog, { visible: true, mode: 'edit', id: row.id, roleCode: row.roleCode, roleName: row.roleName, remark: row.remark })
}

async function submitRole() {
  if (!roleDialog.roleCode || !roleDialog.roleName) {
    ElMessage.warning('角色编码与名称必填')
    return
  }
  if (roleDialog.mode === 'create') {
    await createRole(roleDialog)
    ElMessage.success('角色已创建')
  } else {
    await updateRole(roleDialog.id, roleDialog)
    ElMessage.success('角色已更新')
  }
  roleDialog.visible = false
  load()
}

async function handleDeleteRole(row) {
  await ElMessageBox.confirm(`确定删除角色「${row.roleName}」？其用户关联与权限绑定将一并清除。`, '删除角色', { type: 'warning' })
  await deleteRole(row.id)
  ElMessage.success('已删除')
  if (checkedRole.value?.id === row.id) checkedRole.value = null
  load()
}

function openCreatePerm() {
  Object.assign(permDialog, { visible: true, permCode: '', permName: '', module: '' })
}

async function submitPerm() {
  await createPermission(permDialog)
  ElMessage.success('权限点已创建')
  permDialog.visible = false
  load()
}

async function handleDeletePerm(p) {
  await ElMessageBox.confirm(`确定删除权限点「${p.permCode}」？`, '删除权限点', { type: 'warning' })
  await deletePermission(p.id)
  ElMessage.success('已删除')
  load()
}

onMounted(load)
</script>

<template>
  <div>
    <el-row :gutter="16">
    <el-col :span="14">
      <el-card v-loading="loading">
        <template #header>
          <div style="display:flex;justify-content:space-between;align-items:center">
            <span>角色列表</span>
            <el-button type="success" size="small" @click="openCreateRole">新增角色</el-button>
          </div>
        </template>
        <el-table :data="roles" border highlight-current-row @current-change="pickRole">
          <el-table-column prop="roleCode" label="角色编码" width="150" />
          <el-table-column prop="roleName" label="角色名称" width="120" />
          <el-table-column prop="remark" label="备注" min-width="140" />
          <el-table-column label="数据范围" width="110">
            <template #default="{ row }">
              <el-tag size="small" :type="row.dataScope === 1 ? 'danger' : (row.dataScope === 4 ? 'info' : 'success')">
                {{ (SCOPE_OPTIONS.find(o => o.value === (row.dataScope || 4)) || SCOPE_OPTIONS[3]).label }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="210">
            <template #default="{ row }">
              <el-button link type="primary" @click.stop="openEditRole(row)">编辑</el-button>
              <el-button link type="warning" @click.stop="openDataScope(row)">数据范围</el-button>
              <el-button link type="danger" @click.stop="handleDeleteRole(row)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-card>
    </el-col>

    <el-col :span="10">
      <el-card>
        <template #header>
          <div style="display:flex;justify-content:space-between;align-items:center">
            <span>权限配置{{ checkedRole ? `（${checkedRole.roleName}）` : '' }}</span>
            <div>
              <el-button size="small" @click="openCreatePerm">新增权限点</el-button>
              <el-button type="primary" size="small" :disabled="!checkedRole" @click="savePerms">保存权限</el-button>
            </div>
          </div>
        </template>
        <el-tree ref="treeRef" :data="permTree" show-checkbox node-key="id"
                 default-expand-all :props="{ label: 'label', children: 'children' }">
          <template #default="{ data }">
            <span style="display:flex;align-items:center;gap:8px">
              {{ data.label }}
              <el-button v-if="data.perm" link type="danger" size="small"
                         @click.stop="handleDeletePerm(data.perm)">删</el-button>
            </span>
          </template>
        </el-tree>
      </el-card>
    </el-col>
  </el-row>

  <el-dialog v-model="roleDialog.visible" :title="roleDialog.mode === 'create' ? '新增角色' : '编辑角色'" width="420px">
    <el-form label-width="80px">
      <el-form-item label="角色编码" required>
        <el-input v-model="roleDialog.roleCode" :disabled="roleDialog.mode === 'edit'" placeholder="形如 ROLE_ADMIN" />
      </el-form-item>
      <el-form-item label="角色名称" required>
        <el-input v-model="roleDialog.roleName" />
      </el-form-item>
      <el-form-item label="备注">
        <el-input v-model="roleDialog.remark" type="textarea" :rows="2" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="roleDialog.visible = false">取消</el-button>
      <el-button type="primary" @click="submitRole">保存</el-button>
    </template>
  </el-dialog>

  <el-dialog v-model="scopeDialog.visible" :title="`数据范围配置${scopeDialog.roleName ? '（' + scopeDialog.roleName + '）' : ''}`" width="460px">
    <el-alert type="info" :closable="false" show-icon style="margin-bottom:12px"
              title="数据权限（行级）决定该角色能查到哪些机构的数据，与功能权限（能否调接口）正交" />
    <el-form label-width="100px">
      <el-form-item label="数据范围">
        <el-select v-model="scopeDialog.dataScope" style="width:100%">
          <el-option v-for="o in SCOPE_OPTIONS" :key="o.value" :label="o.label" :value="o.value" />
        </el-select>
      </el-form-item>
      <el-form-item v-if="scopeDialog.dataScope === 5" label="可见机构">
        <el-select v-model="scopeDialog.orgIds" multiple filterable style="width:100%" placeholder="选择可见机构（可多选）">
          <el-option v-for="o in orgs" :key="o.id" :label="o.orgName" :value="o.id" />
        </el-select>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="scopeDialog.visible = false">取消</el-button>
      <el-button type="primary" @click="submitDataScope">保存</el-button>
    </template>
  </el-dialog>

  <el-dialog v-model="permDialog.visible" title="新增权限点" width="420px">
    <el-form label-width="80px">
      <el-form-item label="权限编码" required>
        <el-input v-model="permDialog.permCode" placeholder="形如 user:manage" />
      </el-form-item>
      <el-form-item label="权限名称" required>
        <el-input v-model="permDialog.permName" />
      </el-form-item>
      <el-form-item label="所属模块" required>
        <el-input v-model="permDialog.module" placeholder="如 user / role / order" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="permDialog.visible = false">取消</el-button>
      <el-button type="primary" @click="submitPerm">保存</el-button>
    </template>
  </el-dialog>
  </div>
</template>
