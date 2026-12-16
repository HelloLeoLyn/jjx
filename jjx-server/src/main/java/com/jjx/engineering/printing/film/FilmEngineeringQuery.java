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
        return jdbc.queryForList("SELECT plate_id AS plateId,plate_no AS plateNo,frame_id AS frameId,stretch_id AS stretchId,position,status,washed_time AS washedTime,released_time AS releasedTime,sources_json AS sourcesJson FROM engineering_screen_plate WHERE v2_registered=1 AND version_id IS NULL AND sources_json IS NOT NULL"
                +(id==null ? " AND status='RELEASED' AND washed_time IS NULL" : " AND plate_id=?")+" ORDER BY plate_id",id==null ? new Object[0] : new Object[]{id});
    }
    List<Map<String,Object>> frames(Collection<Long> ids) {
        if(ids.isEmpty())return List.of();
        return jdbc.queryForList("SELECT frame_id AS frameId,frame_no AS frameNo,location,status,del_flag AS delFlag FROM engineering_screen_frame WHERE frame_id IN ("+FilmQuery.marks(ids.size())+")",ids.toArray());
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
    /** 出片来源实体片：单表按主键读，包含申请时冻结的内容快照与版本身份。 */
    Map<String,Object> copySnapshot(long id) {
        var rows=jdbc.queryForList("""
            SELECT copy_id AS copyId,copy_no AS copyNo,film_id AS filmId,imposition_id AS impositionId,status,
                   location,location_id AS locationId,slot_no AS slotNo,
                   lock_version AS revision,design_file_id AS designFileId,film_version_id AS filmVersionId,
                   design_source_json AS designSourceJson,content_snapshot AS contentSnapshot
              FROM film_copy WHERE copy_id=?
            """,id);
        return rows.isEmpty()?null:rows.getFirst();
    }
    /** 库位展示（dev-20261216-031）：只读单表按主键取编码/名称，供实体片详情回显。 */
    Map<String,Object> location(long id) {
        var rows = jdbc.queryForList(
                "SELECT location_id AS locationId,location_code AS locationCode,location_name AS locationName"
                        + " FROM inventory_storage_location WHERE location_id=?", id);
        return rows.isEmpty()?null:rows.getFirst();
    }
    Map<String,Object> film(long id) {
        var rows=jdbc.queryForList("SELECT film_id AS filmId,film_no AS filmNo,name AS filmName,"
                + "design_file_id AS designFileId,status FROM film WHERE film_id=?",id);
        return rows.isEmpty()?null:rows.getFirst();
    }
    List<Long> styleIdsOfFilm(long filmId) {
        return jdbc.queryForList("SELECT style_id FROM film_style_rel WHERE film_id=? ORDER BY style_id",Long.class,filmId);
    }
    List<Map<String,Object>> styles(Collection<Long> ids) {
        if(ids.isEmpty())return List.of();
        return jdbc.queryForList("SELECT style_id AS styleId,style_no AS styleNo,name,color_no AS colorNo,"
                + "color_no AS inkColor,print_side AS printSide, print_options AS printOptions,finish,mesh FROM style WHERE style_id IN ("
                +FilmQuery.marks(ids.size())+") ORDER BY style_id",ids.toArray());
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

    /** 主键批量读取版/框标签，保留不可用实体的历史展示。 */
    public Map<Long,Map<String,Object>> plateLabels(Collection<Long> ids) {
        var result=new LinkedHashMap<Long,Map<String,Object>>();
        var keys=ids.stream().filter(Objects::nonNull).distinct().toList();
        if(keys.isEmpty())return result;
        var plates=jdbc.queryForList("SELECT plate_id AS plateId,plate_no AS plateNo,frame_id AS frameId FROM engineering_screen_plate WHERE plate_id IN ("+FilmQuery.marks(keys.size())+")",keys.toArray());
        var frameIds=plates.stream().map(row->((Number)row.get("frameId")).longValue()).distinct().toList();
        var labels=new HashMap<Long,Object>();
        for(var frame:frames(frameIds))labels.put(((Number)frame.get("frameId")).longValue(),frame.get("frameNo"));
        for(var plate:plates){plate.put("frameNo",labels.get(((Number)plate.get("frameId")).longValue()));result.put(((Number)plate.get("plateId")).longValue(),plate);}
        return result;
    }
    /** execution_id 索引限制主表范围，再批量读取网版/网框标签；历史身份只保留冻结快照。 */
    public List<Map<String,Object>> useSegments(long executionId) {
        var rows=jdbc.queryForList("""
            SELECT segment_id AS segmentId,execution_id AS executionId,version_id AS versionId,
                   plate_id AS plateId,start_time AS startTime,end_time AS endTime,
                   operator_name AS operatorName,reason,snapshot
            FROM print_use_segment WHERE execution_id=? ORDER BY start_time,segment_id
            """,executionId);
        var labels=plateLabels(rows.stream().map(row->((Number)row.get("plateId")).longValue()).toList());
        for(var row:rows){var plate=labels.get(((Number)row.get("plateId")).longValue());row.put("plateNo",plate==null?null:plate.get("plateNo"));row.put("frameNo",plate==null?null:plate.get("frameNo"));row.put("artworkNo",null);row.put("versionNo",null);}
        return rows;
    }
    public static final String STYLE_ACTIVE = "ACTIVE";
    public static final String STYLE_DRAFT = "DRAFT";
    public static final String STYLE_DISABLED = "DISABLED";
    /** 作废（任务码 dev-20261208-122）：终态，不可再启用；历史版本、路线与实物记录保留。 */
    public static final String STYLE_VOID = "VOID";

    /** 新建档案/路线可选：草稿与启用可用；停用、作废不能再进入新绑定。 */
    public static boolean bindable(String status) {
        return !STYLE_DISABLED.equals(status) && !STYLE_VOID.equals(status);
    }

    /** 路线印刷行的冻结绑定（提交/审批与缺版提醒共用）。 */
    public List<Map<String,Object>> routingPrintRows(long routingId) {
        return jdbc.queryForList("""
            SELECT detail_id AS routingItemId,process_name AS processName,film_id AS filmId,
                   film_style_json AS filmStyleJson,print_requirements AS printRequirements
              FROM engineering_routing_item
             WHERE routing_id=? AND major_category='PRINT' AND film_id IS NOT NULL
             ORDER BY detail_id
            """,routingId);
    }

    public Map<String,Object> routing(long routingId) {
        var rows=jdbc.queryForList("""
            SELECT routing_id AS routingId,routing_code AS routingCode,routing_version AS routingVersion,
                   approve_status AS approveStatus
              FROM engineering_routing WHERE routing_id=?
            """,routingId);
        return rows.isEmpty()?null:rows.getFirst();
    }

    /** 版放行后按样式反查受影响路线；JSON 有效性先判，避免脏快照报错。 */
    public List<Long> routingIdsByStyles(Collection<Long> styleIds) {
        if(styleIds==null || styleIds.isEmpty())return List.of();
        var args=new ArrayList<Object>(styleIds);
        // 列本身是 JSON 类型，不再叠加 JSON_VALID：MySQL 8.4 下 JSON_VALID 与相关 JSON_TABLE 同用会返回空集
        // （只读实测：带 JSON_VALID 0 行，去掉后正确返回受影响路线）。
        return jdbc.queryForList("""
            SELECT DISTINCT i.routing_id FROM engineering_routing_item i
             WHERE i.major_category='PRINT' AND i.film_id IS NOT NULL
               AND EXISTS (SELECT 1 FROM JSON_TABLE(i.film_style_json,'$.styles[*]'
                     COLUMNS(style_id BIGINT PATH '$.styleId')) x WHERE x.style_id IN ("""
                +FilmQuery.marks(styleIds.size())+"))",Long.class,args.toArray());
    }

    /** 待晒版汇总：只取当前已批准路线（2 表，product 仅用于展示）。 */
    public List<Map<String,Object>> routesForPlateGaps(Long productId,String keyword) {
        StringBuilder sql=new StringBuilder("""
            SELECT r.routing_id AS routingId,r.routing_code AS routingCode,r.routing_name AS routingName,
                   r.routing_version AS routingVersion,r.product_id AS productId,
                   p.product_code AS productCode,p.product_name AS productName
              FROM engineering_routing r LEFT JOIN product p ON p.product_id=r.product_id
             WHERE r.approve_status=? AND r.is_current=1
            """);
        List<Object> args=new ArrayList<>();
        args.add(com.jjx.common.enums.ApproveStatusEnum.APPROVED.getValue());
        if(productId!=null){sql.append(" AND r.product_id=?");args.add(productId);}
        if(keyword!=null && !keyword.isBlank()){
            sql.append(" AND (r.routing_code LIKE ? OR r.routing_name LIKE ? OR p.product_code LIKE ? OR p.product_name LIKE ?)");
            String like="%"+keyword.trim()+"%";args.add(like);args.add(like);args.add(like);args.add(like);
        }
        sql.append(" ORDER BY r.routing_id DESC");
        return jdbc.queryForList(sql.toString(),args.toArray());
    }

    public List<Map<String,Object>> stylesByIds(Collection<Long> ids) {
        if(ids==null || ids.isEmpty())return List.of();
        return jdbc.queryForList("SELECT style_id AS styleId,style_no AS styleNo,status FROM style WHERE style_id IN ("
                +FilmQuery.marks(ids.size())+")",ids.toArray());
    }

    public boolean protectsAttachment(long attachmentId) {
        for(String sql:List.of("SELECT COUNT(*) FROM film WHERE design_file_id=?", "SELECT COUNT(*) FROM film_copy WHERE design_file_id=?", "SELECT COUNT(*) FROM style WHERE image_file_id=?")) {
            Long count=jdbc.queryForObject(sql,Long.class,attachmentId);
            if(count!=null && count>0)return true;
        }
        return false;
    }
}
