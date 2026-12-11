-- 490 刀模设计组改黄色警示（GROUP_ANY → GROUP_ANY_WARN，任务码 dev-20261211-020）
-- 依据：jjx-docs/reference/attachment-image-rules-dev-20261210.md 中刀模设计组 6 个类型标“警示”；
--       只改级别，不动编码/名称/组号/打印位置。幂等：只改仍为 GROUP_ANY 的行。
UPDATE sys_attachment_type
SET required_level = 'GROUP_ANY_WARN', update_by = 'lead', update_time = NOW()
WHERE type_code IN ('ENG_DD_FE', 'ENG_DD_FB', 'ENG_DD_RE', 'ENG_DD_RB', 'ENG_DD_FIN', 'ENG_DD_EMB')
  AND required_level = 'GROUP_ANY'
  AND deleted = 0;
