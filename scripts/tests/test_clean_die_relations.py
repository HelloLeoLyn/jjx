"""刀模机种关联清理口径回归（dev-20261205-005）：仅内存 SQLite，不连接业务库、不执行真实清库。

覆盖：
1）清理计划不再整表 TRUNCATE engineering_resource_product_rel（机种号是刀模台账业务键）。
2）DIE 行保留且 machine_model 不变；非 DIE 行照旧删除。
3）全量含产品时只把 DIE 行的 product_id 置空（防产品ID复用后错挂）；域模式不改关联。
4）该表仍在「清理清单」里（DELETE），不会被清理归属闸判为无归宿。

危险等级：🟡 临时夹具；前置：Python 3。用法：python3 scripts/tests/test_clean_die_relations.py
"""
from pathlib import Path
import re
import sqlite3
import unittest

ROOT = Path(__file__).resolve().parents[2]
SQL = ROOT / 'jjx-docs/sql/00_clean_test_data.sql'
REL = 'engineering_resource_product_rel'


def plan_text(include_products=True):
    lines = SQL.read_text(encoding='utf-8-sig').splitlines()
    out = []
    for line in lines:
        if line.startswith('-- INCLUDE_PRODUCTS: '):
            if not include_products:
                continue
            line = line.removeprefix('-- INCLUDE_PRODUCTS: ')
        out.append(line)
    return '\n'.join(out)


def rel_delete(sql_text):
    return re.findall(r'^DELETE FROM ' + REL + r' WHERE (.*);$', sql_text, re.M)


def rel_update(sql_text):
    return re.findall(r'^UPDATE ' + REL + r' SET (.*) WHERE (.*);$', sql_text, re.M)


class DieRelationCleanupTest(unittest.TestCase):
    def setUp(self):
        self.db = sqlite3.connect(':memory:')
        self.addCleanup(self.db.close)
        self.db.executescript(f'''
            CREATE TABLE engineering_die(
                die_id INTEGER PRIMARY KEY, die_no TEXT, del_flag TEXT DEFAULT '0');
            CREATE TABLE {REL}(
                rel_id INTEGER PRIMARY KEY, resource_type TEXT, resource_id INTEGER,
                product_id INTEGER, purpose TEXT, is_active INTEGER DEFAULT 1,
                create_by TEXT, update_by TEXT, create_time TEXT, update_time TEXT,
                machine_model TEXT);
            INSERT INTO engineering_die VALUES (24269,'DM-000001','0');
            INSERT INTO engineering_die VALUES (24270,'DM-000002','0');
            INSERT INTO {REL}(rel_id,resource_type,resource_id,product_id,is_active,machine_model)
                VALUES (1,'DIE',24269,1,1,'YL-1025');
            INSERT INTO {REL}(rel_id,resource_type,resource_id,product_id,is_active,machine_model)
                VALUES (2,'DIE',24270,NULL,1,'10圆刀');
            INSERT INTO {REL}(rel_id,resource_type,resource_id,product_id,is_active,machine_model)
                VALUES (3,'FILM',9001,1,1,NULL);
        ''')

    def apply(self, include_products=True):
        text = plan_text(include_products)
        # db-clean-test-data.sh 域模式整行丢弃 DELETE FROM（脚本第 477 行），夹具照此模拟。
        if include_products:
            for cond in rel_delete(text):
                self.db.execute(f'DELETE FROM {REL} WHERE {cond}')
        for set_clause, cond in rel_update(text):
            self.db.execute(
                f'UPDATE {REL} SET {set_clause} WHERE {cond}'.replace('NOW()', 'CURRENT_TIMESTAMP'))
        self.db.commit()

    def rows(self):
        return self.db.execute(
            f'SELECT rel_id,resource_type,resource_id,product_id,machine_model FROM {REL} ORDER BY rel_id').fetchall()

    def test_source_no_longer_truncates_relation_table(self):
        self.assertNotIn(f'TRUNCATE {REL};', SQL.read_text(encoding='utf-8-sig'))

    def test_cleanup_keeps_die_models_and_drops_other_types(self):
        self.apply()
        self.assertEqual([
            (1, 'DIE', 24269, None, 'YL-1025'),
            (2, 'DIE', 24270, None, '10圆刀'),
        ], self.rows())

    def test_full_plan_detaches_die_product_id(self):
        before = [row[3] for row in self.rows()]
        self.assertEqual([1, None, 1], before)
        self.apply()
        self.assertEqual([None, None], [row[3] for row in self.rows()])

    def test_domain_plan_does_not_touch_relation(self):
        self.apply(include_products=False)
        self.assertEqual([1, None, 1], [row[3] for row in self.rows()])
        self.assertEqual(3, len(self.rows()))

    def test_table_still_has_a_cleanup_home(self):
        """清理归属闸（check-model-baseline）按 DELETE FROM 行统计，不能因为改成 DELETE 而判无归宿。"""
        text = SQL.read_text(encoding='utf-8-sig')
        homes = set(re.findall(r'(?m)^[ \t]*DELETE[ \t]+FROM[ \t]+([A-Za-z0-9_]+)', text))
        homes |= set(re.findall(r'(?m)^[ \t]*TRUNCATE[ \t]+([A-Za-z0-9_]+)[ \t]*;', text))
        self.assertIn(REL, homes)


if __name__ == '__main__':
    unittest.main()
