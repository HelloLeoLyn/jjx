package com.jjx.engineering.printing.artwork;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jjx.common.exception.BusinessException;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

/** 版本样式与制版来源的唯一规则入口。样式事实存 print_style，版本不再保存样式 JSON。 */
@Service
@RequiredArgsConstructor
public class PrintStyleService {
    private static final Set<String> STYLE_FIELDS=Set.of("styleNo","name","inkColor","inkNo","inkMaterialId","printSide","finish","mesh");
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    @org.springframework.beans.factory.annotation.Autowired private PrintInkService inks;

    /** 工程编制允许未发布版本，停用和不存在的版本仍拒绝；不改变生产可用规则。 */
    @Transactional(propagation=Propagation.MANDATORY)
    public void requireEngineeringVersion(long versionId) {
        com.jjx.engineering.printing.LegacyPrintingRetirement.reject();
        var rows=jdbc.queryForList("SELECT status FROM print_artwork_version WHERE version_id=? FOR UPDATE",String.class,versionId);
        check(rows.size()==1 && Set.of("DRAFT","REVIEW","APPROVED","RELEASED").contains(rows.getFirst()),"菲林版本不存在或已停用");
    }

    /** 读该版本已保存的样式；对外仍保持 styleNo/name/inkColor/inkNo/inkMaterialId 结构。 */
    public ArrayNode listForVersion(long versionId) {
        com.jjx.engineering.printing.LegacyPrintingRetirement.reject();
        ArrayNode result=json.createArrayNode();
        for (var row:jdbc.queryForList("""
            SELECT style_no,name,color_no,ink_no,ink_material_id,print_side,finish,mesh
            FROM print_style WHERE version_id=? ORDER BY style_id
            """,versionId)) result.add(styleNode(json,row));
        return result;
    }

    public boolean hasStyles(long versionId) {
        com.jjx.engineering.printing.LegacyPrintingRetirement.reject();
        Integer count=jdbc.queryForObject("SELECT COUNT(*) FROM print_style WHERE version_id=?",Integer.class,versionId);
        return count!=null && count>0;
    }

    /** 样式行转对外对象；版本读取与图案明细共用同一份字段映射。 */
    public static ObjectNode styleNode(ObjectMapper json,Map<String,Object> row) {
        ObjectNode style=json.createObjectNode();
        style.put("styleNo",Objects.toString(row.get("style_no"),""));
        style.put("name",Objects.toString(row.get("name"),""));
        style.put("inkColor",Objects.toString(row.get("color_no"),""));
        if(row.get("ink_no")!=null) style.put("inkNo",row.get("ink_no").toString());
        if(row.get("ink_material_id")!=null) style.put("inkMaterialId",((Number)row.get("ink_material_id")).longValue());
        if(row.get("print_side")!=null) style.put("printSide",row.get("print_side").toString());
        if(row.get("finish")!=null) style.put("finish",row.get("finish").toString());
        if(row.get("mesh")!=null) style.put("mesh",((Number)row.get("mesh")).intValue());
        return style;
    }

    @Transactional(propagation=Propagation.MANDATORY)
    public void validateEngineeringStyles(long versionId, JsonNode required) {
        com.jjx.engineering.printing.LegacyPrintingRetirement.reject();
        if (!required.has("styles")) return;
        var stored=listForVersion(versionId);
        for (var selected:required.path("styles")) {
            check(selected.path("versionId").asLong()==versionId,"样式与所选菲林版本不一致");
            boolean found=false;
            for (var style:stored) if (style.path("styleNo").asText().equals(selected.path("styleNo").asText())) {found=true;break;}
            check(found,"菲林样式已删除或不存在，请重新选择");
        }
    }

    public JsonNode read(String raw) {
        try { return raw == null || raw.isBlank() ? json.createArrayNode() : json.readTree(raw); }
        catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw new BusinessException(422,"样式或制版来源格式无效"); }
    }

    public static String series(Collection<String> codes) {
        Set<String> prefixes=new TreeSet<>();
        for (String code:codes) {
            var m=java.util.regex.Pattern.compile("^([A-Za-z]+[0-9]+)").matcher(code);
            if (!m.find()) return "GY";
            prefixes.add(m.group(1).toUpperCase(Locale.ROOT));
        }
        return prefixes.size()==1 ? prefixes.iterator().next() : "GY";
    }

    @Transactional(propagation=Propagation.MANDATORY)
    public String artworkSeries(long artworkId) {
        com.jjx.engineering.printing.LegacyPrintingRetirement.reject();
        String current=jdbc.queryForObject("SELECT number_series FROM print_artwork WHERE artwork_id=? FOR UPDATE",String.class,artworkId);
        if (current!=null) return current;
        String prefix=series(jdbc.queryForList("""
            SELECT p.product_code FROM engineering_resource_product_rel r JOIN product p ON p.product_id=r.product_id
            WHERE r.resource_type='ARTWORK' AND r.resource_id=? AND r.is_active=1 ORDER BY p.product_id
            """,String.class,artworkId));
        jdbc.update("UPDATE print_artwork SET number_series=? WHERE artwork_id=?",prefix,artworkId);
        return prefix;
    }

    /** 新增图案时的产品系列：取关联产品编码前缀；多系列或无产品回退 GY，与样式/回片共用同一口径。 */
    public String seriesForProducts(Collection<Long> productIds) {
        if (productIds==null || productIds.isEmpty()) return "GY";
        Set<String> codes=new LinkedHashSet<>();
        for (Long productId:productIds) {
            if (productId==null) continue;
            var rows=jdbc.queryForList("SELECT product_code FROM product WHERE product_id=?",String.class,productId);
            if (!rows.isEmpty()) codes.add(rows.getFirst());
        }
        return codes.isEmpty() ? "GY" : series(codes);
    }

    /** 持久序列与业务写同事务；同key行锁串行化，业务回滚时序列也回滚。 */
    @Transactional(propagation=Propagation.MANDATORY)
    public String next(String kind,String prefix) {
        if (prefix==null || prefix.isBlank() || prefix.length()>64 || prefix.codePoints().anyMatch(Character::isISOControl)) throw new BusinessException(422,"编码系列无效");
        String key="PRINT_"+kind+":"+prefix;
        jdbc.update("""
            INSERT INTO sys_number_sequence(sequence_key,period_key,current_value,create_time,update_time)
            VALUES(?,'',1,NOW(),NOW()) ON DUPLICATE KEY UPDATE current_value=current_value+1,update_time=NOW()
            """,key);
        Long value=jdbc.queryForObject("SELECT current_value FROM sys_number_sequence WHERE sequence_key=? AND period_key='' FOR UPDATE",Long.class,key);
        return prefix+"-"+kind+"-"+String.format(Locale.ROOT,"%03d",value);
    }

    /** 版本样式的唯一写入入口：校验后落 print_style，本版本已移除的样式同步删除。 */
    @Transactional(propagation=Propagation.MANDATORY)
    public ArrayNode saveStyles(long versionId,String raw) {
        com.jjx.engineering.printing.LegacyPrintingRetirement.reject();
        JsonNode input=read(raw);
        check(input.isArray() && input.size()<=100,"每个菲林版本最多100个样式");
        long artworkId=jdbc.queryForObject("SELECT artwork_id FROM print_artwork_version WHERE version_id=?",Long.class,versionId);
        Set<String> old=new HashSet<>(jdbc.queryForList("SELECT style_no FROM print_style WHERE version_id=?",String.class,versionId));
        Set<String> used=new HashSet<>();
        ArrayNode result=json.createArrayNode();
        String prefix=artworkSeries(artworkId);
        Long productId=productOf(artworkId);
        String user=SecurityUtils.getUsername();
        for (var style:input) {
            check(style.isObject(),"样式必须为对象");
            style.fieldNames().forEachRemaining(k -> check(STYLE_FIELDS.contains(k),"未知样式字段："+k));
            String no=style.path("styleNo").asText("").trim();
            if (no.isEmpty()) no=next("YS",prefix);
            else check(old.contains(no),"样式编号由后端生成，不能挪用其它版本的样式编号");
            check(used.add(no),"样式重复");
            check(style.path("name").isTextual() && (!style.has("inkColor") || style.path("inkColor").isTextual()),"样式名称和油墨色号必须为文本");
            String name=style.path("name").asText("").trim(),ink=style.path("inkColor").asText("").trim();
            check(!name.isEmpty() && name.length()<=100 && ink.length()<=100,"样式名称必填，名称和油墨色号最多100字");
            if(style.has("inkNo") || style.has("inkMaterialId")) inks.validate(style);
            String side=optionalText(style,"printSide",10,"印法");
            String finish=optionalText(style,"finish",100,"表面效果");
            Integer mesh=null;
            if(style.hasNonNull("mesh")) {
                check(style.path("mesh").isIntegralNumber() && style.path("mesh").asInt()>0 && style.path("mesh").asInt()<=10000,"推荐目数须为1至10000的整数");
                mesh=style.path("mesh").asInt();
            }
            jdbc.update("""
                INSERT INTO print_style(style_no,version_id,artwork_id,product_id,name,print_side,color_no,ink_no,ink_material_id,finish,mesh,status,revision,create_by,create_time)
                VALUES(?,?,?,?,?,?,?,?,?,?,?,1,0,?,NOW(3))
                ON DUPLICATE KEY UPDATE version_id=VALUES(version_id),artwork_id=VALUES(artwork_id),product_id=VALUES(product_id),
                  name=VALUES(name),print_side=VALUES(print_side),color_no=VALUES(color_no),ink_no=VALUES(ink_no),
                  ink_material_id=VALUES(ink_material_id),finish=VALUES(finish),mesh=VALUES(mesh),
                  revision=revision+1,update_by=VALUES(create_by),update_time=NOW(3)
                """,no,versionId,artworkId,productId,name,side,ink,textOrNull(style,"inkNo"),integralOrNull(style,"inkMaterialId"),finish,mesh,user);
            var saved=result.addObject().put("styleNo",no).put("name",name).put("inkColor",ink);
            if(style.has("inkNo")) saved.set("inkNo",style.get("inkNo"));
            if(style.has("inkMaterialId")) saved.set("inkMaterialId",style.get("inkMaterialId"));
            if(side!=null) saved.put("printSide",side);
            if(finish!=null) saved.put("finish",finish);
            if(mesh!=null) saved.put("mesh",mesh);
        }
        if(used.isEmpty()) jdbc.update("DELETE FROM print_style WHERE version_id=?",versionId);
        else {
            List<Object> args=new ArrayList<>();
            args.add(versionId);
            args.addAll(used);
            jdbc.update("DELETE FROM print_style WHERE version_id=? AND style_no NOT IN ("
                +String.join(",",Collections.nCopies(used.size(),"?"))+")",args.toArray());
        }
        return result;
    }

    /** 先按版本排序加锁；来源中的实体片必须精确属于该版本，样式只能取自该版本。 */
    @Transactional(propagation=Propagation.MANDATORY)
    public ArrayNode captureSources(String raw) {
        com.jjx.engineering.printing.LegacyPrintingRetirement.reject();
        var input=read(raw);
        check(input.isArray() && !input.isEmpty() && input.size()<=100,"请选择1至100张实体菲林及样式");
        TreeSet<Long> versions=new TreeSet<>();
        for (var source:input) {
            check(source.isObject() && source.path("versionId").isIntegralNumber() && source.path("versionId").asLong()>0
                && source.path("filmId").isIntegralNumber() && source.path("filmId").asLong()>0,"制版来源缺少确定版本或实体菲林");
            versions.add(source.path("versionId").asLong());
        }
        Map<Long,JsonNode> available=new HashMap<>();
        for (long id:versions) {
            var rows=jdbc.queryForList("SELECT status FROM print_artwork_version WHERE version_id=? FOR UPDATE",String.class,id);
            check(rows.size()==1 && "RELEASED".equals(rows.getFirst()),"制版来源版本未发布或已停用");
            available.put(id,listForVersion(id));
        }
        Set<Long> films=new HashSet<>();
        ArrayNode result=json.createArrayNode();
        for (var source:input) {
            long version=source.path("versionId").asLong(),film=source.path("filmId").asLong();
            check(films.add(film),"同一实体菲林不能重复加入制版");
            // 实体片不带版本（dev-20261201-018）：改为「片覆盖该版本的图案且可用」。
            Long filmArtworkId=jdbc.queryForObject("SELECT artwork_id FROM print_artwork_version WHERE version_id=?",Long.class,version);
            var rows=jdbc.queryForList("SELECT film_no FROM print_film_copy WHERE film_id=? AND status IN ('AVAILABLE','REMAINING') FOR UPDATE",film);
            check(rows.size()==1 && filmArtworkId!=null && !jdbc.queryForList(
                    "SELECT copy_id FROM print_film_copy_pattern WHERE copy_id=? AND artwork_id=?",Long.class,film,filmArtworkId).isEmpty(),
                    "实体菲林不覆盖该图案或不可用");
            var nos=source.path("styleNos");
            check(nos.isArray() && !nos.isEmpty(),"每张菲林至少选择一个样式");
            ObjectNode out=result.addObject().put("versionId",version).put("filmId",film).put("filmNo",rows.getFirst().get("film_no").toString());
            var identity=jdbc.queryForMap("SELECT a.artwork_no,v.version_no,v.drawing_file_id FROM print_artwork_version v JOIN print_artwork a ON a.artwork_id=v.artwork_id WHERE v.version_id=?",version);
            out.put("artworkNo",Objects.toString(identity.get("artwork_no"),""));
            out.put("versionNo",Objects.toString(identity.get("version_no"),""));
            out.set("drawingFileId",json.valueToTree(identity.get("drawing_file_id")));
            ArrayNode styles=out.putArray("styles");
            Set<String> selected=new HashSet<>();
            for (var no:nos) {
                check(no.isTextual() && selected.add(version+":"+no.asText()),"制版样式重复或编号无效");
                JsonNode found=null;
                for (var style:available.get(version)) if (style.path("styleNo").asText().equals(no.asText())) found=style;
                check(found!=null,"所选样式不属于该实体菲林的确定版本");
                styles.add(found.deepCopy());
            }
        }
        return result;
    }

    private Long productOf(long artworkId) {
        var products=jdbc.queryForList("SELECT product_id FROM engineering_resource_product_rel WHERE resource_type='ARTWORK' AND resource_id=? AND is_active=1",Long.class,artworkId);
        return products.size()==1 ? products.getFirst() : null;
    }

    private static String optionalText(JsonNode style,String field,int max,String label) {
        if(!style.has(field) || style.get(field).isNull()) return null;
        check(style.get(field).isTextual() && style.get(field).asText().length()<=max,label+"须为"+max+"字以内文本");
        String value=style.get(field).asText().trim();
        return value.isEmpty() ? null : value;
    }

    private static String textOrNull(JsonNode style,String field) {
        JsonNode node=style.get(field);
        return node==null || node.isNull() ? null : node.asText();
    }

    private static Long integralOrNull(JsonNode style,String field) {
        JsonNode node=style.get(field);
        return node==null || node.isNull() ? null : node.asLong();
    }

    public static void check(boolean ok,String message) { if (!ok) throw new BusinessException(422,message); }
}
