"""刀模附件清理隔离回归：仅SQLite临时库，不连接业务库、不执行真实清库。

危险等级：🟡 临时夹具；前置：Python 3、bash；--help由unittest提供。
"""
import os
from pathlib import Path
import re
import shutil
import sqlite3
import subprocess
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
SHELL = ROOT / 'scripts/db-clean-test-data.sh'
SQL = ROOT / 'jjx-docs/sql/00_clean_test_data.sql'


def product_plan(include=True):
    return '\n'.join(
        line.removeprefix('-- INCLUDE_PRODUCTS: ')
        for line in SQL.read_text(encoding='utf-8-sig').splitlines()
        if include or not line.startswith('-- INCLUDE_PRODUCTS: '))


class DieAttachmentCleanupTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(prefix='jjx-die-clean-')
        self.addCleanup(self.temp.cleanup)
        self.dbfile = Path(self.temp.name) / 'fixture.sqlite'
        self.db = sqlite3.connect(self.dbfile)
        self.addCleanup(self.db.close)
        self.db.executescript('''
            CREATE TABLE sys_attachment(id INTEGER PRIMARY KEY,biz_type TEXT);
            CREATE TABLE quality_template_registry(file_id INTEGER);
            CREATE TABLE sys_attachment_ref(
                id INTEGER PRIMARY KEY, attachment_id INTEGER,source_type TEXT,
                source_id INTEGER,product_id INTEGER,product_code TEXT,
                deleted INTEGER DEFAULT 0,ref_state TEXT DEFAULT 'active',
                update_by TEXT,update_time TEXT);
            CREATE UNIQUE INDEX ref_active ON sys_attachment_ref(
                attachment_id,source_type,source_id,COALESCE(product_id,0)) WHERE deleted=0;
            CREATE TABLE inventory_material(product_id INTEGER);
            CREATE TABLE sys_tag_rel(biz_type TEXT);
        ''')

    def ref(self, ident, source, product=None, code=None, attachment=None, deleted=0):
        attachment = ident if attachment is None else attachment
        self.db.execute('INSERT OR IGNORE INTO sys_attachment VALUES (?,?)', (attachment, 'product'))
        self.db.execute('''INSERT INTO sys_attachment_ref
            (id,attachment_id,source_type,source_id,product_id,product_code,deleted)
            VALUES (?,?,?,99,?,?,?)''', (ident,attachment,source,product,code,deleted))
        self.db.commit()

    def check(self, include=True, failure=False):
        bash = shutil.which('bash')
        if not bash and os.name == 'nt':
            candidate = Path('C:/Program Files/Git/bin/bash.exe')
            if candidate.exists():
                bash = str(candidate)
        if not bash:
            self.skipTest('bash unavailable')
        text = SHELL.read_text(encoding='utf-8')
        function = text[text.index('check_retained_product_refs() {'):text.index('\ncheck_retained_product_refs\n')]
        deletes = re.findall(r'^DELETE FROM sys_attachment_ref WHERE (.*);$', product_plan(include), re.M)
        # Feed the checker the same conditions parsed from the real activated SQL plan.
        def quote(value):
            return "'" + value.replace("'", "'\\''") + "'"
        script = '''set -euo pipefail
say() { printf '%s\\n' "$*"; }
ok() { say "$*"; }
warn() { say "$*"; }
die() { say "$*" >&2; exit 1; }
mock_schema() {
    printf 'sys_attachment_ref\\tproduct_id\\r\\n'
    printf 'sys_attachment_ref\\tproduct_code\\r\\n'
    printf 'inventory_material\\tproduct_id\\r\\n'
}
MYSQL=(mock_schema)
DB_NAME=fixture
TRUNCATE_TABLES=()
db_count() { "$DIE_TEST_PYTHON" "$DIE_TEST_HARNESS" --query "$DIE_TEST_DB" "$1"; }
'''
        script += f'INCLUDE_PRODUCTS={int(include)}\n'
        script += 'DELETE_TABLES=(' + ' '.join('sys_attachment_ref' for _ in deletes) + ')\n'
        script += 'DELETE_WHERES=(' + ' '.join(quote(x) for x in deletes) + ')\n'
        script += function + '\ncheck_retained_product_refs\n'
        env = dict(os.environ, DIE_TEST_PYTHON=sys.executable,
                   DIE_TEST_HARNESS=str(Path(__file__).resolve()), DIE_TEST_DB=str(self.dbfile),
                   DIE_TEST_FAILURE=str(int(failure)))
        return subprocess.run([bash, '-s'], input=script, encoding='utf-8',
                              capture_output=True, env=env, cwd=ROOT, timeout=30)

    def test_planned_work_spec_and_product_refs_do_not_block(self):
        for ident, source in enumerate(('work_spec', 'product', 'print_artwork_version'), 1):
            self.ref(ident, source, 999, 'OLD')
        r = self.check()
        self.assertEqual(0, r.returncode, r.stdout+r.stderr)
        self.assertEqual(3, self.db.execute('SELECT COUNT(*) FROM sys_attachment_ref').fetchone()[0])

    def test_die_context_is_previewed_without_writing(self):
        self.ref(1, 'engineering_die', 999, 'OLD')
        self.ref(2, 'engineering_die', None, 'CODE-ONLY', deleted=1)
        r = self.check()
        self.assertEqual(0, r.returncode, r.stdout+r.stderr)
        self.assertIn('计划解除 2 条', r.stdout)
        self.assertEqual((999, 'OLD'), self.db.execute('SELECT product_id,product_code FROM sys_attachment_ref WHERE id=1').fetchone())

    def test_other_retained_sources_still_block_id_and_code(self):
        for product, code in ((999,None), (None,'OLD')):
            with self.subTest(product=product,code=code):
                self.db.execute('DELETE FROM sys_attachment_ref')
                self.ref(1, 'inventory_material', product, code)
                r = self.check()
                self.assertNotEqual(0, r.returncode)
                self.assertIn('sys_attachment_ref.product_', r.stdout)

    def test_product_refs_in_retained_non_attachment_table_still_block(self):
        self.db.execute('INSERT INTO inventory_material VALUES (999)')
        self.db.commit()
        r = self.check()
        self.assertNotEqual(0, r.returncode)
        self.assertIn('inventory_material.product_id', r.stdout)

    def test_die_nullification_collision_blocks_without_merging(self):
        self.ref(1, 'engineering_die', 1, attachment=10)
        self.ref(2, 'engineering_die', 2, attachment=10)
        r = self.check()
        self.assertNotEqual(0, r.returncode)
        self.assertIn('唯一键冲突', r.stderr)
        self.assertEqual(2, self.db.execute('SELECT COUNT(*) FROM sys_attachment_ref').fetchone()[0])

    def test_query_failure_is_visible_and_blocks(self):
        r = self.check(failure=True)
        self.assertNotEqual(0, r.returncode)
        self.assertIn('fixture read failure', r.stderr)

    def test_real_cleanup_statements_keep_die_files_and_refs_but_detach_context(self):
        self.ref(1, 'engineering_die', 999, 'OLD')
        self.ref(2, 'work_spec', 999)
        self.ref(3, 'product', 999, attachment=1)  # 与刀模共用同一产品来源图片
        self.ref(4, 'engineering_die', None, 'CODE-ONLY', deleted=1)
        # 包含带删除标记的刀模引用；产品来源的共用图片也应保留。
        for line in product_plan().splitlines():
            if re.match(r'^DELETE FROM (sys_attachment|sys_attachment_ref) WHERE ', line):
                self.db.execute(line)
            if line.startswith('UPDATE sys_attachment_ref '):
                self.db.execute(line.replace('NOW()', 'CURRENT_TIMESTAMP'))
        self.assertEqual([(1,),(4,)], self.db.execute('SELECT id FROM sys_attachment ORDER BY id').fetchall())
        self.assertEqual([(1,'engineering_die',99,None,None),(4,'engineering_die',99,None,None)],
                         self.db.execute('SELECT id,source_type,source_id,product_id,product_code FROM sys_attachment_ref ORDER BY id').fetchall())

    def test_domain_mode_does_not_detach_products(self):
        self.ref(1, 'engineering_die', 999, 'OLD')
        r = self.check(include=False)
        self.assertEqual(0, r.returncode, r.stdout+r.stderr)
        self.assertNotIn('UPDATE sys_attachment_ref ', product_plan(False))
        self.assertEqual((999,'OLD'), self.db.execute('SELECT product_id,product_code FROM sys_attachment_ref').fetchone())


if __name__ == '__main__':
    if len(sys.argv) > 1 and sys.argv[1] == '--query':
        if os.environ.get('DIE_TEST_FAILURE') == '1':
            sys.exit('fixture read failure')
        with sqlite3.connect(sys.argv[2]) as fixture:
            print(fixture.execute(sys.argv[3]).fetchone()[0])
    else:
        unittest.main()
