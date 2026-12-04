-- dev-20261204-001：2026-12-04 10:10 导库把迁移430已退役的8张旧印刷表带回（均0行），重新物理删除。
-- Owner 2026-12-04 明确“把这些退役过的表重新删了”；今日全库备份 jjx_erp_db_backup_20261204-0909.sql（排除hr_employee）。
-- 只删空表与引用这些表的外键；不SET FOREIGN_KEY_CHECKS；不改业务数据、新模型或430账本。
SET @jjx_allow_legacy_printing_retirement=1;
DELIMITER $$
DROP PROCEDURE IF EXISTS jjx_retire_legacy_printing_436$$
CREATE PROCEDURE jjx_retire_legacy_printing_436()
BEGIN
    DECLARE finished INT DEFAULT 0;
    DECLARE table_to_check VARCHAR(64);
    DECLARE fk_table VARCHAR(64);
    DECLARE fk_name VARCHAR(64);
    DECLARE old_tables CURSOR FOR SELECT TABLE_NAME FROM information_schema.TABLES
      WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME IN ('print_artwork','print_artwork_version','print_style','print_film','print_film_pattern','print_film_copy','print_film_copy_pattern','print_film_request') ORDER BY TABLE_NAME;
    DECLARE old_fks CURSOR FOR SELECT DISTINCT TABLE_NAME,CONSTRAINT_NAME FROM information_schema.KEY_COLUMN_USAGE
      WHERE CONSTRAINT_SCHEMA=DATABASE() AND REFERENCED_TABLE_NAME IN ('print_artwork','print_artwork_version','print_style','print_film','print_film_pattern','print_film_copy','print_film_copy_pattern','print_film_request') ORDER BY TABLE_NAME,CONSTRAINT_NAME;
    DECLARE CONTINUE HANDLER FOR NOT FOUND SET finished=1;
    IF COALESCE(@jjx_allow_legacy_printing_retirement,0)<>1 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Retirement requires explicit approval and session opt-in';
    END IF;
    OPEN old_tables;
    check_tables: LOOP
        FETCH old_tables INTO table_to_check;
        IF finished=1 THEN LEAVE check_tables; END IF;
        SET @retire_sql=CONCAT('SELECT COUNT(*) INTO @retire_rows FROM `',table_to_check,'`');
        PREPARE retire_stmt FROM @retire_sql; EXECUTE retire_stmt; DEALLOCATE PREPARE retire_stmt;
        IF @retire_rows<>0 THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Legacy printing tables contain data; retirement stopped';
        END IF;
    END LOOP;
    CLOSE old_tables;
    SET finished=0;
    OPEN old_fks;
    drop_keys: LOOP
        FETCH old_fks INTO fk_table,fk_name;
        IF finished=1 THEN LEAVE drop_keys; END IF;
        SET @retire_sql=CONCAT('ALTER TABLE `',fk_table,'` DROP FOREIGN KEY `',fk_name,'`');
        PREPARE retire_stmt FROM @retire_sql; EXECUTE retire_stmt; DEALLOCATE PREPARE retire_stmt;
    END LOOP;
    CLOSE old_fks;
    DROP TABLE IF EXISTS `print_film_request`;
    DROP TABLE IF EXISTS `print_film_copy_pattern`;
    DROP TABLE IF EXISTS `print_film_copy`;
    DROP TABLE IF EXISTS `print_film_pattern`;
    DROP TABLE IF EXISTS `print_film`;
    DROP TABLE IF EXISTS `print_style`;
    DROP TABLE IF EXISTS `print_artwork_version`;
    DROP TABLE IF EXISTS `print_artwork`;
END$$
CALL jjx_retire_legacy_printing_436()$$
DROP PROCEDURE jjx_retire_legacy_printing_436$$
DELIMITER ;
-- Verify: eight old tables and their referencing FKs absent; new film/style/copy/plate/use counts unchanged.
