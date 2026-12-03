-- 工艺路线待晒版提醒事件（任务码 dev-20261203-020）
-- 幂等：按 event_code 唯一键插入；重复执行不改已有配置（管理员可在事件配置里调整角色/开关）。
INSERT INTO sys_event_config
(event_code,event_name,biz_module,event_type,kanban_module,priority,is_enabled,target_role,title,content,jump_path,exclude_trigger,create_time,update_time)
SELECT 'printing.route.missingplate','工艺路线待晒版提醒','printing','both','biz','high',1,'[17]',
       '工艺路线【{bizNo}】待晒版 {count} 项',
       '路线【{bizNo}】有 {count} 项印刷样式未晒版：{styleNos}。请到网版作业安排制版；网版放行后提醒自动关闭。',
       '/engineering/route',1,NOW(),NOW()
  FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM sys_event_config WHERE event_code='printing.route.missingplate');
SELECT COUNT(*) AS route_missing_plate_events FROM sys_event_config WHERE event_code='printing.route.missingplate';
