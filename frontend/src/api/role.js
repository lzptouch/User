import request from '@/utils/request'

export const listRoles = () => request.get('/roles')
export const createRole = data => request.post('/roles', data)
export const updateRole = (id, data) => request.put(`/roles/${id}`, data)
export const deleteRole = id => request.delete(`/roles/${id}`)
export const bindPerms = (id, permIds) => request.put(`/roles/${id}/perms`, { permIds })

export const listPermissions = () => request.get('/permissions')
export const createPermission = data => request.post('/permissions', data)
export const updatePermission = (id, data) => request.put(`/permissions/${id}`, data)
export const deletePermission = id => request.delete(`/permissions/${id}`)

/* ===== 数据权限（行级）===== */
export const listOrgs = () => request.get('/orgs')
export const saveRoleDataScope = (id, data) => request.put(`/roles/${id}/data-scope`, data)
export const saveFieldPolicy = (id, data) => request.put(`/roles/${id}/field-policy`, data)
export const myFieldPolicies = () => request.get('/my/field-policies')
