<script setup>
import { reactive, ref, onMounted, computed } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { captchaApi, registerApi } from '@/api/auth'
import { rules, passwordStrength } from '@/utils/validate'

const router = useRouter()
const form = reactive({ username: '', password: '', confirmPassword: '', nickname: '', captchaUuid: '', captchaCode: '' })
const captchaImg = ref('')
const loading = ref(false)
const formRef = ref()

const strength = computed(() => passwordStrength(form.password))

const formRules = {
  username: [{ required: true, pattern: rules.username, message: '4-16位字母数字下划线，字母开头', trigger: 'blur' }],
  password: [{ required: true, pattern: rules.password, message: '8-20位，至少含大写、小写字母和数字', trigger: 'blur' }],
  confirmPassword: [{
    required: true,
    validator: (r, v, cb) => cb(v === form.password ? undefined : new Error('两次输入的密码不一致')),
    trigger: 'blur'
  }],
  captchaCode: [{ required: true, len: 4, message: '请输入4位验证码', trigger: 'blur' }]
}

async function refreshCaptcha() {
  const d = await captchaApi()
  form.captchaUuid = d.uuid
  captchaImg.value = d.img
  form.captchaCode = ''
}

async function submit() {
  await formRef.value.validate()
  loading.value = true
  try {
    await registerApi(form)
    ElMessage.success('注册成功，请登录')
    router.replace('/login')
  } catch {
    refreshCaptcha()
  } finally {
    loading.value = false
  }
}

onMounted(refreshCaptcha)
</script>

<template>
  <div class="reg-wrap">
    <el-card class="reg-card">
      <h2 style="text-align:center;margin:0 0 24px">注册账号</h2>
      <el-form ref="formRef" :model="form" :rules="formRules" @keyup.enter="submit">
        <el-form-item prop="username">
          <el-input v-model="form.username" placeholder="用户名（4-16位字母数字下划线）" />
        </el-form-item>
        <el-form-item prop="nickname">
          <el-input v-model="form.nickname" placeholder="昵称（2-16字符，可选）" />
        </el-form-item>
        <el-form-item prop="password">
          <el-input v-model="form.password" type="password" show-password placeholder="密码" />
          <div v-if="form.password" style="font-size:12px;color:#999;margin-top:4px">
            强度：<span :style="{color: strength.score >= 3 ? '#67c23a' : '#e6a23c'}">{{ strength.label }}</span>
            （8-20位，至少含大写、小写字母和数字）
          </div>
        </el-form-item>
        <el-form-item prop="confirmPassword">
          <el-input v-model="form.confirmPassword" type="password" show-password placeholder="确认密码" />
        </el-form-item>
        <el-form-item prop="captchaCode">
          <div style="display:flex;gap:8px;width:100%">
            <el-input v-model="form.captchaCode" placeholder="验证码" style="flex:1" />
            <img :src="captchaImg" alt="验证码" style="height:32px;cursor:pointer;border-radius:4px"
                 title="点击刷新" @click="refreshCaptcha" />
          </div>
        </el-form-item>
        <el-button type="primary" style="width:100%" :loading="loading" @click="submit">注 册</el-button>
        <div style="margin-top:12px;text-align:center">
          <router-link to="/login">已有账号？去登录</router-link>
        </div>
      </el-form>
    </el-card>
  </div>
</template>

<style scoped>
.reg-wrap {
  height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  background: linear-gradient(135deg, #1d2b64 0%, #3b2f7e 55%, #7c5cf0 100%);
}
.reg-card {
  width: 420px;
  border-radius: 16px;
  box-shadow: 0 20px 60px rgba(10, 16, 48, 0.35);
}
</style>
