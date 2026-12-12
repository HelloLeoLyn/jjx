package com.jjx.system.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.jjx.common.exception.BusinessException;
import com.jjx.system.domain.dto.AttachmentTypeDTO;
import com.jjx.system.domain.entity.SysAttachmentType;
import com.jjx.system.domain.entity.SysAttachmentTypeSource;
import com.jjx.system.domain.vo.AttachmentTypeNodeVO;
import com.jjx.system.domain.vo.AttachmentTypeVO;
import com.jjx.system.mapper.SysAttachmentTypeMapper;
import com.jjx.system.mapper.SysAttachmentTypeSourceMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 公共附件类型（一级分类 / 二级类型）的唯一读写入口。
 *
 * 存储是自引用树：parent_id 为空即一级分类，非空即二级类型；"能用在哪些来源"是独立的
 * sys_attachment_type_source 关联表；hidden 是普通列。字典表与 ext_data JSON 不再参与，
 * 因此改一个字段不会连带覆盖其它字段。
 */
@Service
@RequiredArgsConstructor
public class AttachmentDocumentTypeService {
    private static final String SALES_ORDER_SOURCE = "sales_order";
    private static final Set<String> SALES_ORDER_CATEGORY_CODES = Set.of("CUSTOMER_DOC", "BUSINESS_DOC");

    private final SysAttachmentTypeMapper typeMapper;
    private final SysAttachmentTypeSourceMapper sourceMapper;

    // ==================== 读 ====================

    /** 全量平铺（含停用项：历史引用仍要显示名字）；一级分类 parentCode 为空。 */
    public List<AttachmentTypeVO> list() {
        List<SysAttachmentType> all = typeMapper.selectList(Wrappers.<SysAttachmentType>lambdaQuery()
                .orderByAsc(SysAttachmentType::getSortOrder)
                .orderByAsc(SysAttachmentType::getTypeId));
        Map<Long, SysAttachmentType> byId = all.stream()
                .collect(Collectors.toMap(SysAttachmentType::getTypeId, t -> t, (a, b) -> a, LinkedHashMap::new));
        Map<Long, List<String>> sources = sourcesByTypeIds(all.stream().map(SysAttachmentType::getTypeId).toList());
        List<AttachmentTypeVO> rows = new ArrayList<>();
        for (SysAttachmentType t : all) {
            SysAttachmentType parent = t.getParentId() == null ? null : byId.get(t.getParentId());
            rows.add(new AttachmentTypeVO(t.getTypeId(), t.getTypeCode(), t.getTypeName(),
                    parent == null ? null : parent.getTypeCode(),
                    parent == null ? null : parent.getTypeName(),
                    isHidden(t), t.getIsActive(), t.getSortOrder(),
                    sources.getOrDefault(t.getTypeId(), List.of()),
                    t.getCategoryName(), t.getSubTypeName(), t.getGroupNo(), t.getRequiredLevel(),
                    t.getAllowMulti(), t.getDupPolicy(), t.getDefaultPrint(), t.getPrintModule(),
                    t.getPrintPosition(), t.getLegacy()));
        }
        return rows;
    }

    /** 树：一级分类按 sortOrder 排序，下级类型按 parentCode 递归挂到 children（任意层级）。 */
    public List<AttachmentTypeNodeVO> tree() {
        List<AttachmentTypeVO> flat = list();
        Map<String, List<AttachmentTypeVO>> children = new LinkedHashMap<>();
        for (AttachmentTypeVO row : flat) {
            if (row.parentCode() != null) {
                children.computeIfAbsent(row.parentCode(), k -> new ArrayList<>()).add(row);
            }
        }
        List<AttachmentTypeNodeVO> tree = new ArrayList<>();
        for (AttachmentTypeVO category : flat) {
            if (category.parentCode() != null) continue;
            tree.add(toNode(category, children, 0));
        }
        return tree;
    }

    /** 递归组装节点；depth 上限防止脏数据的父子环把接口递归打挂。 */
    private AttachmentTypeNodeVO toNode(AttachmentTypeVO row, Map<String, List<AttachmentTypeVO>> children, int depth) {
        List<AttachmentTypeNodeVO> items = depth >= 10 ? List.of()
                : children.getOrDefault(row.code(), List.of()).stream()
                        .map(child -> toNode(child, children, depth + 1))
                        .toList();
        return new AttachmentTypeNodeVO(row.typeId(), row.code(), row.name(), row.parentCode(), row.hidden(),
                row.isActive(), row.sortOrder(), row.categoryName(), row.subTypeName(), row.sources(), items);
    }

    /** 可选来源清单的唯一真源：后端白名单（前端只做中文名映射）。 */
    public List<String> sourceOptions() {
        return AttachmentSourcePolicy.knownSourceTypes().stream().sorted().toList();
    }

    // ==================== 校验（上传/建引用时调用） ====================

    public void validate(String type, String sourceType) {
        if (type == null || type.isBlank()) return; // 普通附件可以不分类型
        SysAttachmentType item = activeByCode(type);
        if (item == null) throw new BusinessException("资料类型不存在或已停用");
        if (item.getParentId() == null) throw new BusinessException("资料类型必须配置parent及sources");
        SysAttachmentType parent = typeMapper.selectById(item.getParentId());
        if (parent == null || !Objects.equals(parent.getIsActive(), 1))
            throw new BusinessException("一级资料分类不存在或已停用");
        List<String> allowed = sources(item.getTypeId());
        if (allowed.isEmpty()) throw new BusinessException("资料类型必须配置parent及sources");
        for (String source : allowed) {
            if (!AttachmentSourcePolicy.knownSourceTypes().contains(source))
                throw new BusinessException("资料类型来源未纳入附件来源白名单：" + source);
        }
        if (sourceType == null || !allowed.contains(sourceType))
            throw new BusinessException("资料类型不适用于当前来源");
        if (!sourceCategoryAllowed(item, sourceType))
            throw new BusinessException("销售订单附件类型仅支持客户资料和商务资料");
    }

    /** 只读判断：该类型是否允许用于目标来源；类型不存在/停用/未配置来源一律不允许。 */
    public boolean supports(String type, String sourceType) {
        if (type == null || type.isBlank()) return true;
        SysAttachmentType item = activeByCode(type);
        if (item == null || item.getParentId() == null) return false;
        return sources(item.getTypeId()).contains(sourceType) && sourceCategoryAllowed(item, sourceType);
    }

    /** 显示名（类型缺失/停用时回退编码）。 */
    public String labelOf(String type) {
        if (type == null || type.isBlank()) return type;
        SysAttachmentType item = byCode(type);
        return item == null || item.getTypeName() == null || item.getTypeName().isBlank()
                ? type : item.getTypeName();
    }

    // ==================== 维护 ====================

    @Transactional(rollbackFor = Exception.class)
    public Long create(AttachmentTypeDTO dto) {
        SysAttachmentType parent = resolveParent(dto.getParentCode());
        String code = requireText(dto.getCode(), "编码不能为空");
        String name = requireText(dto.getName(), "名称不能为空");
        List<String> sources = parent == null ? List.of() : requireSources(dto.getSources());
        SysAttachmentType row = new SysAttachmentType();
        row.setParentId(parent == null ? null : parent.getTypeId());
        row.setTypeCode(code);
        row.setTypeName(name);
        row.setSortOrder(dto.getSortOrder() == null ? 0 : dto.getSortOrder());
        row.setIsActive(dto.getIsActive() == null ? 1 : normalizeActive(dto.getIsActive()));
        row.setHidden(parent != null && Boolean.TRUE.equals(dto.getHidden()) ? 1 : 0);
        row.setRemark(null);
        row.setTenantId(1L);
        try {
            typeMapper.insert(row);
        } catch (DuplicateKeyException ex) {
            throw new BusinessException("附件类型编码已存在：" + code);
        }
        replaceSources(row.getTypeId(), sources);
        return row.getTypeId();
    }

    @Transactional(rollbackFor = Exception.class)
    public void update(Long typeId, AttachmentTypeDTO dto) {
        SysAttachmentType row = requireType(typeId);
        if (dto.getCode() != null && !dto.getCode().isBlank() && !row.getTypeCode().equals(dto.getCode().trim()))
            throw new BusinessException("编码不可修改：历史附件按编码关联，请停用后新建");
        SysAttachmentType parent = resolveParent(dto.getParentCode());
        if (parent != null && inSubtree(row.getTypeId(), parent.getTypeId()))
            throw new BusinessException("上级类型不能是自己或下级");
        if (parent == null && hasChildren(row.getTypeId()))
            throw new BusinessException("该类型下还有下级类型，不能改成一级分类");
        int isActive = dto.getIsActive() == null ? row.getIsActive() : normalizeActive(dto.getIsActive());
        if (parent == null && isActive == 0 && hasActiveChildren(row.getTypeId()))
            throw new BusinessException("该类型下还有启用的下级类型，请先停用下级类型");
        List<String> sources = parent == null ? List.of() : requireSources(dto.getSources());
        row.setParentId(parent == null ? null : parent.getTypeId());
        row.setTypeName(requireText(dto.getName(), "名称不能为空"));
        row.setSortOrder(dto.getSortOrder() == null ? row.getSortOrder() : dto.getSortOrder());
        row.setIsActive(isActive);
        row.setHidden(parent != null && Boolean.TRUE.equals(dto.getHidden()) ? 1 : 0);
        typeMapper.updateById(row);
        replaceSources(typeId, sources);
    }

    @Transactional(rollbackFor = Exception.class)
    public void changeStatus(Long typeId, Integer isActive) {
        SysAttachmentType row = requireType(typeId);
        int next = normalizeActive(isActive);
        if (row.getParentId() == null && next == 0 && hasActiveChildren(typeId))
            throw new BusinessException("该类型下还有启用的下级类型，请先停用下级类型");
        SysAttachmentType patch = new SysAttachmentType();
        patch.setTypeId(typeId);
        patch.setIsActive(next);
        typeMapper.updateById(patch);
    }

    /** 只允许删除：无下级、且没有任何附件引用（历史引用必须靠停用保留）。 */
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long typeId) {
        SysAttachmentType row = requireType(typeId);
        if (hasChildren(typeId)) throw new BusinessException("该类型下还有下级类型，不能删除");
        if (typeMapper.countReferences(row.getTypeCode()) > 0)
            throw new BusinessException("该类型已被附件引用，不能删除，请停用保留历史");
        sourceMapper.delete(Wrappers.<SysAttachmentTypeSource>lambdaQuery()
                .eq(SysAttachmentTypeSource::getTypeId, typeId));
        typeMapper.deleteById(typeId);
    }

    // ==================== 内部 ====================

    private SysAttachmentType requireType(Long typeId) {
        SysAttachmentType row = typeId == null ? null : typeMapper.selectById(typeId);
        if (row == null) throw new BusinessException("附件类型不存在");
        return row;
    }

    private SysAttachmentType byCode(String code) {
        return typeMapper.selectOne(Wrappers.<SysAttachmentType>lambdaQuery()
                .eq(SysAttachmentType::getTypeCode, code).last("LIMIT 1"));
    }

    private SysAttachmentType activeByCode(String code) {
        return typeMapper.selectOne(Wrappers.<SysAttachmentType>lambdaQuery()
                .eq(SysAttachmentType::getTypeCode, code)
                .eq(SysAttachmentType::getIsActive, 1).last("LIMIT 1"));
    }

    /** 销售订单只接收客户资料、商务资料；其它来源不附加分类限制。 */
    private boolean sourceCategoryAllowed(SysAttachmentType item, String sourceType) {
        if (!SALES_ORDER_SOURCE.equals(sourceType)) return true;
        SysAttachmentType current = item;
        for (int depth = 0; current != null && depth < 32; depth++) {
            if (current.getParentId() == null)
                return SALES_ORDER_CATEGORY_CODES.contains(current.getTypeCode());
            current = typeMapper.selectById(current.getParentId());
        }
        return false;
    }

    /** 上级可以是任意已存在层级（一级分类/二级分组/三级类型），树支持任意深度。 */
    private SysAttachmentType resolveParent(String parentCode) {
        if (parentCode == null || parentCode.isBlank()) return null;
        SysAttachmentType parent = byCode(parentCode.trim());
        if (parent == null) throw new BusinessException("上级类型不存在：" + parentCode);
        return parent;
    }

    /** candidateId 是否在 ancestorId 的子树中（含自身）；用于阻止把节点挂到自己的后代下。 */
    private boolean inSubtree(Long ancestorId, Long candidateId) {
        Long current = candidateId;
        for (int depth = 0; current != null && depth < 32; depth++) {
            if (Objects.equals(current, ancestorId)) return true;
            SysAttachmentType row = typeMapper.selectById(current);
            if (row == null) return false;
            current = row.getParentId();
        }
        return false;
    }

    private boolean hasChildren(Long typeId) {
        return typeMapper.selectCount(Wrappers.<SysAttachmentType>lambdaQuery()
                .eq(SysAttachmentType::getParentId, typeId)) > 0;
    }

    private boolean hasActiveChildren(Long typeId) {
        return typeMapper.selectCount(Wrappers.<SysAttachmentType>lambdaQuery()
                .eq(SysAttachmentType::getParentId, typeId)
                .eq(SysAttachmentType::getIsActive, 1)) > 0;
    }

    private List<String> sources(Long typeId) {
        return sourceMapper.selectList(Wrappers.<SysAttachmentTypeSource>lambdaQuery()
                        .eq(SysAttachmentTypeSource::getTypeId, typeId)
                        .orderByAsc(SysAttachmentTypeSource::getId))
                .stream().map(SysAttachmentTypeSource::getSourceCode).toList();
    }

    private Map<Long, List<String>> sourcesByTypeIds(List<Long> typeIds) {
        if (typeIds.isEmpty()) return Map.of();
        Map<Long, List<String>> result = new LinkedHashMap<>();
        sourceMapper.selectList(Wrappers.<SysAttachmentTypeSource>lambdaQuery()
                        .in(SysAttachmentTypeSource::getTypeId, typeIds)
                        .orderByAsc(SysAttachmentTypeSource::getId))
                .forEach(row -> result.computeIfAbsent(row.getTypeId(), k -> new ArrayList<>())
                        .add(row.getSourceCode()));
        return result;
    }

    private void replaceSources(Long typeId, List<String> codes) {
        sourceMapper.delete(Wrappers.<SysAttachmentTypeSource>lambdaQuery()
                .eq(SysAttachmentTypeSource::getTypeId, typeId));
        for (String code : codes) {
            SysAttachmentTypeSource row = new SysAttachmentTypeSource();
            row.setTypeId(typeId);
            row.setSourceCode(code);
            sourceMapper.insert(row);
        }
    }

    private List<String> requireSources(List<String> raw) {
        Set<String> picked = new LinkedHashSet<>();
        if (raw != null) {
            for (String source : raw) {
                if (source == null || source.isBlank()) continue;
                String code = source.trim();
                if (!AttachmentSourcePolicy.knownSourceTypes().contains(code))
                    throw new BusinessException("来源未纳入附件来源白名单：" + code);
                picked.add(code);
            }
        }
        if (picked.isEmpty()) throw new BusinessException("类型至少选择一个可用来源");
        return List.copyOf(picked);
    }

    private static String requireText(String value, String message) {
        if (value == null || value.isBlank()) throw new BusinessException(message);
        return value.trim();
    }

    private static int normalizeActive(Integer isActive) {
        return isActive != null && isActive == 0 ? 0 : 1;
    }

    private static boolean isHidden(SysAttachmentType row) {
        return row.getHidden() != null && row.getHidden() == 1;
    }
}
