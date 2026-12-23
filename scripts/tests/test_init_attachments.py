#!/usr/bin/env python3
"""初始化附件清理回归：仅SQLite临时夹具及模拟mysql，不连接业务库、不执行真实清库。

危险等级：🟡 临时夹具；前置：Python 3、bash。用法：python3 scripts/tests/test_init_attachments.py
"""
import os
from pathlib import Path
import re
import shlex
import sqlite3
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
SQL = (ROOT / 'jjx-docs/sql/00_init_data.sql').read_text(encoding='utf-8-sig')
SCRIPT = ROOT / 'scripts/db-init-data.sh'
SHELL = SCRIPT.read_text()
DELETES = re.findall(r'^DELETE FROM .*;$', SQL, re.M)
REF_DELETE = next(line for line in DELETES if line.startswith('DELETE FROM `sys_attachment_ref`'))
REF_PREDICATE = REF_DELETE.split(' WHERE ', 1)[1].removesuffix(';')
CHECKER = SHELL[SHELL.index('check_retained_attachment_product_refs() {'):
                SHELL.index('\ncheck_retained_attachment_product_refs\n')]
MYSQL = r'''#!/usr/bin/env python3
import os, re, sqlite3, sys
if '-e' not in sys.argv:
    sys.exit('fixture refuses unexpected SQL execution')
query = sys.argv[sys.argv.index('-e') + 1]
if os.environ.get('INIT_TEST_QUERY_FAILURE') == '1' and query.startswith('SELECT source_type,'):
    sys.exit('fixture database read failure')
if not query.lstrip().upper().startswith('SELECT '):
    sys.exit('fixture refuses writes')
with sqlite3.connect(os.environ['INIT_TEST_DB']) as db:
    if 'information_schema.tables' in query:
        match = re.search(r"table_name='([^']+)'", query)
        if match:
            rows = db.execute("SELECT COUNT(*) FROM sqlite_master WHERE type='table' AND name=?", (match.group(1),))
        else:
            rows = db.execute("SELECT name FROM sqlite_master WHERE type='table' ORDER BY name")
    else:
        rows = db.execute(query)
    for row in rows:
        print('\t'.join(str(value) if value is not None else '' for value in row))
'''


class InitAttachmentCleanupTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory(prefix='jjx-init-attachments-')
        self.addCleanup(temp.cleanup)
        self.temp = Path(temp.name)
        self.dbfile = self.temp / 'fixture.sqlite'
        self.db = sqlite3.connect(self.dbfile)
        self.addCleanup(self.db.close)
        self.db.execute('PRAGMA foreign_keys=ON')
        self.db.executescript('''
            CREATE TABLE quality_template_registry(id INTEGER PRIMARY KEY,file_id INTEGER);
            INSERT INTO quality_template_registry VALUES(1,200);
            CREATE TABLE engineering_resource_product_rel(id INTEGER PRIMARY KEY,resource_type TEXT,product_id INTEGER);
            CREATE TABLE sys_task(id INTEGER PRIMARY KEY,kanban_module TEXT);
            CREATE TABLE film_copy(copy_id INTEGER PRIMARY KEY,parent_copy_id INTEGER);
            CREATE TABLE film(film_id INTEGER PRIMARY KEY,parent_film_id INTEGER);
            CREATE TABLE ink_ledger(ledger_id INTEGER PRIMARY KEY,reverse_of INTEGER);
            CREATE TABLE inventory_iqc_batch(batch_id INTEGER PRIMARY KEY,parent_batch_id INTEGER);
            CREATE TABLE manufacturing_requirement_allocation(id INTEGER PRIMARY KEY,parent_allocation_id INTEGER);
            CREATE TABLE production_order(order_id INTEGER PRIMARY KEY,parent_order_id INTEGER);
            CREATE TABLE production_task(task_id INTEGER PRIMARY KEY,parent_task_id INTEGER);
            CREATE TABLE inventory_material(material_id INTEGER PRIMARY KEY,product_id INTEGER,material_code TEXT,material_name TEXT,
                supplier_material_name TEXT,default_warehouse_id INTEGER,unit TEXT,unit_alt TEXT,attribute_json TEXT);
            CREATE TABLE inventory_item(id INTEGER PRIMARY KEY,item_type TEXT,source_id INTEGER);
            CREATE TABLE sys_number_sequence(id INTEGER PRIMARY KEY,sequence_key TEXT,period_key TEXT,current_value INTEGER);
            CREATE TABLE product(product_id INTEGER PRIMARY KEY);
            CREATE TABLE product_work_spec_version(id INTEGER PRIMARY KEY,product_id INTEGER);
            CREATE TABLE product_work_spec_item(id INTEGER PRIMARY KEY,version_id INTEGER REFERENCES product_work_spec_version(id));
            CREATE TABLE engineering_die(die_id INTEGER PRIMARY KEY,predecessor_id INTEGER REFERENCES engineering_die(die_id));
            CREATE TABLE sys_attachment(id INTEGER PRIMARY KEY);
            CREATE TABLE sys_attachment_ref(id INTEGER PRIMARY KEY,attachment_id INTEGER REFERENCES sys_attachment(id),
                source_type TEXT NOT NULL,source_id INTEGER,product_id INTEGER REFERENCES product(product_id) ON DELETE RESTRICT,
                product_code TEXT,deleted INTEGER DEFAULT 0,ref_state TEXT DEFAULT 'active');
            INSERT INTO sys_attachment VALUES(100),(200);
            INSERT INTO product VALUES(1),(2),(3),(4),(5),(6),(7);
            INSERT INTO product_work_spec_version VALUES(1,3),(2,4);
            INSERT INTO product_work_spec_item VALUES(1,1),(2,2);
        ''')
        tables = set(re.findall(r'^DELETE FROM `(\w+)`', SQL, re.M))
        tables.update(re.search(r'BASELINE_TABLES=\(([^)]*)\)', SHELL).group(1).split())
        tables.update(re.search(r'RETAINED_TABLES=\(([^)]*)\)', SHELL).group(1).split())
        for table in sorted(tables):
            self.db.execute(f'CREATE TABLE IF NOT EXISTS "{table}"(id INTEGER PRIMARY KEY)')
        # 复现业务库：1条销售引用+6条规范引用；另覆盖产品、软删、确认图和共用文件。
        self.ref(1, 'sales_order', 3)
        for ident in range(2, 8):
            self.ref(ident, 'work_spec', 4)
        self.ref(8, 'product', 4)
        self.ref(9, 'quality', None)
        self.ref(10, 'work_spec', 3, deleted=1)
        self.ref(11, 'order_confirmation_item', 3)
        self.ref(12, 'sales_order_confirmation_document', 3)
        self.ref(13, 'work_spec', None, code='OLD-CODE')
        self.db.commit()
        self.client = self.temp / 'mysql'
        self.client.write_text(MYSQL)
        self.client.chmod(0o755)

    def ref(self, ident, source, product, code=None, deleted=0):
        self.db.execute('INSERT INTO sys_attachment_ref(id,attachment_id,source_type,source_id,product_id,product_code,deleted) '
                        'VALUES(?,100,?,1,?,?,?)', (ident, source, product, code, deleted))

    def snapshot(self):
        return '\n'.join(self.db.iterdump())

    def environment(self, failure=False):
        return dict(os.environ, PATH=str(self.temp) + ':' + os.environ['PATH'],
                    MYSQL_BIN_DIR=str(self.temp), DB_HOST='fixture-only.invalid', DB_PORT='1',
                    DB_PASS='fixture-only', INIT_TEST_DB=str(self.dbfile),
                    INIT_TEST_QUERY_FAILURE=str(int(failure)))

    def check(self, failure=False, predicate=REF_PREDICATE):
        self.db.commit()
        context = '''set -euo pipefail
say() { printf '%s\\n' "$*"; }
ok() { say "$*"; }
warn() { say "$*"; }
die() { say "$*" >&2; exit 1; }
DB_NAME=fixture
declare -A PARTIAL_PRED=()
'''
        context += 'MYSQL=(' + shlex.quote(str(self.client)) + ')\n'
        if predicate:
            context += 'PARTIAL_PRED[sys_attachment_ref]=' + shlex.quote(predicate) + '\n'
        return subprocess.run(['bash', '-s'], input=context + CHECKER + '\ncheck_retained_attachment_product_refs\n',
                              text=True, capture_output=True, env=self.environment(failure), timeout=20)

    def cleanup(self):
        self.db.execute('BEGIN')
        for statement in DELETES:
            try:
                self.db.execute(statement)
            except sqlite3.Error as error:
                raise type(error)(f'{statement}: {error}') from error
        self.db.commit()

    def test_real_delete_plan_handles_current_refs_preserving_files_and_other_sources(self):
        self.assertLess(DELETES.index(REF_DELETE), DELETES.index('DELETE FROM `product`;'))
        self.cleanup()
        self.assertEqual(0, self.db.execute('SELECT COUNT(*) FROM product').fetchone()[0])
        self.assertEqual([(9, 'quality')], self.db.execute('SELECT id,source_type FROM sys_attachment_ref').fetchall())
        self.assertEqual([(100,), (200,)], self.db.execute('SELECT id FROM sys_attachment').fetchall())

    def test_foreign_keys_still_roll_back_every_delete_when_unplanned_reference_exists(self):
        self.ref(20, 'purchase', 3)
        self.db.commit()
        before = self.snapshot()
        with self.assertRaises(sqlite3.IntegrityError):
            self.cleanup()
        self.db.rollback()
        self.assertEqual(before, self.snapshot())

    def test_planned_refs_pass_check_without_writing(self):
        before = self.snapshot()
        result = self.check()
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        self.assertEqual(before, self.snapshot())

    def test_retained_product_id_or_code_even_soft_deleted_blocks_with_source(self):
        for product, code in ((3, None), (None, 'OLD-CODE')):
            with self.subTest(product=product, code=code):
                self.db.execute('DELETE FROM sys_attachment_ref WHERE id=20')
                self.ref(20, 'purchase', product, code, deleted=1)
                self.db.commit()
                before = self.snapshot()
                result = self.check()
                self.assertNotEqual(0, result.returncode)
                self.assertIn('purchase', result.stdout)
                self.assertIn('未执行清理', result.stderr)
                self.assertEqual(before, self.snapshot())

    def test_missing_parsed_predicate_and_query_failure_are_visible_and_block(self):
        result = self.check(predicate='')
        self.assertNotEqual(0, result.returncode)
        self.assertIn('未解析到附件引用清理条件', result.stderr)
        result = self.check(failure=True)
        self.assertNotEqual(0, result.returncode)
        self.assertIn('fixture database read failure', result.stderr)
        self.assertIn('未执行清理', result.stderr)

    def test_full_script_preview_checks_references_without_writing(self):
        before = self.snapshot()
        result = subprocess.run(['bash', str(SCRIPT)], text=True, capture_output=True,
                                env=self.environment(), cwd=ROOT, timeout=30)
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        self.assertIn('附件产品关联预检通过', result.stdout)
        self.assertEqual(before, self.snapshot())
        self.assertLess(SHELL.index('\ncheck_retained_attachment_product_refs\n'), SHELL.index("printf '人工确认"))

    def test_full_script_preview_blocks_retained_references_without_writing(self):
        self.ref(20, 'engineering_die', 3)
        self.db.commit()
        before = self.snapshot()
        result = subprocess.run(['bash', str(SCRIPT)], text=True, capture_output=True,
                                env=self.environment(), cwd=ROOT, timeout=30)
        self.assertNotEqual(0, result.returncode)
        self.assertIn('engineering_die', result.stdout)
        self.assertIn('未执行清理', result.stderr)
        self.assertEqual(before, self.snapshot())


if __name__ == '__main__':
    unittest.main()
