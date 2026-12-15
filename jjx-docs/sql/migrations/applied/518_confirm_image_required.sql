-- dev-20261215-019：确认图设为工程图片必需项（Owner 32A）
-- 工程规范定版/发布校验读取 sys_attachment_type.required_level；
-- 把 ENG_CFM（确认图）从 OPTIONAL 改为 REQUIRED：缺确认图时工程图片页报“必需图片缺失”，作业规范定版/发布被拦。
-- 只影响之后的新版本定版/发布，不回溯历史已发布版本。
UPDATE sys_attachment_type
SET required_level = 'REQUIRED'
WHERE type_code = 'ENG_CFM' AND deleted = 0 AND is_active = 1 AND required_level <> 'REQUIRED';
