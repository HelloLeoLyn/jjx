-- DRAFT ONLY / dev-20261202-011 / candidate 430 (recheck ledger and directory before promotion).
-- This directory is excluded from db-migrate.sh automatic inventory.
-- Do not run on jjx_erp_db until retirement code is deployed, new-chain checks pass,
-- Owner has manually backed up (excluding hr_employee), and explicitly authorized physical retirement.
-- Promote to migrations/ with a fresh number, then use db-migrate.sh --file ... --yes --task ... --backup ... .
-- Session opt-in is required in addition to those approvals; draft tests use random isolated schemas only.
-- On authorized promotion, add SET @jjx_allow_legacy_printing_retirement=1 at the start of the reviewed formal file.
-- A SET in a different mysql connection does not reach db-migrate.sh; never bypass its backup/ledger guards.
-- Never SET FOREIGN_KEY_CHECKS=0. No data UPDATE/DELETE. Retain old identity columns and all new/history facts.
DELIMITER $$
DROP PROCEDURE IF EXISTS jjx_retire_legacy_printing_011$$
CREATE PROCEDURE jjx_retire_legacy_printing_011()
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
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Retirement draft requires explicit approval and session opt-in';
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
    IF EXISTS(SELECT 1 FROM information_schema.KEY_COLUMN_USAGE WHERE CONSTRAINT_SCHEMA=DATABASE()
      AND REFERENCED_TABLE_NAME IN ('print_artwork','print_artwork_version','print_style','print_film','print_film_pattern','print_film_copy','print_film_copy_pattern','print_film_request') AND NOT ((TABLE_NAME='engineering_screen_plate' AND CONSTRAINT_NAME='fk_screen_plate_copy') OR (TABLE_NAME='engineering_screen_plate_pattern' AND CONSTRAINT_NAME='fk_screen_plate_pattern_artwork') OR (TABLE_NAME='print_artwork' AND CONSTRAINT_NAME='fk_print_artwork_default_version') OR (TABLE_NAME='print_artwork_version' AND CONSTRAINT_NAME='fk_print_artwork_version_artwork') OR (TABLE_NAME='print_film_copy' AND CONSTRAINT_NAME='fk_print_film_copy_layout') OR (TABLE_NAME='print_film_copy' AND CONSTRAINT_NAME='fk_print_film_copy_parent') OR (TABLE_NAME='print_film_copy' AND CONSTRAINT_NAME='fk_print_film_copy_request') OR (TABLE_NAME='print_film_copy_pattern' AND CONSTRAINT_NAME='fk_print_film_copy_pattern_artwork') OR (TABLE_NAME='print_film_copy_pattern' AND CONSTRAINT_NAME='fk_print_film_copy_pattern_copy') OR (TABLE_NAME='print_film_pattern' AND CONSTRAINT_NAME='fk_print_film_pattern_artwork') OR (TABLE_NAME='print_film_pattern' AND CONSTRAINT_NAME='fk_print_film_pattern_film') OR (TABLE_NAME='print_film_request' AND CONSTRAINT_NAME='fk_print_film_request_film') OR (TABLE_NAME='print_film_request' AND CONSTRAINT_NAME='fk_print_film_request_version') OR (TABLE_NAME='print_use_segment' AND CONSTRAINT_NAME='fk_print_use_segment_version'))) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Unknown legacy printing foreign key; review dependencies first';
    END IF;
    IF EXISTS(SELECT 1 FROM engineering_screen_plate WHERE version_id IS NOT NULL OR film_copy_id IS NOT NULL)
      OR EXISTS(SELECT 1 FROM engineering_screen_plate_pattern)
      OR EXISTS(SELECT 1 FROM print_use_segment WHERE version_id IS NOT NULL)
      OR EXISTS(SELECT 1 FROM engineering_routing_item WHERE artwork_version_id IS NOT NULL)
      OR EXISTS(SELECT 1 FROM sales_sample_process WHERE artwork_version_id IS NOT NULL)
      OR EXISTS(SELECT 1 FROM sys_attachment_ref WHERE source_type='print_artwork_version')
      OR EXISTS(SELECT 1 FROM engineering_resource_product_rel WHERE resource_type='ARTWORK') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Legacy identities remain outside old tables; retirement stopped';
    END IF;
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
CALL jjx_retire_legacy_printing_011()$$
DROP PROCEDURE jjx_retire_legacy_printing_011$$
DELIMITER ;
-- DDL is not transactionally reversible. Roll back only using reviewed application version + Owner backup.
-- Verify: eight old tables/FKs absent; new film/style/copy/plate/use counts and frozen snapshots unchanged.
