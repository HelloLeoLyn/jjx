package com.jjx.engineering.printing.ink;

import com.jjx.common.enums.StatusEnum;
import com.jjx.common.exception.BusinessException;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 油墨标准配方服务（dev-20261216-018）。
 * 配方保存只写配方主档/原料行，不触发库存扣减、不写油墨账本；调配扣料仍由 InkBatchService（008）负责。
 */
@Service
@RequiredArgsConstructor
public class InkFormulaService {
    private static final int MAX_LINES = 100;
    private final InkFormulaRepository repository;
    private final InkFormulaQuery query;
    /** 复用调配读模型的物料档案批量查询（单表 IN），只读校验，不改变扣料路径。 */
    private final InkBatchQuery batchQuery;

    private record Prepared(String colorNo, String name, int status, String remark, List<InkFormulaRepository.Line> lines) {}

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> create(InkFormulaCommands.Save input) {
        return persist(null, input);
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> update(long id, InkFormulaCommands.Save input) {
        repository.lock(id);
        return persist(id, input);
    }

    /** 启用/停用：只改状态与审计列，不改配方原料行、不触碰任何调配/库存数据。 */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> status(long id, InkFormulaCommands.Status input) {
        if (input == null || input.enabled() == null) throw new BusinessException("请选择启用或停用");
        repository.lock(id);
        int status = input.enabled() ? StatusEnum.NORMAL.getCode() : StatusEnum.DISABLE.getCode();
        repository.status(id, status, actor());
        return query.detail(id);
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(long id) {
        repository.lock(id);
        repository.delete(id);
    }

    private Map<String, Object> persist(Long formulaId, InkFormulaCommands.Save input) {
        Prepared prepared = validate(input);
        String actor = actor();
        try {
            long id;
            if (formulaId == null) {
                id = repository.create(prepared.colorNo(), prepared.name(), prepared.status(), prepared.remark(),
                        prepared.lines(), actor);
            } else {
                repository.update(formulaId, prepared.colorNo(), prepared.name(), prepared.status(), prepared.remark(),
                        prepared.lines(), actor);
                id = formulaId;
            }
            return query.detail(id);
        } catch (DuplicateKeyException error) {
            throw new BusinessException("同一配方原料不能重复");
        }
    }

    private Prepared validate(InkFormulaCommands.Save input) {
        if (input == null) throw new BusinessException("配方内容不能为空");
        String colorNo = InkBatchService.color(input.colorNo());
        if (colorNo.isEmpty() || colorNo.length() > 100) throw new BusinessException("色号必填且不能超过100字");
        String name = input.name() == null ? "" : input.name().trim();
        if (name.length() > 200) throw new BusinessException("配方名称不能超过200字");
        if (name.isEmpty()) name = colorNo;
        Integer requestedStatus = input.status();
        int status = requestedStatus == null ? StatusEnum.NORMAL.getCode() : requestedStatus;
        if (!StatusEnum.NORMAL.getCode().equals(status) && !StatusEnum.DISABLE.getCode().equals(status))
            throw new BusinessException("配方状态只能是启用或停用");
        String remark = input.remark() == null ? "" : input.remark().trim();
        if (remark.length() > 500) throw new BusinessException("备注不能超过500字");
        if (input.lines() == null || input.lines().isEmpty() || input.lines().size() > MAX_LINES)
            throw new BusinessException("配方须有1至" + MAX_LINES + "条原料");

        Set<Long> ids = new LinkedHashSet<>();
        for (var line : input.lines()) {
            if (line == null) throw new BusinessException("原料不能为空");
            if (line.materialId() == null || line.materialId() <= 0) throw new BusinessException("请选择原料物料");
            if (!ids.add(line.materialId())) throw new BusinessException("同一配方原料不能重复");
            BigDecimal grams = line.grams();
            if (grams == null || grams.signum() <= 0 || grams.scale() > 3 || grams.setScale(3).precision() > 15)
                throw new BusinessException("原料克数须大于0，最多12位整数和3位小数");
        }

        Map<Long, InkBatchQuery.RawMaterial> materials = batchQuery.rawMaterials(ids);
        var lines = new ArrayList<InkFormulaRepository.Line>();
        int sort = 0;
        for (var line : input.lines()) {
            var material = materials.get(line.materialId());
            if (material == null) throw new BusinessException("原料物料不存在，请重新选择");
            if (!StatusEnum.NORMAL.getCode().equals(material.status()))
                throw new BusinessException("原料「" + material.materialName() + "」已停用，不能保存进配方");
            if (!"INK".equalsIgnoreCase(material.materialMeta()))
                throw new BusinessException("原料「" + material.materialName() + "」不是油墨原料（materialMeta 须为 INK）");
            lines.add(new InkFormulaRepository.Line(material.materialId(), material.materialName(),
                    line.grams().setScale(3), ++sort));
        }
        return new Prepared(colorNo, name, status, remark, lines);
    }

    private static String actor() {
        String actor = SecurityUtils.getUsername();
        if (actor == null || actor.isBlank()) throw new BusinessException("无法确认操作人");
        return actor;
    }
}
