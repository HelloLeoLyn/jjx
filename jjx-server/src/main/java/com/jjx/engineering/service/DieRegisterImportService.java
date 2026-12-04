package com.jjx.engineering.service;

import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.repository.EngineeringDieModelRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

@Service
@RequiredArgsConstructor
public class DieRegisterImportService {
    private final EngineeringDieModelRepository repository;
    @Transactional(rollbackFor=Exception.class)
    public Map<String,Object> apply(DieRegisterPlanner.Plan plan,boolean clearOld,String operator) {
        if(plan.groups().isEmpty())throw new BusinessException("没有可导入的明确刀模组，不清空台账");
        Map<String,Integer> before=repository.guardCounts();
        if(!clearOld&&before.get("dies")>0)throw new BusinessException("台账已有刀模，不能重复导入；请先完成台账重建审批");
        int cleared=clearOld?repository.clearOld():0;
        Set<String> models=new LinkedHashSet<>();for(var g:plan.groups())models.addAll(g.models());
        Map<String,Long> products=repository.productIds(models);int sequence=0;
        for(var group:plan.groups()) {
            String no=String.format("DM-%06d",++sequence);long id=repository.insert(no,group,operator);
            for(String model:group.models())repository.link(id,model,products.get(model),null,operator);
        }
        var after=repository.guardCounts();
        if(after.get("dies")!=plan.groups().size()||after.get("relations")!=plan.relations())throw new BusinessException("导入后计数与预演不一致，事务回滚");
        Map<String,Object> out=new LinkedHashMap<>(plan.summary());out.put("cleared",cleared);out.put("inserted",sequence);out.put("updated",0);
        out.put("matchedProducts",products.size());out.put("unmatchedModels",models.size()-products.size());out.put("before",before);out.put("after",after);return out;
    }
}
