<script setup>
import { reactive, ref, onMounted, computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { User as UserIcon, Lock, Key } from '@element-plus/icons-vue'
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
    <div class="login-card">
      <div class="brand">
        <div class="brand-logo">U</div>
        <h2>用户中心</h2>
        <p class="brand-sub">统一认证 · RBAC · 数据权限</p>
      </div>
      <el-alert v-if="kickTip" :title="kickTip" type="warning" :closable="false" style="margin-bottom:16px" />
      <el-form ref="formRef" :model="form" :rules="formRules" size="large" @keyup.enter="submit">
        <el-form-item prop="username">
          <el-input v-model="form.username" placeholder="用户名" :prefix-icon="UserIcon" />
        </el-form-item>
        <el-form-item prop="password">
          <el-input v-model="form.password" type="password" show-password placeholder="密码" :prefix-icon="Lock" />
        </el-form-item>
        <el-form-item prop="captchaCode">
          <div style="display:flex;gap:8px;width:100%">
            <el-input v-model="form.captchaCode" placeholder="验证码" :prefix-icon="Key" style="flex:1" />
            <img :src="captchaImg" alt="验证码" class="captcha-img"
                 title="点击刷新" @click="refreshCaptcha" />
          </div>
        </el-form-item>
        <el-button type="primary" class="submit-btn" :loading="loading" :disabled="locked" @click="submit">
          {{ locked ? `已锁定（${Math.floor(countdown / 60)}分${countdown % 60}秒）` : '登 录' }}
        </el-button>
        <div style="margin-top:16px;text-align:center">
          <router-link to="/register" class="link">没有账号？去注册</router-link>
        </div>
      </el-form>
    </div>
  </div>
</template>

<style scoped>
.login-wrap {
  height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  background: linear-gradient(135deg, #1d2b64 0%, #3b2f7e 55%, #7c5cf0 100%);
}
.login-card {
  width: 400px;
  padding: 40px 36px 32px;
  background: rgba(255, 255, 255, 0.97);
  border-radius: 16px;
  box-shadow: 0 20px 60px rgba(10, 16, 48, 0.35);
}
.brand { text-align: center; margin-bottom: 28px; }
.brand h2 { margin: 12px 0 4px; color: #2b3355; letter-spacing: 2px; }
.brand-sub { margin: 0; font-size: 12px; color: #98a0bf; letter-spacing: 1px; }
.brand-logo {
  width: 56px; height: 56px; margin: 0 auto;
  border-radius: 16px;
  background: linear-gradient(135deg, var(--brand-from), var(--brand-to));
  color: #fff; font-size: 28px; font-weight: 700;
  display: flex; align-items: center; justify-content: center;
  box-shadow: 0 8px 20px rgba(92, 107, 240, 0.4);
}
.captcha-img {
  height: 40px;
  cursor: pointer;
  border-radius: 8px;
  border: 1px solid #e4e7f2;
}
.submit-btn { width: 100%; height: 44px; font-size: 16px; letter-spacing: 6px; }
.link { color: var(--brand-from); text-decoration: none; font-size: 13px; }
.link:hover { text-decoration: underline; }
</style>
