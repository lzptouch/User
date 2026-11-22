-- V2__seed.sql 内置角色与权限点（幂等：ON DUPLICATE KEY UPDATE）
-- 注意：admin 用户不在这里种，由 auth-service 启动时 DataInitializer 用 BCrypt 现场生成，避免明文/弱哈希进 git。
-- 同样必须显式声明连接字符集，防 docker-entrypoint 的 latin1 客户端造成中文双重编码。
SET NAMES utf8mb4;

INSERT INTO sys_role (id, role_code, role_name, remark) VALUES
  (1, 'ROLE_ADMIN',    '系统管理员', '用户中心全部权限'),
  (2, 'ROLE_OPERATOR', '运营人员',   '只读用户列表'),
  (3, 'ROLE_USER',     '普通用户',   '仅查看个人信息')
ON DUPLICATE KEY UPDATE role_name = VALUES(role_name);

INSERT INTO sys_permission (id, perm_code, perm_name, module) VALUES
  (1, 'profile:read', '查看个人信息', 'profile'),
  (2, 'user:read',    '查看用户列表', 'user'),
  (3, 'user:manage',  '用户管理',     'user'),
  (4, 'role:manage',  '角色权限管理', 'role')
ON DUPLICATE KEY UPDATE perm_name = VALUES(perm_name);

INSERT INTO sys_role_permission (role_id, perm_id) VALUES
  (1, 1), (1, 2), (1, 3), (1, 4),   -- ROLE_ADMIN：全部
  (2, 1), (2, 2),                   -- ROLE_OPERATOR：profile:read + user:read
  (3, 1)                            -- ROLE_USER：profile:read
ON DUPLICATE KEY UPDATE perm_id = perm_id;

-- 字段级权限种子在 V3（sys_field_permission 表由 V3 创建，V2 不可依赖）。
