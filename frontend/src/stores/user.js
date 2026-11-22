import { defineStore } from 'pinia'
import { loginApi, profileApi, refreshApi, logoutApi } from '@/api/auth'

export const useUserStore = defineStore('user', {
  state: () => ({
    accessToken: localStorage.getItem('at') || '',
    refreshToken: localStorage.getItem('rt') || '',
    user: null,
    perms: [],
    roles: [],
    loaded: false
  }),
  actions: {
    async login(dto) {
      const d = await loginApi(dto)
      this.accessToken = d.accessToken
      this.refreshToken = d.refreshToken
      this.user = d.user
      this.perms = d.user.perms || []
      this.roles = d.user.roles || []
      this.loaded = true
      localStorage.setItem('at', d.accessToken)
      localStorage.setItem('rt', d.refreshToken)
    },
    async fetchProfile() {
      const d = await profileApi()
      this.user = d.user
      this.perms = d.perms || []
      this.roles = d.roles || []
      this.loaded = true
    },
    async refresh() {
      try {
        const d = await refreshApi(this.refreshToken)
        this.accessToken = d.accessToken
        this.refreshToken = d.refreshToken
        this.user = d.user
        this.perms = d.user.perms || this.perms
        this.roles = d.user.roles || this.roles
        localStorage.setItem('at', d.accessToken)
        localStorage.setItem('rt', d.refreshToken)
        return true
      } catch {
        return false
      }
    },
    async logout() {
      try {
        await logoutApi(this.refreshToken)
      } finally {
        this.reset()
      }
    },
    reset() {
      this.accessToken = ''
      this.refreshToken = ''
      this.user = null
      this.perms = []
      this.roles = []
      this.loaded = false
      localStorage.removeItem('at')
      localStorage.removeItem('rt')
    }
  }
})
