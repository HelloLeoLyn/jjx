"""品类计量默认迁移回归：仅SQLite内存夹具，不连接业务库。
危险等级：🟡 临时夹具；前置Python 3。用法：python3 scripts/tests/test_material_measurement_defaults.py
"""
import json
from pathlib import Path
import sqlite3
import unittest

ROOT = Path(__file__).resolve().parents[2]


class MaterialMeasurementDefaultsTest(unittest.TestCase):
    def test_category_defaults_preserve_custom_policies_other_schema_and_are_idempotent(self):
        db = sqlite3.connect(':memory:')
        self.addCleanup(db.close)
        db.create_function('JSON_UNQUOTE', 1, lambda value: value)
        db.executescript('''CREATE TABLE inventory_material_category(category_id INTEGER,category_code TEXT);
            CREATE TABLE inventory_attribute_template(category_id INTEGER,attribute_schema TEXT,update_by TEXT,update_time TEXT);''')
        rows = [('RAW_BASE_PET', 'M'), ('RAW_BASE_PVC', 'ROLL'), ('RAW_BASE_PMMA', 'PCS'),
                ('RAW_AUX_TAPE', 'ROLL'), ('RAW_AUX_RELEASE_PAPER', 'M'), ('RAW_AUX_ELECTRONIC_LED', 'PCS'),
                ('RAW_INK', 'KG'), ('RAW_AUX_FOAM', 'PCS'), ('RAW_AUX_OTHER', 'PCS'),
                ('RAW_BASE_OTHER', 'M'), ('SEMI', 'PCS'), ('FINISHED', 'PCS'), ('RAW_AUX_ELECTRONIC_OTHER', 'PCS'),
                ('RAW_BASE_PC', 'PCS')]
        custom = {'physicalUnit': 'PCS', 'priceUnit': 'KG', 'mode': 'PIECE_WEIGHT', 'unitWeightG': 100}
        for index, (code, unit) in enumerate(rows, 1):
            db.execute('INSERT INTO inventory_material_category VALUES (?,?)', (index, code))
            schema = {'default_unit': unit, 'fields': [{'key': 'brand'}], 'name_pattern': {'fields': []}}
            if code == 'RAW_BASE_PC': schema['measurement_defaults'] = custom
            db.execute('INSERT INTO inventory_attribute_template VALUES (?,?,NULL,NULL)', (index, json.dumps(schema)))
        db.commit()
        migration = (ROOT / 'jjx-docs/sql/migrations/516_material_measurement_defaults.sql')
        if not migration.exists(): migration = migration.parent / 'applied' / migration.name
        sql = migration.read_text().replace('START TRANSACTION;', 'BEGIN;')
        db.executescript(sql)
        policies = {}
        for (code, _), (schema,) in zip(rows, db.execute('SELECT attribute_schema FROM inventory_attribute_template ORDER BY category_id')):
            value = json.loads(schema)
            self.assertEqual([{'key': 'brand'}], value['fields'])
            self.assertEqual({'fields': []}, value['name_pattern'])
            policies[code] = value.get('measurement_defaults')
        self.assertEqual('LENGTH_AREA', policies['RAW_BASE_PET']['mode'])
        self.assertEqual('ROLL_AREA', policies['RAW_AUX_TAPE']['mode'])
        self.assertEqual('PIECE_AREA', policies['RAW_BASE_PMMA']['mode'])
        self.assertEqual({'physicalUnit': 'PCS', 'priceUnit': 'PCS', 'mode': 'SAME'}, policies['RAW_AUX_ELECTRONIC_LED'])
        self.assertEqual({'physicalUnit': 'KG', 'priceUnit': 'KG', 'mode': 'SAME'}, policies['RAW_INK'])
        self.assertEqual(custom, policies['RAW_BASE_PC'])
        for code in ('RAW_AUX_FOAM','RAW_AUX_OTHER','RAW_BASE_OTHER','SEMI','FINISHED','RAW_AUX_ELECTRONIC_OTHER'):
            self.assertIsNone(policies[code])
        before = list(db.execute('SELECT * FROM inventory_attribute_template'))
        db.executescript(sql)
        self.assertEqual(before, list(db.execute('SELECT * FROM inventory_attribute_template')))


if __name__ == '__main__': unittest.main()
