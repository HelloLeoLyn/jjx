package com.jjx.engineering.repository;

import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.enums.EngineeringResourceEnums.DieStatus;
import com.jjx.engineering.service.DieRegisterPlanner;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;
import java.sql.Statement;
import java.util.*;

/** 刀模聚合写模型：仅单表写入。机种关联复用现有资源关联表，不创建新表。 */
@Repository
@RequiredArgsConstructor
public class EngineeringDieModelRepository {
    private final JdbcTemplate jdbc;
    public Map<String,Long> productIds(Collection<String> models) {
        Map<String,Long> result=new HashMap<>();List<String> all=new ArrayList<>(models);
        for(int from=0;from<all.size();from+=400) {
            List<String> part=all.subList(from,Math.min(from+400,all.size()));if(part.isEmpty())continue;
            for(var r:jdbc.queryForList("SELECT product_id,machine_model FROM product WHERE machine_model IN ("+marks(part.size())+")",part.toArray()))
                result.put(String.valueOf(r.get("machine_model")).toUpperCase(Locale.ROOT),((Number)r.get("product_id")).longValue());
        } return result;
    }
    public Map<String,Integer> guardCounts() {
        Map<String,Integer> counts=new LinkedHashMap<>();
        counts.put("dies",count("SELECT COUNT(*) FROM engineering_die"));
        counts.put("usages",count("SELECT COUNT(*) FROM engineering_die_usage"));
        counts.put("attachments",count("SELECT COUNT(*) FROM sys_attachment WHERE biz_type='engineering_die' OR category='DIE_DRAWING'"));
        counts.put("references",count("SELECT COUNT(*) FROM sys_attachment_ref WHERE source_type='engineering_die' OR document_type='ENG_DIE'"));
        counts.put("relations",count("SELECT COUNT(*) FROM engineering_resource_product_rel WHERE resource_type='DIE'"));
        counts.put("maintenance",count("SELECT COUNT(*) FROM engineering_resource_maintenance WHERE resource_type='DIE'"));
        return counts;
    }
    public int clearOld() {
        Map<String,Integer> counts=guardCounts();
        for(var e:counts.entrySet())if(!e.getKey().equals("dies")&&e.getValue()!=0)throw new BusinessException("不可清空，"+e.getKey()+"="+e.getValue());
        jdbc.update("UPDATE engineering_die SET predecessor_id=NULL");
        return jdbc.update("DELETE FROM engineering_die");
    }
    public long insert(String no,DieRegisterPlanner.Group group,String operator) {
        var r=group.main();GeneratedKeyHolder key=new GeneratedKeyHolder();
        jdbc.update(c->{var ps=c.prepareStatement("INSERT INTO engineering_die(die_no,die_name,detail,quantity,stock_in_date,location,remark,status,create_by) VALUES(?,?,?,?,?,?,?,?,?)",Statement.RETURN_GENERATED_KEYS);
            Object[] values={no,no,group.detail().isBlank()?null:group.detail(),r.quantity(),r.date(),r.location(),r.remark(),group.detail().contains("报废")?DieStatus.SCRAPPED.name():DieStatus.AVAILABLE.name(),operator};
            for(int i=0;i<values.length;i++)ps.setObject(i+1,values[i]);return ps;},key);
        return Objects.requireNonNull(key.getKey()).longValue();
    }
    public void link(long die,String model,Long product,String purpose,String operator) {
        jdbc.update("INSERT INTO engineering_resource_product_rel(resource_type,resource_id,machine_model,product_id,purpose,is_active,create_by) VALUES('DIE',?,?,?,?,1,?) ON DUPLICATE KEY UPDATE product_id=VALUES(product_id),purpose=VALUES(purpose),is_active=1,update_by=VALUES(create_by)",die,model,product,purpose,operator);
    }
    public void replace(long die,List<String> models,String purpose,String operator) {
        Map<String,Long> ids=productIds(models);
        jdbc.update("UPDATE engineering_resource_product_rel SET is_active=0,update_by=? WHERE resource_type='DIE' AND resource_id=?",operator,die);
        for(String model:models)link(die,model,ids.get(model),purpose,operator);
    }
    public List<String> modelsForProducts(List<Long> ids) {
        if(ids.isEmpty())return List.of();List<String> out=new ArrayList<>();
        for(var r:jdbc.queryForList("SELECT product_id,machine_model FROM product WHERE product_id IN ("+marks(ids.size())+")",ids.toArray())) {
            if(r.get("machine_model")==null)throw new BusinessException("产品未配置机种号："+r.get("product_id"));
            out.add(String.valueOf(r.get("machine_model")));
        }
        if(out.size()!=ids.size())throw new BusinessException("关联产品不存在");return out;
    }
    /** 按产品ID取机种号；产品不存在或缺机种号即拒绝（机种↔产品一对一，dev-20261205-020）。 */
    public String productModel(long productId) {
        List<String> models = jdbc.queryForList("SELECT machine_model FROM product WHERE product_id=?", String.class, productId);
        if (models.isEmpty()) throw new BusinessException("产品不存在：" + productId);
        String model = models.get(0);
        if (model == null || model.isBlank()) throw new BusinessException("产品未配置机种号：" + productId);
        return model.trim();
    }
    /** 操作员手动关联产品：同机种号行有则回填 product_id，无则新增一条；机种号保持不变。 */
    public void associateProduct(long die, long productId, String model, String operator) {
        jdbc.update("INSERT INTO engineering_resource_product_rel(resource_type,resource_id,machine_model,product_id,is_active,create_by) "
                + "VALUES('DIE',?,?,?,1,?) ON DUPLICATE KEY UPDATE product_id=VALUES(product_id),is_active=1,"
                + "update_by=VALUES(create_by),update_time=NOW()", die, model, productId, operator);
    }
    /** 解除产品关联：只清 product_id，机种号行保留为「待关联」；返回受影响行数。 */
    public int detachProduct(long die, long productId, String operator) {
        return jdbc.update("UPDATE engineering_resource_product_rel SET product_id=NULL,update_by=?,update_time=NOW() "
                + "WHERE resource_type='DIE' AND resource_id=? AND product_id=? AND is_active=1", operator, die, productId);
    }
    /** 有效刀模判定：存在 active 且已绑产品的关联（只有机种号不算）。 */
    public boolean hasBuiltProduct(long dieId) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM engineering_resource_product_rel "
                + "WHERE resource_type='DIE' AND resource_id=? AND is_active=1 AND product_id IS NOT NULL", Integer.class, dieId);
        return n != null && n > 0;
    }
    public String existingNumber(long id) {
        List<String> values=jdbc.queryForList("SELECT die_no FROM engineering_die WHERE die_id=? AND del_flag='0'",String.class,id);
        if(values.isEmpty())throw new BusinessException("刀模不存在");return values.get(0);
    }
    /** 重做刀模继承原刀模的新库位字段；旧 location 文本不再写入。 */
    public void copyLocation(long source,long target) {
        List<Map<String,Object>> rows=jdbc.queryForList("SELECT location_id,slot_no FROM engineering_die WHERE die_id=?",source);
        if(rows.isEmpty())return;
        jdbc.update("UPDATE engineering_die SET location_id=?,slot_no=? WHERE die_id=?",rows.get(0).get("location_id"),rows.get(0).get("slot_no"),target);
    }
    public void copyDetail(long source,long target) {
        List<String> details=jdbc.queryForList("SELECT detail FROM engineering_die WHERE die_id=?",String.class,source);
        jdbc.update("UPDATE engineering_die SET detail=? WHERE die_id=?",details.isEmpty()?null:details.get(0),target);
    }
    public String nextNumber() {
        Integer next=jdbc.queryForObject("SELECT COALESCE(MAX(CAST(SUBSTRING(die_no,4) AS UNSIGNED)),0)+1 FROM engineering_die WHERE die_no REGEXP '^DM-[0-9]{6}$'",Integer.class);
        if(next==null||next>999999)throw new BusinessException("刀模编号已用尽");return String.format("DM-%06d",next);
    }
    private int count(String sql){return Objects.requireNonNull(jdbc.queryForObject(sql,Integer.class));}
    static String marks(int size){return String.join(",",Collections.nCopies(size,"?"));}
}
