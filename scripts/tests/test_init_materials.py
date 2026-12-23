#!/usr/bin/env python3
"""初始化物料保护回归：仅临时SQLite及模拟mysql，绝不连接业务库或真实清库。
危险等级：🟡 临时夹具；前置Python3、bash；用法python3 scripts/tests/test_init_materials.py
"""
import subprocess
import unittest
import test_init_attachments as fixtures
from test_init_attachments import ROOT, SCRIPT, SHELL, SQL


class InitMaterialRetentionTest(unittest.TestCase):
    def setUp(self):
        self.fixture = fixtures.InitAttachmentCleanupTest()
        self.fixture.setUp()
        self.addCleanup(self.fixture.doCleanups)
        self.db = self.fixture.db
        for ident, name in enumerate(('PC', 'PET', '压克力板', '离型纸', '保护膜', '3M9080'), 2077):
            self.db.execute('INSERT INTO inventory_material VALUES(?,NULL,?,?,?,2,?,?,?)',
                            (ident, f'RM{ident}', name, name, 'M', '㎡', '{"width_mm":195,"conversion":"LENGTH_AREA"}'))
            self.db.execute("INSERT INTO inventory_item VALUES(?,'MATERIAL',?)", (ident, ident))
        self.db.execute("INSERT INTO inventory_item VALUES(1,'PRODUCT',1)")
        self.db.execute("INSERT INTO sys_number_sequence VALUES(1,'material','GLOBAL',783)")
        self.db.execute("INSERT INTO sys_number_sequence VALUES(2,'sales_order','20261222',1)")
        self.db.execute('INSERT INTO inventory_material_classify_rule VALUES(1)')
        self.db.commit()

    def rows(self, table):
        return self.db.execute(f'SELECT * FROM {table} ORDER BY 1').fetchall()

    def preview(self, *args):
        return subprocess.run(['bash', str(SCRIPT), *args], cwd=ROOT, env=self.fixture.environment(),
                              text=True, capture_output=True, timeout=45)

    def test_actual_delete_plan_preserves_all_material_fields_rules_identities_and_counter(self):
        material = self.rows('inventory_material')
        rules = self.rows('inventory_material_classify_rule')
        identities = self.db.execute("SELECT * FROM inventory_item WHERE item_type='MATERIAL'").fetchall()
        sequence = self.db.execute("SELECT * FROM sys_number_sequence WHERE sequence_key='material'").fetchall()
        self.fixture.cleanup()
        self.assertEqual(material, self.rows('inventory_material'))
        self.assertEqual(rules, self.rows('inventory_material_classify_rule'))
        self.assertEqual(identities, self.rows('inventory_item'))
        self.assertEqual(sequence, self.rows('sys_number_sequence'))
        self.assertEqual([], self.rows('product'))
        self.assertNotIn('DELETE FROM `inventory_material`', SQL)
        self.assertIn('inventory_material inventory_material_classify_rule', SHELL)

    def test_preview_and_seed_preview_show_material_retention_without_writing(self):
        for args in ((), ('--with-seed',)):
            with self.subTest(args=args):
                before = self.fixture.snapshot()
                result = self.preview(*args)
                self.assertEqual(0, result.returncode, result.stdout + result.stderr)
                self.assertIn('inventory_material: 6 行', result.stdout)
                self.assertIn('物料保留 inventory_item: 6 行', result.stdout)
                self.assertIn('物料保留 sys_number_sequence: 1 行', result.stdout)
                self.assertIn('体检完成，未写库', result.stdout)
                self.assertEqual(before, self.fixture.snapshot())

    def test_product_link_blocks_before_cleanup_without_detaching_material(self):
        self.db.execute('UPDATE inventory_material SET product_id=1 WHERE material_id=2077')
        self.db.commit()
        before = self.fixture.snapshot()
        result = self.preview()
        self.assertNotEqual(0, result.returncode)
        self.assertIn('1 条产品关联', result.stderr)
        self.assertEqual(before, self.fixture.snapshot())

    def test_execute_from_agent_still_refused_without_writing(self):
        before = self.fixture.snapshot()
        result = self.preview('--execute')
        self.assertNotEqual(0, result.returncode)
        self.assertIn('真执行需要人工确认', result.stderr)
        self.assertEqual(before, self.fixture.snapshot())


if __name__ == '__main__':
    unittest.main()
