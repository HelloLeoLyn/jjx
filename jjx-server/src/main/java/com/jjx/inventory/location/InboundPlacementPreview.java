package com.jjx.inventory.location;

import com.jjx.common.exception.BusinessException;
import com.jjx.common.util.UnitCodes;
import com.jjx.inventory.domain.InventoryInboundItem;
import com.jjx.inventory.mapper.InventoryInboundItemMapper;
import com.jjx.inventory.mapper.InventoryInboundOrderMapper;
import com.jjx.inventory.service.InventoryRollService;
import com.jjx.inventory.service.impl.InventoryMeasurementSnapshotService;
import com.jjx.inventory.service.impl.InventoryRollServiceImpl;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.math.BigDecimal;
import java.util.*;

/** 只读入库预检：数量取原凭证，物理卷按既有计量函数换算，校验不保存测量或改写收货量。 */
@Service
@RequiredArgsConstructor
public class InboundPlacementPreview {
    private final InventoryInboundOrderMapper orders;
    private final InventoryInboundItemMapper items;
    private final InventoryRollService rolls;
    private final LocationPlacementService placement;
    public record Selection(Long inboundId,List<ItemLocation> items) { }
    public record ItemLocation(Long itemId,Long locationId) { }
    public record Measurement(String key,BigDecimal measured,BigDecimal allowed,String unit,BigDecimal area,String problem) { }
    public record Preview(List<LocationPlacementService.Incoming> incoming,List<Measurement> measurements,LocationPlacementService.PlanCheck placement) { }

    public Preview preview(List<Selection> selections) {
        if(selections==null || selections.isEmpty() || selections.size()>100)throw new BusinessException("请选择1至100张入库单");
        var incoming=new ArrayList<LocationPlacementService.Incoming>();var measurements=new ArrayList<Measurement>();var seen=new HashSet<Long>();
        for(var selection:selections) {
            if(selection==null || selection.inboundId()==null || !seen.add(selection.inboundId()))throw new BusinessException("入库单无效或重复");
            var order=orders.selectById(selection.inboundId());if(order==null)throw new BusinessException("入库单不存在");
            boolean purchase=com.jjx.inventory.service.impl.InventoryInboundServiceImpl.isPurchaseInbound(order);
            var locations=new HashMap<Long,Long>();
            if(selection.items()!=null)for(var entry:selection.items())if(entry!=null && entry.itemId()!=null)locations.put(entry.itemId(),entry.locationId());
            for(var item:items.selectByInboundId(selection.inboundId())) {
                String key=selection.inboundId()+":"+item.getItemId();
                BigDecimal delta=com.jjx.inventory.service.impl.InventoryInboundServiceImpl.pendingReceiptQuantity(order,item).max(BigDecimal.ZERO);
                String unit=UnitCodes.normalize(item.getUnit());BigDecimal measured=delta;BigDecimal area=null;String problem="";
                if(delta.signum()>0 && (item.getRollNo()!=null || item.getRollPlanJson()!=null)) {
                    try {
                        if(item.getMeasurementSnapshot()!=null) {
                            measured=InventoryMeasurementSnapshotService.ledger(item.getMeasurementSnapshot(),item.getUnit());
                            if(measured.compareTo(delta)!=0)throw new BusinessException("实测记账量与允收量不符，逐卷入库须整卷过账");
                        } else if(item.getRollPlanJson()!=null) {
                            var entries=rolls.readReceiptPlan(item);
                            area=entries.stream().map(entry->rolls.area(entry.getWidthMm(),entry.getLengthM())).reduce(BigDecimal.ZERO,BigDecimal::add);
                            measured=area; // 既有多卷计划按面积保存/校验，不能在预检擅自改变其口径。
                            InventoryRollServiceImpl.areaToleranceRemark(measured,delta);
                        } else {
                            area=rolls.area(item.getRollWidthMm(),item.getRollLengthM());
                            measured=InventoryRollServiceImpl.baseQuantity(item.getUnit(),item.getRollLengthM(),area);
                            if(purchase)InventoryRollServiceImpl.receiptToleranceRemark(measured,delta,unit);
                            else if(measured.compareTo(delta)!=0)throw new BusinessException("逐卷入库必须整卷过账，请核对实测宽长");
                        }
                    } catch(BusinessException ex){problem=ex.getMessage();}
                }
                measurements.add(new Measurement(key,measured,delta,unit,area,problem));
                incoming.add(new LocationPlacementService.Incoming(key,order.getWarehouseId(),locations.get(item.getItemId()),item.getMaterialCode(),unit,problem.isEmpty()?measured:delta,null,null));
            }
        }
        return new Preview(incoming,measurements,placement.check(incoming));
    }
}
