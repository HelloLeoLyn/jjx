package com.jjx.engineering.printing.film;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.util.*;

/** 工程新绑定读模型：各表主键/关联索引批量 IN，跨聚合在服务内组装，无 JOIN。 */
@Repository
@RequiredArgsConstructor
public class FilmEngineeringQuery {
    private final JdbcTemplate jdbc;
    List<Map<String,Object>> plates(Long id) {
        return jdbc.queryForList("SELECT plate_id AS plateId,plate_no AS plateNo,frame_id AS frameId,stretch_id AS stretchId,position,status,washed_time AS washedTime,sources_json AS sourcesJson FROM engineering_screen_plate WHERE v2_registered=1 AND version_id IS NULL AND sources_json IS NOT NULL"
                +(id==null ? " AND status='RELEASED' AND washed_time IS NULL" : " AND plate_id=?")+" ORDER BY plate_id",id==null ? new Object[0] : new Object[]{id});
    }
    List<Map<String,Object>> frames(Collection<Long> ids) {
        if(ids.isEmpty())return List.of();
        return jdbc.queryForList("SELECT frame_id AS frameId,frame_no AS frameNo,status,del_flag AS delFlag FROM engineering_screen_frame WHERE frame_id IN ("+FilmQuery.marks(ids.size())+")",ids.toArray());
    }
    List<Map<String,Object>> stretches(Collection<Long> ids) {
        if(ids.isEmpty())return List.of();
        return jdbc.queryForList("SELECT stretch_id AS stretchId,frame_id AS frameId,mesh,tension_n_cm AS tensionNcm,qualified,end_time AS endTime FROM print_frame_stretch WHERE stretch_id IN ("+FilmQuery.marks(ids.size())+")",ids.toArray());
    }
    List<Map<String,Object>> copyStyles(Collection<Long> styles) {
        if(styles.isEmpty())return List.of();
        return jdbc.queryForList("SELECT copy_id AS copyId,style_id AS styleId FROM film_copy_style WHERE style_id IN ("+FilmQuery.marks(styles.size())+")",styles.toArray());
    }
    List<Map<String,Object>> copies(Collection<Long> ids) {
        if(ids.isEmpty())return List.of();
        return jdbc.queryForList("SELECT copy_id AS copyId,copy_no AS copyNo,film_id AS filmId,status FROM film_copy WHERE copy_id IN ("+FilmQuery.marks(ids.size())+")",ids.toArray());
    }
    List<Long> stylesOfCopy(long id) {
        return jdbc.queryForList("SELECT style_id FROM film_copy_style WHERE copy_id=? ORDER BY style_id",Long.class,id);
    }
    public List<Map<String,Object>> productBindings(long productId) {
        var products=jdbc.queryForList("SELECT current_route_id FROM product WHERE product_id=?",Long.class,productId);
        if(products.isEmpty() || products.getFirst()==null)return List.of();
        return jdbc.queryForList("SELECT detail_id AS routingItemId,process_name AS processName,film_id AS filmId,film_style_json AS filmStyleJson,print_requirements AS requirements FROM engineering_routing_item WHERE routing_id=? AND major_category='PRINT' AND film_id IS NOT NULL",products.getFirst());
    }
    List<Map<String,Object>> activeOrders() {
        return jdbc.queryForList("SELECT order_id AS orderId,order_no AS orderNo,work_spec_version_id AS specVersionId,create_by AS owner FROM production_order WHERE work_spec_version_id IS NOT NULL AND order_status NOT IN (?,?,?) ORDER BY order_id",
            com.jjx.production.enums.ProductionOrderStatusEnum.COMPLETED.getValue(),com.jjx.production.enums.ProductionOrderStatusEnum.CANCELLED.getValue(),com.jjx.production.enums.ProductionOrderStatusEnum.CLOSED.getValue());
    }
    List<Map<String,Object>> snapshots(Collection<Long> ids) {
        if(ids.isEmpty())return List.of();
        return jdbc.queryForList("SELECT spec_version_id AS specVersionId,snapshot_json AS snapshotJson FROM product_work_spec_item WHERE resource_type='DOCSET_JSON' AND spec_version_id IN ("+FilmQuery.marks(ids.size())+")",ids.toArray());
    }
    List<Map<String,Object>> shortages(Collection<Long> ids) {
        if(ids.isEmpty())return List.of();
        var args=new ArrayList<Object>();args.add(com.jjx.production.enums.PrintKitShortageStatusEnum.OPEN.getCode());args.addAll(ids);
        return jdbc.queryForList("SELECT order_id AS orderId,routing_item_id AS routingItemId,owner FROM print_kit_shortage WHERE status=? AND resource_type='SCREEN_PLATE' AND order_id IN ("+FilmQuery.marks(ids.size())+")",args.toArray());
    }
}
