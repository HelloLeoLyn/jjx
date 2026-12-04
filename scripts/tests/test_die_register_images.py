import importlib.util
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
import uuid
from zipfile import ZipFile

spec = importlib.util.spec_from_file_location("die_images", Path(__file__).parents[1] / "die-register-images-import.py")
m = importlib.util.module_from_spec(spec)
spec.loader.exec_module(m)
PNG = bytes.fromhex("89504e470d0a1a0a0000000d49484452000000010000000108060000001f15c4890000000b49444154789c636000020000050001a5f645400000000049454e44ae426082")


class PicturePlanTest(unittest.TestCase):
    def fixture(self, path):
        with ZipFile(path, "w") as z:
            z.writestr("xl/sharedStrings.xml", '<sst xmlns="'+m.NS['s']+'"><si><t>AD-001</t></si><si><t>AD-002</t></si></sst>')
            z.writestr("xl/worksheets/sheet1.xml", '<worksheet xmlns="'+m.NS['s']+'"><sheetData><row r="2"><c r="A2" t="s"><v>0</v></c></row><row r="3"><c r="A3" t="s"><v>1</v></c></row><row r="4"><c r="A4" t="s"><v>0</v></c></row></sheetData></worksheet>')
            parts = []
            for row in [1, 2, 3]:
                parts.append(f'<x:twoCellAnchor><x:from><x:col>1</x:col><x:row>{row}</x:row></x:from><x:pic><x:blipFill><a:blip r:embed="rId1"/></x:blipFill></x:pic></x:twoCellAnchor>')
            z.writestr("xl/drawings/drawing1.xml", '<x:wsDr xmlns:x="'+m.NS['d']+'" xmlns:a="'+m.NS['a']+'" xmlns:r="'+m.NS['r']+'">'+''.join(parts)+'</x:wsDr>')
            z.writestr("xl/drawings/_rels/drawing1.xml.rels", '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Target="../media/image1.png"/></Relationships>')
            z.writestr("xl/media/image1.png", PNG)

    def test_anchors_duplicate_last_row_and_shared_die_content_dedup(self):
        with tempfile.TemporaryDirectory() as temp:
            source = Path(temp) / "source.xlsx";self.fixture(source)
            media, records, last = m.read_source(source)
            self.assertEqual([r['row'] for r in records], [2, 3, 4])
            groups, skipped = m.plan(records, last, {"AD-001": {7: "DM-000007"}, "AD-002": {7: "DM-000007"}})
            self.assertEqual(len(groups), 1);self.assertEqual(len(groups[0]['sources']), 2)
            self.assertEqual(skipped[0]['row'], 2);self.assertIn('重复', skipped[0]['reason'])
            self.assertEqual(media['xl/media/image1.png'], PNG)

    def test_missing_and_ambiguous_models_are_preserved_not_guessed(self):
        records = [{"row": 2, "model": "A-001", "sha256": "x"}, {"row": 3, "model": "B-001", "sha256": "y"}]
        groups, skipped = m.plan(records, {"A-001": 2, "B-001": 3}, {"B-001": {1: "DM-1", 2: "DM-2"}})
        self.assertEqual(groups, []);self.assertEqual(len(skipped), 2)
        self.assertIn('未导入', skipped[0]['reason']);self.assertIn('多条', skipped[1]['reason'])

    def test_originals_and_pngs_keep_hash_scope_and_refuse_overwrite(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp);rendered = root / 'rendered';rendered.mkdir();(rendered / 'image1.png').write_bytes(PNG)
            raw = b'original-emf-bytes';sha = m.digest(raw)
            groups = [{"die_id": 7, "die_no": "DM-000007", "sha256": sha, "media": "xl/media/image1.emf",
                       "sources": [{"row": 4, "column": 2, "model": "AD-001"}]}]
            files = m.file_entries(groups, {"xl/media/image1.emf": raw}, rendered, root / 'upload', 'source')
            self.assertEqual(len(files), 2);self.assertEqual({f['file_role'] for f in files}, {'ORIGINAL', 'PRINT'})
            self.assertEqual((root / 'upload' / files[0]['file_path']).read_bytes(), raw)
            again = m.file_entries(groups, {"xl/media/image1.emf": raw}, rendered, root / 'upload', 'source')
            self.assertEqual(files, again)
            target = root / 'upload' / files[0]['file_path'];target.write_bytes(b'user-changed')
            with self.assertRaises(ValueError):m.file_entries(groups, {"xl/media/image1.emf": raw}, rendered, root / 'upload', 'source')


@unittest.skipUnless(os.environ.get('JJX_DIE_IMAGE_MYSQL_TEST') == '1', 'isolated MySQL test opt-in')
class PictureMysqlTest(unittest.TestCase):
    def run_sql(self, sql, schema=None, check=True):
        args = ['mysql', '-h127.0.0.1', '-uroot', '--default-character-set=utf8mb4', '-N', '-B']
        if schema:args.append(schema)
        return subprocess.run(args, input=sql, capture_output=True, text=True,
                              env={**os.environ, 'MYSQL_PWD': os.environ.get('DB_PASS', '123456')}, check=check)

    def setUp(self):
        self.schema = 'jjx_die_image_test_' + uuid.uuid4().hex
        self.run_sql(f'CREATE DATABASE {self.schema} CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci')
        self.run_sql(';'.join(f'CREATE TABLE {t} LIKE jjx_erp_db.{t}' for t in ['engineering_die', 'sys_attachment', 'sys_attachment_ref'])+';', self.schema)
        self.run_sql("INSERT INTO engineering_die(die_id,die_no,die_name) VALUES(7,'DM-000007','刀模')", self.schema)

    def tearDown(self):
        self.run_sql('DROP DATABASE '+self.schema)

    def entries(self):
        return [{'upload_key': 'a'*64, 'die_id': 7, 'die_no': 'DM-000007', 'file_name': '原图.png', 'file_path': 'engineering_die/test.png',
                 'file_size': 10, 'sha256': 'b'*64, 'file_type': 'image/png', 'drawing_no': 'DM-000007-XLSX',
                 'drawing_name': '原表图片', 'file_role': 'ORIGINAL', 'remark': '来源行4', 'sort_order': 1}]

    def test_attachment_and_reference_insert_is_idempotent(self):
        sql = m.migration_sql(self.entries(), 999)
        self.run_sql(sql, self.schema);self.run_sql(sql, self.schema)
        result = self.run_sql("SELECT COUNT(*) FROM sys_attachment;SELECT COUNT(*) FROM sys_attachment_ref;SELECT upload_state FROM sys_attachment;SELECT source_type,ref_state FROM sys_attachment_ref;", self.schema).stdout
        self.assertEqual(result.splitlines(), ['1', '1', 'BOUND', 'engineering_die\tactive'])

    def test_missing_die_rejects_without_orphan_rows(self):
        entry = self.entries();entry[0]['die_id'] = 99
        result = self.run_sql(m.migration_sql(entry, 999), self.schema, check=False)
        self.assertNotEqual(result.returncode, 0)
        self.assertEqual(self.run_sql('SELECT COUNT(*) FROM sys_attachment;SELECT COUNT(*) FROM sys_attachment_ref;', self.schema).stdout.splitlines(), ['0', '0'])

    def test_deleted_attachment_is_not_resurrected_by_repeat(self):
        sql = m.migration_sql(self.entries(), 999);self.run_sql(sql, self.schema)
        self.run_sql('UPDATE sys_attachment SET deleted=1', self.schema)
        result = self.run_sql(sql, self.schema, check=False)
        self.assertNotEqual(result.returncode, 0)
        self.assertEqual(self.run_sql('SELECT deleted FROM sys_attachment', self.schema).stdout.strip(), '1')


if __name__ == '__main__':
    unittest.main()
