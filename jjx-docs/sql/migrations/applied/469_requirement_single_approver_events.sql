-- 469_requirement_single_approver_events.sql
-- 任务码：dev-20261209-007
-- 目的：需求审核改“一人通过”后，通知收件人、文案、跳转同步；不再提四部门会签。
-- 收件人：暂挂超级管理员（role 1）；操作人把 biz:requirement:approve 授给具体岗位后，
--         只需把 target_role 改成对应角色 ID，无需改代码。
-- 影响：仅 sys_event_config 三行数据的文案/收件人/跳转，不动事件机制与其他配置。
-- 幂等：是（按 event_code 定位，重复执行写入相同值）。
-- 回滚：把 target_role 改回 [17, 28, 26, 22, 29] 并还原文案。
SET NAMES utf8mb4;

UPDATE sys_event_config
SET title = '需求【{requirementNo}】已提交，待审核',
    content = '需求「{title}」已提交审核，请到 业务管理-需求管理 审核（一人通过即通过）。',
    target_role = '[1]',
    jump_path = '/biz/requirement'
WHERE event_code = 'biz.requirement.submitted';

UPDATE sys_event_config
SET title = '需求【{requirementNo}】审核通过'
WHERE event_code = 'biz.requirement.approved';

UPDATE sys_event_config
SET title = '需求【{requirementNo}】审核未通过'
WHERE event_code = 'biz.requirement.rejected';