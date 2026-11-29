package com.jjx.engineering.printing.artwork;

import com.jjx.production.enums.ProductionOrderStatusEnum;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.util.*;

/** 从未完成工单的冻结印刷工序读取归属，不按当前产品路线或名称猜测。 */
@Service
@RequiredArgsConstructor
public class PrintingDemandRecipients {
    private final JdbcTemplate db;
    public List<Map<String,Object>> requirements(Collection<Long> versions,boolean onlyOpenGaps) {
        if(versions.isEmpty()) return List.of();
        String marks=String.join(",",Collections.nCopies(versions.size(),"?"));
        var args=new ArrayList<Object>(List.of(ProductionOrderStatusEnum.COMPLETED.getValue(),ProductionOrderStatusEnum.CANCELLED.getValue(),ProductionOrderStatusEnum.CLOSED.getValue()));
        args.addAll(versions);args.addAll(versions);args.addAll(versions);
        return db.queryForList("""
            SELECT DISTINCT o.order_id AS orderId,o.order_no AS orderNo,i.routingItemId,i.versionId,i.requirements,
                   i.defaultPlateId,COALESCE(s.owner,o.create_by) AS owner
            FROM production_order o JOIN product_work_spec_item w ON w.spec_version_id=o.work_spec_version_id AND w.resource_type='DOCSET_JSON'
            JOIN JSON_TABLE(CASE WHEN JSON_VALID(w.snapshot_json) THEN w.snapshot_json ELSE JSON_OBJECT() END,'$.printingItems[*]'
                COLUMNS(routingItemId BIGINT PATH '$.routingItemId',versionId BIGINT PATH '$.artworkVersionId',
                        defaultPlateId BIGINT PATH '$.defaultPlateId' NULL ON EMPTY,requirements JSON PATH '$.requirements',
                        plateSources JSON PATH '$.plateSources' NULL ON EMPTY)) i
            LEFT JOIN print_kit_shortage s ON s.order_id=o.order_id AND s.routing_item_id=i.routingItemId AND s.resource_type='SCREEN_PLATE' AND s.status=0
            WHERE o.order_status NOT IN (?,?,?) AND (i.versionId IN (%s) OR EXISTS (
                SELECT 1 FROM JSON_TABLE(i.requirements,'$.styles[*]' COLUMNS(versionId BIGINT PATH '$.versionId')) source WHERE source.versionId IN (%s))
                OR EXISTS(SELECT 1 FROM JSON_TABLE(i.plateSources,'$[*]' COLUMNS(versionId BIGINT PATH '$.versionId')) source WHERE source.versionId IN (%s)))
            """.formatted(marks,marks,marks)+(onlyOpenGaps?" AND s.id IS NOT NULL":""),args.toArray());
    }
    public List<Long> users(Collection<Map<String,Object>> rows) {
        var owners=rows.stream().map(row->Objects.toString(row.get("owner"),"")).filter(owner->!owner.isBlank()).distinct().toList();
        if(owners.isEmpty()) return List.of();
        var args=new ArrayList<Object>(owners);args.addAll(owners);String marks=String.join(",",Collections.nCopies(owners.size(),"?"));
        return db.queryForList("SELECT user_id FROM sys_user WHERE status='0' AND del_flag='0' AND (user_name IN ("+marks+") OR CAST(user_id AS CHAR) IN ("+marks+"))",Long.class,args.toArray());
    }
}
