package com.jjx.engineering.printing.ink;

import com.jjx.common.exception.BusinessException;
import com.jjx.inventory.domain.InventoryStorageLocation;
import com.jjx.inventory.enums.StorageLocationStatusEnum;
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
    private final com.jjx.inventory.service.InventoryStorageLocationService master;
    public record Save(String code,String name,String area,Long parentId) {}
    public record Move(String toCode,Integer expectedRevision,String reason) {}
    public long create(Save input) {
        if(input==null)throw new BusinessException("缺少位置资料");
        long warehouse=repository.warehouse(true);
        if(input.parentId()!=null && repository.managed(input.parentId()))throw new BusinessException("油墨罐位不能作为上级区域");
        var node=new InventoryStorageLocation();node.setWarehouseId(warehouse);
        node.setLocationCode(text(input.code(),50));node.setLocationName(text(input.name(),100));
        node.setParentId(input.parentId());node.setStatus(StorageLocationStatusEnum.NORMAL.getCode());node.setCapacityEnabled(false);
        var saved=hierarchy.saveNode(node,user());repository.register(saved.getLocationId(),text(input.area(),100));return saved.getLocationId();
    }
    public void edit(String code,String name,String area) {
        repository.warehouse(true);var place=repository.lock(code,false);
        var node=master.getById(place.id());
        node.setLocationCode(place.code());node.setLocationName(text(name,100));node.setStatus(place.status());
        hierarchy.saveNode(node,user());repository.register(place.id(),text(area,100));
    }
    public void status(String code,boolean enabled) {
        repository.warehouse(true);var place=repository.lock(code,false);
        if(!enabled && repository.occupied(place.id()))throw new BusinessException("位置被可用批次占用，请先移库");
        hierarchy.status(place.id(),enabled?StorageLocationStatusEnum.NORMAL.getCode():StorageLocationStatusEnum.DISABLED.getCode(),user());
    }
    /** 移库专用入口：不调用配方保存，不修改重量/色号/状态，不产生库存流水。 */
    public void move(long batchId,Move input) {
        if(input==null || input.expectedRevision()==null)throw new BusinessException("请刷新批次版本");
        String reason=text(input.reason(),300),targetCode=text(input.toCode(),50);
        var batch=batches.lock(batchId);
        if(batch.revision()!=input.expectedRevision())throw new BusinessException(409,"批次已变化，请刷新");
        String fromCode=batch.content().path("tankNo").asText();
        if(fromCode.equals(targetCode))throw new BusinessException("目标与当前位置相同");
        // 固定两位置ID顺序；目的地占用由唯一索引最终保护，重量仅只读。
        var target=repository.known(targetCode);InkLocationRepository.Place from=null;
        try {from=repository.known(fromCode);}catch(BusinessException e){/* 旧未归类批次通过本入口归类。 */}
        if(from!=null && !repository.managed(from.id()))from=null;
        var places=new ArrayList<InkLocationRepository.Place>();if(from!=null)places.add(from);places.add(target);
        places.sort(Comparator.comparingLong(InkLocationRepository.Place::id));
        for(var place:places)repository.lock(place.code(),place.id()==target.id());
        if(batch.status()==InkBatchStatus.AVAILABLE && repository.occupied(target.id()))throw new BusinessException("目标位置已有可用批次");
        try {repository.move(batchId,batch.revision(),target);repository.history(batchId,from,target,user(),reason,fromCode);}
        catch(DuplicateKeyException e){throw new BusinessException("目标位置已被其他批次占用，请刷新");}
    }
    private String text(String raw,int max) {String value=Objects.toString(raw,"").trim();if(value.isEmpty() || value.length()>max)throw new BusinessException("位置资料/原因必填且长度不能超过"+max);return value;}
    private String user(){String actor=SecurityUtils.getUsername();if(actor==null || actor.isBlank())throw new BusinessException("无法确认操作人");return actor;}
}
