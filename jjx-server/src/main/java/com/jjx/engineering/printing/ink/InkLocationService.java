package com.jjx.engineering.printing.ink;

import com.jjx.common.exception.BusinessException;
import com.jjx.inventory.enums.StorageLocationStatusEnum;
import com.jjx.inventory.location.LocationHierarchyPolicy;
import com.jjx.inventory.location.LocationHierarchyService;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

@Service
@RequiredArgsConstructor
@Transactional(rollbackFor=Exception.class)
public class InkLocationService {
    private final InkLocationRepository repository;
    private final InkBatchRepository batches;
    private final LocationHierarchyService hierarchy;
    /** 只登记/调整油墨扩展；编码、名称、层级跟随 WH-INK 库位主数据。 */
    public record Save(Long locationId,String area) {}
    public record Move(Long toLocationId,Integer toSlotNo,Integer expectedRevision,String reason) {
        /** 兼容未传目标序号的旧调用：空序号=整格。 */
        public Move(Long toLocationId,Integer expectedRevision,String reason) { this(toLocationId,null,expectedRevision,reason); }
    }
    public long warehouseId() {return repository.warehouse(false);}
    /** 从 WH-INK 现有启用末级库位登记油墨位，容量默认99；新建库位仍走库位维护/批量生成。 */
    public long create(Save input) {
        if(input==null || input.locationId()==null || input.locationId()<=0) throw new BusinessException("请选择油墨仓现有末级库位");
        repository.warehouse(true);
        var place=repository.lockById(input.locationId(),true,false);
        if(repository.managed(place.id())) throw new BusinessException("该库位已登记为油墨位，请直接编辑区域");
        String area=areaText(input.area(),place,null);
        try {repository.register(place.id(),area);}
        catch(DuplicateKeyException error){throw new BusinessException("该库位已登记为油墨位，请直接编辑区域");}
        return place.id();
    }
    /** 编辑只改扩展属性（区域）；不改库位主数据的编码/名称/层级。 */
    public void edit(String code,String area) {
        repository.warehouse(true);var place=repository.lockById(repository.known(code).id(),false,true);
        repository.register(place.id(),areaText(area,place,repository.area(place.id())));
    }
    public void status(String code,boolean enabled) {
        repository.warehouse(true);var place=repository.lockById(repository.known(code).id(),false,true);
        if(!enabled && repository.occupied(place.id()))throw new BusinessException("位置被可用批次占用，请先移库");
        hierarchy.status(place.id(),enabled?StorageLocationStatusEnum.NORMAL.getCode():StorageLocationStatusEnum.DISABLED.getCode(),user());
    }
    /** 移库专用入口：不调用配方保存，不修改重量/色号/状态，不产生库存流水；目标按 location_id 校验。 */
    public void move(long batchId,Move input) {
        if(input==null || input.expectedRevision()==null || input.toLocationId()==null || input.toLocationId()<=0)
            throw new BusinessException("请选择目标油墨位置");
        Integer toSlotNo=input.toSlotNo();
        if(toSlotNo!=null && (toSlotNo<1||toSlotNo>99)) throw new BusinessException("小格号须为1-99的整数");
        String reason=text(input.reason(),300);
        var batch=batches.lock(batchId);
        if(batch.revision()!=input.expectedRevision())throw new BusinessException(409,"批次已变化，请刷新");
        String fromCode=batch.content().path("tankNo").asText();
        Integer fromSlot=batch.content().hasNonNull("slotNo")?batch.content().path("slotNo").asInt():null;
        var target=repository.load(input.toLocationId());
        Long currentId=batch.content().hasNonNull("locationId")?batch.content().path("locationId").asLong():null;
        if(currentId!=null && currentId.equals(target.id()))throw new BusinessException("目标与当前位置相同");
        InkLocationRepository.Place from=null;
        if(currentId!=null) from=repository.load(currentId);
        else {
            try {from=repository.known(fromCode);}catch(BusinessException error){/* 旧未归类批次通过本入口归类。 */}
        }
        if(from!=null && !repository.managed(from.id())) from=null;
        if(from!=null && from.id()==target.id()) throw new BusinessException("目标与当前位置相同");
        // 固定两位置ID顺序，避免并发移库互相逆序锁；目的地占用由唯一索引最终保护，重量仅只读。
        var places=new ArrayList<InkLocationRepository.Place>();if(from!=null)places.add(from);places.add(target);
        places.sort(Comparator.comparingLong(InkLocationRepository.Place::id));
        for(var place:places)repository.lockById(place.id(),place.id()==target.id(),place.id()!=target.id());
        // 目标可为未登记 WH-INK 启用末级，首次移入时自动补登记扩展，后续占用/管理查询一致。
        repository.ensureRegistered(target);
        if(batch.status()==InkBatchStatus.AVAILABLE) {
            if(toSlotNo==null) {
                if(batches.hasAvailableBatch(target.code(),batchId))
                    throw new BusinessException("目标位置已有可用批次，整格占用前请先清空小格号批次");
            } else {
                if(batches.hasAvailableWholeCell(target.code(),batchId))
                    throw new BusinessException("目标位置已被整格批次占用，不能再用小格号放置");
                if(batches.hasAvailableSlot(target.code(),toSlotNo,batchId))
                    throw new BusinessException("目标位置该小格号已有可用批次，请刷新后重试");
            }
        }
        try {repository.move(batchId,batch.revision(),target,toSlotNo);repository.history(batchId,from,target,fromSlot,toSlotNo,user(),reason,fromCode);}
        catch(DuplicateKeyException error){throw new BusinessException("目标位置该小格号已被其他批次占用，请刷新");}
    }
    private String areaText(String raw,InkLocationRepository.Place place,String fallback) {
        String value=Objects.toString(raw,"").trim();
        if(value.isEmpty()) {
            var segments=LocationHierarchyPolicy.nameSegments(place.name());
            if(segments!=null) value=segments.area()+"区";
            else if(fallback!=null && !fallback.isBlank()) value=fallback;
            else value="未分区";
        }
        if(value.length()>100)throw new BusinessException("区域不能超过100字");
        return value;
    }
    private String text(String raw,int max) {String value=Objects.toString(raw,"").trim();if(value.isEmpty() || value.length()>max)throw new BusinessException("移库原因必填且长度不能超过"+max);return value;}
    private String user(){String actor=SecurityUtils.getUsername();if(actor==null || actor.isBlank())throw new BusinessException("无法确认操作人");return actor;}
}
