import request from '@/utils/request'

export const captchaApi = () => request.get('/auth/captcha')
export const loginApi = data => request.post('/auth/login', data)
export const registerApi = data => request.post('/auth/register', data)
export const refreshApi = refreshToken => request.post('/auth/refresh', { refreshToken })
export const logoutApi = refreshToken => request.post('/auth/logout', { refreshToken })
export const profileApi = () => request.get('/profile')
