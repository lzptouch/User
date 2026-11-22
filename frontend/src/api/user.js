import request from '@/utils/request'

export const pageUsers = params => request.get('/users/page', { params })
export const getUser = id => request.get(`/users/${id}`)
export const createUser = data => request.post('/users', data)
export const updateUser = (id, data) => request.put(`/users/${id}`, data)
export const updateUserStatus = (id, status) => request.put(`/users/${id}/status`, { status })
export const resetPassword = id => request.put(`/users/${id}/password/reset`)
export const assignRoles = (id, roleIds) => request.put(`/users/${id}/roles`, { roleIds })
export const roleOptions = () => request.get('/roles/options')
