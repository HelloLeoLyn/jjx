#!/usr/bin/env python3
"""刀模登记表图片补导。🟢默认只读预演；🟡extract/prepare写文件；数据库仅经db-migrate.sh写入。
前置：任务003刀模/机种关联已导入；prepare前用DieEmfPreview渲染EMF；不启停服务，不自动备份。
"""
import argparse
import hashlib
import json
import mimetypes
import os
from pathlib import Path, PurePosixPath
import posixpath
import re
import subprocess
import xml.etree.ElementTree as ET
from zipfile import ZipFile, ZIP_DEFLATED

NS = {"s": "http://schemas.openxmlformats.org/spreadsheetml/2006/main",
      "d": "http://schemas.openxmlformats.org/drawingml/2006/spreadsheetDrawing",
      "a": "http://schemas.openxmlformats.org/drawingml/2006/main",
      "r": "http://schemas.openxmlformats.org/officeDocument/2006/relationships"}
TASK = "dev-20261204-003"


def digest(data):
    return hashlib.sha256(data).hexdigest()


def write_once(path, data):
    path = Path(path)
    if path.exists():
        if path.read_bytes() != data:
            raise ValueError(f"已有文件内容不同，禁止覆盖：{path}")
        return
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("xb") as out:
        out.write(data)


def read_source(path):
    """Read actual DrawingML picture anchors; no openpyxl picture support or image conversion loss."""
    with ZipFile(path) as book:
        media = {n: book.read(n) for n in book.namelist() if n.startswith("xl/media/") and not n.endswith("/")}
        strings = []
        if "xl/sharedStrings.xml" in book.namelist():
            strings = ["".join(n.itertext()) for n in ET.fromstring(book.read("xl/sharedStrings.xml")).findall("s:si", NS)]
        sheet = ET.fromstring(book.read("xl/worksheets/sheet1.xml"))
        cells = {c.get("r"): c for c in sheet.findall(".//s:sheetData/s:row/s:c", NS)}

        def value(key):
            c = cells.get(key)
            if c is None:
                return ""
            v = c.findtext("s:v", namespaces=NS)
            if c.get("t") == "s":
                return strings[int(v)] if v is not None else ""
            if c.get("t") == "inlineStr":
                return "".join(c.find("s:is", NS).itertext())
            return v or ""

        last = {}
        for key in cells:
            if re.fullmatch(r"A\d+", key) and int(key[1:]) > 1:
                model = value(key).strip().upper()
                if model:
                    last[model] = max(last.get(model, 0), int(key[1:]))
        records = []
        for name in sorted(book.namelist()):
            if not re.fullmatch(r"xl/drawings/drawing\d+\.xml", name):
                continue
            relpath = posixpath.join(posixpath.dirname(name), "_rels", posixpath.basename(name) + ".rels")
            rels = {r.get("Id"): r for r in ET.fromstring(book.read(relpath))}
            for ordinal, anchor in enumerate(ET.fromstring(book.read(name)), 1):
                pic = anchor.find("d:pic", NS)
                if pic is None:
                    continue
                start = anchor.find("d:from", NS)
                blip = pic.find(".//a:blip", NS)
                if start is None or blip is None:
                    raise ValueError(f"图片缺少位置或内容引用：{name}/{ordinal}")
                row = int(start.findtext("d:row", namespaces=NS)) + 1
                col = int(start.findtext("d:col", namespaces=NS)) + 1
                rid = blip.get("{" + NS["r"] + "}embed")
                rel = rels.get(rid)
                if rel is None or rel.get("TargetMode") == "External":
                    raise ValueError(f"图片为外链或引用缺失：{name}/{ordinal}")
                target = rel.get("Target", "")
                target = target.lstrip("/") if target.startswith("/") else posixpath.normpath(posixpath.join(posixpath.dirname(name), target))
                if target not in media:
                    raise ValueError(f"图片媒体不存在：{target}")
                records.append({"row": row, "column": col, "model": value("A" + str(row)).strip().upper(),
                                "media": target, "sha256": digest(media[target]), "drawing": name, "ordinal": ordinal})
        records.sort(key=lambda r: (r["row"], r["column"], r["drawing"], r["ordinal"]))
        return media, records, last


def read_relations():
    # Read model, two indexed tables, die_id bigint on both sides; no unbounded text JOIN.
    sql = """SELECT JSON_OBJECT('model',r.machine_model,'die_id',d.die_id,'die_no',d.die_no)
    FROM engineering_resource_product_rel r JOIN engineering_die d ON d.die_id=r.resource_id
    WHERE r.resource_type='DIE' AND r.is_active=1 AND d.del_flag='0' AND r.machine_model IS NOT NULL"""
    args = ["mysql", "-h" + os.environ.get("DB_HOST", "127.0.0.1"), "-P" + os.environ.get("DB_PORT", "3306"),
            "-u" + os.environ.get("JJX_RO_USER", "jjx_ro"), "--default-character-set=utf8mb4", "-N", "-B", "--raw",
            os.environ.get("DB_NAME", "jjx_erp_db"), "-e", sql]
    result = subprocess.run(args, env={**os.environ, "MYSQL_PWD": os.environ.get("JJX_RO_PASS", "jjx_ro_2026")},
                            capture_output=True, text=True, check=True)
    relations = {}
    for line in result.stdout.splitlines():
        item = json.loads(line)
        relations.setdefault(item["model"].strip().upper(), {})[item["die_id"]] = item["die_no"]
    return relations


def plan(records, last, relations):
    grouped, skipped = {}, []
    for original in records:
        record = dict(original)
        model = record["model"]
        if not model:
            reason = "机种号为空，图片单独保留"
        elif record["row"] != last.get(model):
            reason = f"重复机种号旧行，最终保留第{last.get(model)}行"
        elif not relations.get(model):
            reason = "机种未导入或没有有效刀模关联"
        elif len(relations[model]) != 1:
            reason = "机种关联多条刀模，无法唯一定位，暂不挂载"
        else:
            die_id, die_no = next(iter(relations[model].items()))
            group = grouped.setdefault((die_id, record["sha256"]),
                                       {"die_id": die_id, "die_no": die_no, "sha256": record["sha256"], "media": record["media"], "sources": []})
            group["sources"].append(record)
            continue
        record["reason"] = reason
        skipped.append(record)
    groups = sorted(grouped.values(), key=lambda g: (g["die_no"], g["sources"][0]["row"], g["sha256"]))
    return groups, skipped


def file_entries(groups, media, rendered, upload_root, source_hash):
    entries = []
    for group in groups:
        raw = media[group["media"]]
        suffix = PurePosixPath(group["media"]).suffix.lower()
        first = group["sources"][0]
        records = [("ORIGINAL", raw, suffix, "原图")]
        if suffix == ".emf":
            preview = Path(rendered) / (PurePosixPath(group["media"]).stem + ".png")
            if not preview.is_file():
                raise ValueError(f"EMF预览缺失，禁止导入不完整结果：{preview}")
            records.append(("PRINT", preview.read_bytes(), ".png", "预览"))
        elif suffix not in {".png", ".jpg", ".jpeg", ".gif", ".bmp", ".webp"}:
            raise ValueError(f"暂不支持该图片预览格式：{suffix}；原图已可提取保留")
        for role, data, ext, label in records:
            key = digest(f"die-register-image:{group['die_id']}:{group['sha256']}:{role}".encode())
            path = f"engineering_die/register-images/{TASK}/{group['die_no']}/{group['sha256']}-{role.lower()}{ext}"
            write_once(Path(upload_root) / path, data)
            location = "刀模详情" if first["column"] == 2 else f"原表第{first['column']}列"
            name = f"{group['die_no']}_第{first['row']}行_{location}_{label}{ext}"
            remark = f"{TASK}图片补导；原表第{first['row']}行/第{first['column']}列；机种{first['model']}；原图sha256={group['sha256']}；共{len(group['sources'])}个图片对象，完整映射见补导清单；源文件sha256={source_hash}"
            entries.append({"upload_key": key, "die_id": group["die_id"], "die_no": group["die_no"], "file_name": name,
                            "file_path": path, "file_size": len(data), "sha256": digest(data),
                            "file_type": "image/x-emf" if ext == ".emf" else (mimetypes.guess_type(name)[0] or "application/octet-stream"),
                            "drawing_no": f"{group['die_no']}-XLSX-{group['sha256'][:12]}",
                            "drawing_name": f"原表第{first['row']}行刀模图片", "file_role": role, "remark": remark,
                            "sort_order": first["row"] * 2 + (1 if role == "ORIGINAL" else 0)})
    return entries


def migration_sql(entries, number):
    payload = json.dumps(entries, ensure_ascii=False, separators=(",", ":")).encode().hex()
    return f"""-- {TASK} 图片补导：只新增原图、预览与正式附件引用；不改刀模，不新建表。
-- 文件已按SHA256核验并落盘；同刀模+原图内容+用途生成唯一upload_key，可安全重试。
-- 原图不转换、不覆盖；预览为派生PNG。仅通过db-migrate.sh执行，不启停服务。
SET @die_images_payload=CONVERT(0x{payload} USING utf8mb4);
DELIMITER $$
DROP PROCEDURE IF EXISTS jjx_die_images_{number}$$
CREATE PROCEDURE jjx_die_images_{number}()
BEGIN
 DECLARE bad INT DEFAULT 0;
 DECLARE EXIT HANDLER FOR SQLEXCEPTION BEGIN ROLLBACK; RESIGNAL; END;
 DROP TEMPORARY TABLE IF EXISTS tmp_die_images;
 CREATE TEMPORARY TABLE tmp_die_images (
  upload_key CHAR(64) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
  die_id BIGINT NOT NULL,die_no VARCHAR(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL,
  file_name VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL,
  file_path VARCHAR(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL,
  file_size BIGINT NOT NULL,sha256 CHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL,
  file_type VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL,
  drawing_no VARCHAR(80) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL,
  drawing_name VARCHAR(120) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL,
  file_role VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL,
  remark VARCHAR(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL,sort_order INT NOT NULL,KEY(die_id)
 );
 INSERT INTO tmp_die_images SELECT * FROM JSON_TABLE(@die_images_payload,'$[*]' COLUMNS(
  upload_key CHAR(64) PATH '$.upload_key',die_id BIGINT PATH '$.die_id',die_no VARCHAR(50) PATH '$.die_no',
  file_name VARCHAR(255) PATH '$.file_name',file_path VARCHAR(500) PATH '$.file_path',file_size BIGINT PATH '$.file_size',
  sha256 CHAR(64) PATH '$.sha256',file_type VARCHAR(255) PATH '$.file_type',drawing_no VARCHAR(80) PATH '$.drawing_no',
  drawing_name VARCHAR(120) PATH '$.drawing_name',file_role VARCHAR(20) PATH '$.file_role',remark VARCHAR(500) PATH '$.remark',sort_order INT PATH '$.sort_order'
 )) t;
 -- 离线导入预检，die_id主键索引；upload_key两侧ascii_bin及CHAR(64)一致。
 SELECT COUNT(*) INTO bad FROM tmp_die_images t LEFT JOIN engineering_die d ON d.die_id=t.die_id
 WHERE d.die_id IS NULL OR d.die_no<>t.die_no OR d.del_flag<>'0';
 IF bad<>0 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='刀模归属已变化，停止图片补导'; END IF;
 SELECT COUNT(*) INTO bad FROM tmp_die_images t JOIN sys_attachment a ON a.upload_key=t.upload_key
 WHERE NOT(a.sha256 <=> t.sha256) OR NOT(a.file_path <=> t.file_path) OR NOT(a.biz_type <=> 'engineering_die') OR NOT(a.biz_id <=> t.die_id) OR NOT(a.deleted <=> 0) OR NOT(a.upload_state <=> 'BOUND');
 IF bad<>0 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='已有附件与补导身份不符，不覆盖/不恢复已删文件'; END IF;
 START TRANSACTION;
 INSERT INTO sys_attachment(biz_type,biz_id,category,version,drawing_no,drawing_name,file_role,file_name,file_path,file_size,sha256,file_type,sort_order,remark,create_by,upload_state,upload_key)
 SELECT 'engineering_die',t.die_id,'DIE_DRAWING','V1',t.drawing_no,t.drawing_name,t.file_role,t.file_name,t.file_path,t.file_size,t.sha256,t.file_type,t.sort_order,t.remark,'Codex','BOUND',t.upload_key
 FROM tmp_die_images t WHERE NOT EXISTS(SELECT 1 FROM sys_attachment a WHERE a.upload_key=t.upload_key);
 -- 三表读模型匹配：临时载荷+附件+引用存在性检查；upload_key唯一索引及attachment_id索引准入。
 INSERT INTO sys_attachment_ref(attachment_id,source_type,source_id,source_no,document_type,display_name,remark,sort_order,deleted,create_by,ref_state)
 SELECT a.id,'engineering_die',t.die_id,t.die_no,'DIE_DRAWING',t.file_name,t.remark,t.sort_order,0,'Codex','active'
 FROM tmp_die_images t JOIN sys_attachment a ON a.upload_key=t.upload_key
 WHERE NOT EXISTS(SELECT 1 FROM sys_attachment_ref r WHERE r.attachment_id=a.id AND r.source_type='engineering_die' AND r.source_id=t.die_id AND r.deleted=0);
 SELECT COUNT(*) INTO bad FROM tmp_die_images t JOIN sys_attachment a ON a.upload_key=t.upload_key;
 IF bad<>{len(entries)} THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='附件计数不符，回滚'; END IF;
 SELECT COUNT(*) INTO bad FROM tmp_die_images t JOIN sys_attachment a ON a.upload_key=t.upload_key
 JOIN sys_attachment_ref r ON r.attachment_id=a.id AND r.source_type='engineering_die' AND r.source_id=t.die_id AND r.deleted=0;
 IF bad<>{len(entries)} THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='引用计数不符，回滚'; END IF;
 COMMIT;
 SELECT {len(entries)} AS expected_files_and_refs;
 DROP TEMPORARY TABLE tmp_die_images;
END$$
CALL jjx_die_images_{number}()$$
DROP PROCEDURE jjx_die_images_{number}$$
DELIMITER ;
SET @die_images_payload=NULL;
"""


def export_manifest(output, media, rendered, records, groups, skipped, entries, source_hash):
    import openpyxl
    from openpyxl.styles import Font, Alignment
    out = Path(output)
    out.mkdir(parents=True, exist_ok=True)
    rawdir = out / "全部原图"
    previewdir = out / "全部预览"
    for name, data in media.items():
        write_once(rawdir / PurePosixPath(name).name, data)
        png = Path(rendered) / (PurePosixPath(name).stem + ".png")
        if PurePosixPath(name).suffix.lower() == ".emf" and png.is_file():
            write_once(previewdir / png.name, png.read_bytes())
    for r in skipped:
        model = re.sub(r'[^\w.-]', '_', r["model"] or "空机种号")
        folder = out / "未挂载图片" / model
        src = PurePosixPath(r["media"])
        basename = f"第{r['row']}行_第{r['column']}列_{r['sha256'][:12]}"
        write_once(folder / (basename + src.suffix), media[r["media"]])
        preview = Path(rendered) / (src.stem + ".png")
        if src.suffix.lower() == ".emf" and preview.is_file():
            write_once(folder / (basename + "_预览.png"), preview.read_bytes())
    payload = {"task": TASK, "source_sha256": source_hash, "picture_objects": len(records), "unique_media": len(media),
               "matched_objects": sum(len(g["sources"]) for g in groups), "die_image_groups": len(groups),
               "die_count": len({g["die_id"] for g in groups}), "files_and_refs": len(entries), "unmatched_objects": len(skipped),
               "groups": groups, "unmatched": skipped, "files": entries}
    (out / "补导清单.json").write_text(json.dumps(payload, ensure_ascii=False, indent=2), encoding="utf-8")
    wb = openpyxl.Workbook();summary = wb.active;summary.title = "汇总"
    summary.append(["项目", "数量/说明"])
    labels = {"task": "任务码", "source_sha256": "原表SHA256", "picture_objects": "原表图片对象数", "unique_media": "原始媒体文件数", "matched_objects": "已挂载原表对象数", "die_image_groups": "去重后图片组数", "die_count": "涉及刀模数", "files_and_refs": "附件数/正式引用数", "unmatched_objects": "未挂载对象数"}
    for key, value in payload.items():
        if key not in {"groups", "unmatched", "files"}: summary.append([labels.get(key, key), value])
    ws = wb.create_sheet("已挂载原表对象");ws.append(["Excel行", "列", "机种号", "刀模编号", "刀模ID", "原图媒体", "原图SHA256"])
    for g in groups:
        for r in g["sources"]:ws.append([r["row"], r["column"], r["model"], g["die_no"], g["die_id"], r["media"], r["sha256"]])
    ws = wb.create_sheet("未挂载原表对象");ws.append(["Excel行", "列", "机种号", "原因", "原图媒体", "原图SHA256", "打开原图", "打开预览"])
    for r in skipped:
        model = re.sub(r'[^\w.-]', '_', r["model"] or "空机种号")
        suffix = PurePosixPath(r["media"]).suffix
        base = f"未挂载图片/{model}/第{r['row']}行_第{r['column']}列_{r['sha256'][:12]}"
        original = base + suffix
        preview = base + "_预览.png" if suffix.lower() == ".emf" else original
        ws.append([r["row"], r["column"], r["model"], r["reason"], r["media"], r["sha256"], "原图", "预览"])
        ws.cell(ws.max_row, 7).hyperlink = original;ws.cell(ws.max_row, 7).style = "Hyperlink"
        ws.cell(ws.max_row, 8).hyperlink = preview;ws.cell(ws.max_row, 8).style = "Hyperlink"
    for ws in wb:
        ws.freeze_panes = "A2";ws.auto_filter.ref = ws.dimensions
        for c in ws[1]:c.font = Font(bold=True)
        for col in range(1, ws.max_column + 1):ws.column_dimensions[openpyxl.utils.get_column_letter(col)].width = 24 if col < 4 else 60
        for row in ws:
            for c in row:c.alignment = Alignment(vertical="top", wrap_text=True)
    wb.save(out / "刀模图片补导清单.xlsx")
    with ZipFile(out / "未挂载机种图片.zip", "w", ZIP_DEFLATED) as z:
        for file in sorted((out / "未挂载图片").rglob("*")):
            if file.is_file():z.write(file, file.relative_to(out))
        z.write(out / "刀模图片补导清单.xlsx", "刀模图片补导清单.xlsx")
    return payload


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--source", type=Path, required=True)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--extract-only", type=Path, metavar="DIRECTORY", help="🟡仅提取原图，不读写数据库")
    mode.add_argument("--prepare", action="store_true", help="🟡按当前只读关联写文件、清单及SQL，绝不执行SQL")
    parser.add_argument("--rendered-dir", type=Path)
    parser.add_argument("--upload-root", type=Path, default=Path(os.environ.get("JJX_UPLOAD_ROOT", "/home/administrator/jjx/upload")))
    parser.add_argument("--output-dir", type=Path)
    parser.add_argument("--migration", type=Path, help="仓库迁移路径，编号须按账本与目录最大号+1，禁止覆盖")
    args = parser.parse_args()
    media, records, last = read_source(args.source)
    if args.extract_only:
        for name, data in media.items():write_once(args.extract_only / PurePosixPath(name).name, data)
        print(json.dumps({"media": len(media), "picture_objects": len(records)}, ensure_ascii=False));return
    groups, skipped = plan(records, last, read_relations())
    summary = {"picture_objects": len(records), "unique_media": len(media), "matched_objects": sum(len(g["sources"]) for g in groups),
               "die_image_groups": len(groups), "die_count": len({g["die_id"] for g in groups}), "unmatched_objects": len(skipped)}
    if args.prepare:
        if not all([args.rendered_dir, args.output_dir, args.migration]):parser.error("prepare需要--rendered-dir/--output-dir/--migration")
        number = int(args.migration.name.split("_", 1)[0]);source_hash = digest(args.source.read_bytes())
        entries = file_entries(groups, media, args.rendered_dir, args.upload_root, source_hash)
        sql = migration_sql(entries, number).encode()
        write_once(args.migration, sql)
        result = export_manifest(args.output_dir, media, args.rendered_dir, records, groups, skipped, entries, source_hash)
        summary["files_and_refs"] = result["files_and_refs"]
    print(json.dumps(summary, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
