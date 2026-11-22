<script setup>
import { reactive, ref, onMounted, computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { captchaApi } from '@/api/auth'
import { useUserStore } from '@/stores/user'
import { rules } from '@/utils/validate'

const router = useRouter()
const route = useRoute()
const store = useUserStore()

const form = reactive({ username: '', password: '', captchaUuid: '', captchaCode: '' })
const captchaImg = ref('')
const loading = ref(false)
const locked = ref(false)
const countdown = ref(0)
const formRef = ref()

const kickTip = computed(() => route.query.kick ? '账号在其他设备登录或已被禁用，请重新登录' : '')

const formRules = {
  username: [{ required: true, pattern: rules.username, message: '4-16位字母数字下划线，字母开头', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }],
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
  if (locked.value) return
  loading.value = true
  try {
    await store.login(form)
    ElMessage.success('登录成功')
    router.replace(route.query.redirect || '/dashboard')
  } catch (e) {
    if (e.code === 10005) startLock()
    refreshCaptcha()
  } finally {
    loading.value = false
  }
}

function startLock() {
  locked.value = true
  countdown.value = 15 * 60
  const timer = setInterval(() => {
    countdown.value--
    if (countdown.value <= 0) { locked.value = false; clearInterval(timer) }
  }, 1000)
}

onMounted(refreshCaptcha)
</script>

<template>
  <div class="login-wrap">
    <el-card class="login-card">
      <h2 style="text-align:center;margin:0 0 24px">用户中心</h2>
      <el-alert v-if="kickTip" :title="kickTip" type="warning" :closable="false" style="margin-bottom:16px" />
      <el-form ref="formRef" :model="form" :rules="formRules" @keyup.enter="submit">
        <el-form-item prop="username">
          <el-input v-model="form.username" placeholder="用户名" />
        </el-form-item>
        <el-form-item prop="password">
          <el-input v-model="form.password" type="password" show-password placeholder="密码" />
        </el-form-item>
        <el-form-item prop="captchaCode">
          <div style="display:flex;gap:8px;width:100%">
            <el-input v-model="form.captchaCode" placeholder="验证码" style="flex:1" />
            <img :src="captchaImg" alt="验证码" style="height:32px;cursor:pointer;border-radius:4px"
                 title="点击刷新" @click="refreshCaptcha" />
          </div>
        </el-form-item>
        <el-button type="primary" style="width:100%" :loading="loading" :disabled="locked" @click="submit">
          {{ locked ? `已锁定（${Math.floor(countdown / 60)}分${countdown % 60}秒）` : '登 录' }}
        </el-button>
        <div style="margin-top:12px;text-align:center">
          <router-link to="/register">没有账号？去注册</router-link>
        </div>
      </el-form>
    </el-card>
  </div>
</template>

<style scoped>
.login-wrap { height: 100vh; display: flex; align-items: center; justify-content: center; background: #f0f2f5; }
.login-card { width: 380px; }
</style>
