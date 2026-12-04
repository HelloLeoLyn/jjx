-- dev-20261204-003：Excel第2631行备注是数值0，不是空值。
-- 441对照脚本将该数值误当空，本迁移恢复原显示文本；只在原值为空时更新，不覆盖后续人工编辑。
UPDATE engineering_die SET remark='0' WHERE die_no='DM-002055' AND remark IS NULL;
SELECT die_no,remark FROM engineering_die WHERE die_no='DM-002055';
