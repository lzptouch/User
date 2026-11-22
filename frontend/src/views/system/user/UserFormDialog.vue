<script setup>
import { reactive, ref, computed, watch, nextTick } from 'vue'
import { ElMessage } from 'element-plus'
import { createUser, updateUser, assignRoles, roleOptions, getUser } from '@/api/user'
import { rules } from '@/utils/validate'

const props = defineProps({
  modelValue: Boolean,
  mode: { type: String, default: 'create' }, // create | edit | roles
  user: Object
})
const emit = defineEmits(['update:modelValue', 'success'])

const visible = computed({
  get: () => props.modelValue,
  set: v => emit('update:modelValue', v)
})
const title = computed(() => ({ create: '新增用户', edit: '编辑用户', roles: '分配角色' }[props.mode]))

const form = reactive({ username: '', password: '', nickname: '', phone: '', email: '', roleIds: [] })
const roles = ref([])
const saving = ref(false)
const formRef = ref()

const formRules = {
  username: [{ required: true, pattern: rules.username, message: '4-16位字母数字下划线，字母开头', trigger: 'blur' }],
  password: [{ required: true, pattern: rules.password, message: '8-20位，至少含大写、小写字母和数字', trigger: 'blur' }],
  phone: [{ pattern: rules.phone, message: '手机号格式不正确', trigger: 'blur' }],
  roleIds: [{ required: true, type: 'array', min: 1, message: '至少分配一个角色', trigger: 'change' }]
}

watch(visible, async v => {
  if (!v) return
  const d = await roleOptions()
  roles.value = d
  if (props.mode === 'create') {
    Object.assign(form, { username: '', password: '', nickname: '', phone: '', email: '', roleIds: [] })
  } else {
    const detail = await getUser(props.user.id)
    Object.assign(form, {
      username: detail.username, nickname: detail.nickname, phone: detail.phone,
      email: detail.email, password: '', roleIds: (detail.roles || []).map(r => r.id)
    })
  }
  await nextTick()
  formRef.value?.clearValidate()
})

async function submit() {
  if (props.mode !== 'roles') {
    await formRef.value.validate()
  } else if (form.roleIds.length === 0) {
    ElMessage.warning('至少分配一个角色')
    return
  }
  saving.value = true
  try {
    if (props.mode === 'create') {
      await createUser(form)
      ElMessage.success('创建成功')
    } else if (props.mode === 'edit') {
      await updateUser(props.user.id, { nickname: form.nickname, phone: form.phone, email: form.email })
      ElMessage.success('已保存')
    } else {
      await assignRoles(props.user.id, form.roleIds)
      ElMessage.success('角色已更新')
    }
    visible.value = false
    emit('success')
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <el-dialog v-model="visible" :title="title" width="480px" destroy-on-close>
    <el-form ref="formRef" :model="form" :rules="formRules" label-width="80px">
      <el-form-item v-if="mode !== 'roles'" label="用户名" prop="username">
        <el-input v-model="form.username" :disabled="mode === 'edit'" placeholder="4-16位字母数字下划线" />
      </el-form-item>
      <el-form-item v-if="mode === 'create'" label="初始密码" prop="password">
        <el-input v-model="form.password" type="password" show-password placeholder="8-20位，含大小写字母和数字" />
      </el-form-item>
      <template v-if="mode !== 'roles'">
        <el-form-item label="昵称" prop="nickname">
          <el-input v-model="form.nickname" />
        </el-form-item>
        <el-form-item label="手机号" prop="phone">
          <el-input v-model="form.phone" />
        </el-form-item>
        <el-form-item label="邮箱" prop="email">
          <el-input v-model="form.email" />
        </el-form-item>
      </template>
      <el-form-item v-if="mode !== 'edit'" label="角色" prop="roleIds">
        <el-select v-model="form.roleIds" multiple style="width:100%" placeholder="选择角色">
          <el-option v-for="r in roles" :key="r.id" :label="r.roleName" :value="r.id" />
        </el-select>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="saving" @click="submit">保存</el-button>
    </template>
  </el-dialog>
</template>
