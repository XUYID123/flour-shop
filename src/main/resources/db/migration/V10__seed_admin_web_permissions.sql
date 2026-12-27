-- Stage A0: Seed minimal least-privilege permissions for merchant PC admin-web and grant to ADMIN role.
INSERT INTO permission (permission_code, permission_name) VALUES
    ('user:read:any', '后台查询客户列表'),
    ('user:tier:write', '修改客户等级'),
    ('product:read:any', '后台查询全量商品与等级价'),
    ('inventory:read', '后台查询库存汇总与批次'),
    ('dashboard:read', '查看经营概览');

INSERT INTO role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM `role` r
CROSS JOIN permission p
WHERE r.role_code = 'ADMIN'
  AND p.permission_code IN (
      'user:read:any', 'user:tier:write', 'product:read:any', 'inventory:read', 'dashboard:read'
  );
