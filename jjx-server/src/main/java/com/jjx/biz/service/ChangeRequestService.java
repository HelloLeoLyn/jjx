package com.jjx.biz.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.biz.domain.dto.ChangeRequestSaveDTO;
import com.jjx.biz.domain.entity.BizRequirement;
import com.jjx.biz.domain.entity.BizRequirementItem;
import com.jjx.biz.enums.RequirementStatusEnum;
import com.jjx.biz.mapper.BizRequirementItemMapper;
import com.jjx.biz.mapper.BizRequirementMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.sales.service.ISampleOrderService;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * 变更需求（dev-20261207-021）：来源样品需求单，单头复用 biz_requirement，明细落 biz_requirement_item。
 * 一行只表达一个对象的变更；首版只做建单/改草稿/查询，执行联动另卡。
 */
@Service
@RequiredArgsConstructor
public class ChangeRequestService {

    private static final Set<String> MODULES = Set.of("BOM", "ROUTING", "FILM", "DRAWING", "SPEC");
    private static final Set<String> ACTIONS = Set.of("ADD", "UPDATE", "REMOVE");

    private final BizRequirementMapper requirementMapper;
    private final BizRequirementItemMapper itemMapper;
    private final IBizRequirementService requirements;
    private final ISampleOrderService sampleOrders;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    /** 建单：先过派单门禁，再写单头与明细。 */
    @Transactional(rollbackFor = Exception.class)
    public Long create(ChangeRequestSaveDTO dto) {
        if (dto == null || dto.getOrderId() == null || dto.getOrderId() <= 0) {
            throw new BusinessException(422, "请选择来源样品需求单");
        }
        sampleOrders.requireDispatchedForChange(dto.getOrderId());
        List<ChangeRequestSaveDTO.Item> rows = rows(dto);
        String orderNo = orderNo(dto.getOrderId());
        String productName = productName(dto.getOrderId());
        BizRequirement header = new BizRequirement();
        header.setRequirementType("CHANGE");
        header.setTitle(title(dto, orderNo, productName, rows));
        header.setDescription(description(dto, rows));
        header.setSource("CUSTOMER");
        header.setUrgency("normal");
        header.setBizType("sample_order");
        header.setBizId(dto.getOrderId());
        header.setBizNo(orderNo);
        header.setChangeType("DESIGN");
        header.setCutoverMode(dto.getCutoverMode());
        header.setRemark(dto.getRemark());
        Long requirementId = requirements.create(header);
        saveRows(requirementId, rows);
        return requirementId;
    }

    /** 改草稿：只允许草稿/驳回，明细整体替换。 */
    @Transactional(rollbackFor = Exception.class)
    public void update(Long requirementId, ChangeRequestSaveDTO dto) {
        BizRequirement header = require(requirementId);
        Integer status = header.getRequirementStatus();
        if (!RequirementStatusEnum.DRAFT.getValue().equals(status)
                && !RequirementStatusEnum.REJECTED.getValue().equals(status)) {
            throw new BusinessException("只有草稿或已驳回的变更需求可以修改");
        }
        List<ChangeRequestSaveDTO.Item> rows = rows(dto);
        header.setTitle(title(dto, header.getBizNo(), null, rows));
        header.setDescription(description(dto, rows));
        if (dto != null) {
            header.setCutoverMode(dto.getCutoverMode());
            header.setRemark(dto.getRemark());
        }
        header.setRequirementStatus(RequirementStatusEnum.DRAFT.getValue());
        requirementMapper.updateById(header);
        itemMapper.delete(new LambdaQueryWrapper<BizRequirementItem>()
                .eq(BizRequirementItem::getRequirementId, requirementId));
        saveRows(requirementId, rows);
    }

    /** 提交：明细或整单说明至少有一项；状态流转沿用 ECN-lite 的 submit。 */
    @Transactional(rollbackFor = Exception.class)
    public void submit(Long requirementId) {
        BizRequirement header = require(requirementId);
        Long count = itemMapper.selectCount(new LambdaQueryWrapper<BizRequirementItem>()
                .eq(BizRequirementItem::getRequirementId, requirementId));
        boolean noItem = count == null || count == 0;
        if (noItem && blank(header.getDescription())) {
            throw new BusinessException(422, "变更需求既没有明细也没有说明，不能提交");
        }
        requirements.submit(requirementId);
    }

    /** 详情：单头 + 明细。 */
    @Transactional(readOnly = true)
    public Map<String, Object> detail(Long requirementId) {
        BizRequirement header = require(requirementId);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("requirement", header);
        List<BizRequirementItem> items = itemMapper.selectList(new LambdaQueryWrapper<BizRequirementItem>()
                .eq(BizRequirementItem::getRequirementId, requirementId)
                .orderByAsc(BizRequirementItem::getSortOrder)
                .orderByAsc(BizRequirementItem::getItemId));
        data.put("items", items);
        data.put("modules", modules(items));
        data.put("sourceOrderNo", header.getBizNo());
        return data;
    }

    /** 列表：只看样品需求单来源的变更需求，附模块标签与行数。 */
    @Transactional(readOnly = true)
    public Map<String, Object> page(int pageNum, int pageSize, Integer status, String keyword) {
        LambdaQueryWrapper<BizRequirement> wrapper = new LambdaQueryWrapper<BizRequirement>()
                .eq(BizRequirement::getBizType, "sample_order")
                .eq(BizRequirement::getDeleted, 0)
                .eq(status != null, BizRequirement::getRequirementStatus, status)
                .and(keyword != null && !keyword.isBlank(),
                        q -> q.like(BizRequirement::getRequirementNo, keyword)
                                .or().like(BizRequirement::getTitle, keyword)
                                .or().like(BizRequirement::getBizNo, keyword))
                .orderByDesc(BizRequirement::getRequirementId);
        IPage<BizRequirement> page = requirementMapper.selectPage(
                new Page<>(Math.max(1, pageNum), Math.min(100, Math.max(1, pageSize))), wrapper);
        List<Long> ids = page.getRecords().stream().map(BizRequirement::getRequirementId).toList();
        Map<Long, List<BizRequirementItem>> grouped = new HashMap<>();
        if (!ids.isEmpty()) {
            for (BizRequirementItem item : itemMapper.selectList(new LambdaQueryWrapper<BizRequirementItem>()
                    .in(BizRequirementItem::getRequirementId, ids)
                    .orderByAsc(BizRequirementItem::getSortOrder))) {
                grouped.computeIfAbsent(item.getRequirementId(), k -> new ArrayList<>()).add(item);
            }
        }
        List<Map<String, Object>> records = new ArrayList<>();
        for (BizRequirement header : page.getRecords()) {
            List<BizRequirementItem> items = grouped.getOrDefault(header.getRequirementId(), List.of());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("requirementId", header.getRequirementId());
            row.put("requirementNo", header.getRequirementNo());
            row.put("title", header.getTitle());
            row.put("status", header.getRequirementStatus());
            row.put("sourceOrderNo", header.getBizNo());
            row.put("applicantName", header.getApplicantName());
            row.put("createTime", header.getCreateTime());
            row.put("cutoverMode", header.getCutoverMode());
            row.put("modules", modules(items));
            row.put("itemCount", items.size());
            records.add(row);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("records", records);
        result.put("total", page.getTotal());
        return result;
    }

    /**
     * 带出现行工程资料（只读）：样品单信息 + 客供资料 + 产品现行 BOM/路线/菲林/图纸/规范。
     * 每个模块一条单表查询，内存组装；不做跨聚合 JOIN。
     */
    @Transactional(readOnly = true)
    public Map<String, Object> context(Long orderId) {
        if (orderId == null || orderId <= 0) throw new BusinessException(422, "缺少样品需求单");
        Map<String, Object> result = new LinkedHashMap<>();
        var sample = jdbc.queryForList("SELECT o.order_no,o.customer_name,o.customer_id,"
                + "s.product_id,s.product_code,s.product_name,s.sample_qty,s.engineering_note,s.dispatch_to_id,"
                + "s.dispatch_to_name,s.dispatch_by,s.dispatch_time,s.converted_order_id "
                + "FROM sales_order o LEFT JOIN sales_sample_order s ON s.order_id=o.order_id AND s.deleted=0 "
                + "WHERE o.order_id=? AND o.deleted=0", orderId);
        if (sample.isEmpty()) throw new BusinessException(404, "样品需求单不存在");
        Map<String, Object> head = sample.getFirst();
        result.put("sampleOrder", head);
        Long productId = number(head.get("product_id"));
        result.put("customerDocs", jdbc.queryForList("SELECT id,category,file_name,version,drawing_no,"
                + "display_name,create_time FROM sys_attachment WHERE biz_type='sample_order' AND biz_id=? "
                + "AND deleted=0 ORDER BY id", orderId));
        if (productId == null || productId <= 0) {
            result.put("bom", Map.of());
            result.put("routing", Map.of());
            result.put("film", Map.of());
            result.put("drawings", List.of());
            result.put("spec", Map.of());
            return result;
        }
        result.put("bom", bom(productId));
        result.put("routing", routing(productId));
        result.put("film", film(productId));
        result.put("drawings", jdbc.queryForList("SELECT id,drawing_no,drawing_name,version,file_name,is_current "
                + "FROM sys_attachment WHERE biz_type='product' AND biz_id=? AND category='ENGINEERING_DRAWING' "
                + "AND deleted=0 ORDER BY is_current DESC,id DESC", productId));
        var spec = jdbc.queryForList("SELECT id,version_no,status,effective_from FROM product_work_spec_version "
                + "WHERE product_id=? AND deleted=0 ORDER BY effective_from DESC,id DESC LIMIT 1", productId);
        result.put("spec", spec.isEmpty() ? Map.of() : spec.getFirst());
        return result;
    }

    private Map<String, Object> bom(Long productId) {
        Map<String, Object> data = new LinkedHashMap<>();
        var rows = jdbc.queryForList("SELECT bom_id,bom_version FROM engineering_bom WHERE product_id=? "
                + "AND is_current=1 ORDER BY bom_id DESC LIMIT 1", productId);
        if (rows.isEmpty()) return data;
        Map<String, Object> bom = rows.getFirst();
        data.put("version", bom.get("bom_version"));
        data.put("items", jdbc.queryForList("SELECT item_id,material_id,material_code,material_name,"
                + "quantity,unit,process_name FROM engineering_bom_item WHERE bom_id=? ORDER BY item_id",
                bom.get("bom_id")));
        return data;
    }

    private Map<String, Object> routing(Long productId) {
        Map<String, Object> data = new LinkedHashMap<>();
        var rows = jdbc.queryForList("SELECT routing_id,routing_version FROM engineering_routing WHERE product_id=? "
                + "AND is_current=1 ORDER BY routing_id DESC LIMIT 1", productId);
        if (rows.isEmpty()) return data;
        Map<String, Object> routing = rows.getFirst();
        data.put("version", routing.get("routing_version"));
        data.put("steps", jdbc.queryForList("SELECT detail_id,process_name,major_category,process_order "
                + "FROM engineering_routing_item WHERE routing_id=? ORDER BY process_order,detail_id",
                routing.get("routing_id")));
        return data;
    }

    private Map<String, Object> film(Long productId) {
        Map<String, Object> data = new LinkedHashMap<>();
        var masters = jdbc.queryForList("SELECT master_id FROM film_master WHERE product_id=? LIMIT 1", productId);
        if (masters.isEmpty()) return data;
        Long masterId = number(masters.getFirst().get("master_id"));
        var versions = jdbc.queryForList("SELECT version_id,version_no,content_snapshot FROM film_version "
                + "WHERE master_id=? AND status='PUBLISHED' ORDER BY version_no DESC LIMIT 1", masterId);
        if (versions.isEmpty()) {
            data.put("version", null);
            data.put("styles", List.of());
            return data;
        }
        Map<String, Object> version = versions.getFirst();
        data.put("versionId", version.get("version_id"));
        data.put("version", "V" + version.get("version_no"));
        data.put("styles", filmStyles(String.valueOf(version.get("content_snapshot"))));
        return data;
    }

    /** 版本快照里的样式行（只取展示所需字段），解析失败返回空列表而不阻断页面。 */
    private List<Map<String, Object>> filmStyles(String snapshot) {
        List<Map<String, Object>> styles = new ArrayList<>();
        if (snapshot == null || snapshot.isBlank()) return styles;
        try {
            JsonNode rows = json.readTree(snapshot).path("styles");
            for (JsonNode row : rows) {
                Map<String, Object> style = new LinkedHashMap<>();
                style.put("styleId", row.path("styleId").asLong());
                style.put("styleNo", row.path("styleNo").asText(""));
                style.put("name", row.path("name").asText(""));
                style.put("colorNo", row.path("colorNo").asText(""));
                style.put("mesh", row.path("mesh").asInt());
                styles.add(style);
            }
        } catch (com.fasterxml.jackson.core.JsonProcessingException ignored) {
            // 展示用读模型：快照解析失败不阻断，前端按无样式展示。
        }
        return styles;
    }

    private void saveRows(Long requirementId, List<ChangeRequestSaveDTO.Item> rows) {
        int sort = 0;
        String user = SecurityUtils.getUsername();
        for (ChangeRequestSaveDTO.Item row : rows) {
            BizRequirementItem item = new BizRequirementItem();
            item.setRequirementId(requirementId);
            item.setModule(row.getModule());
            item.setAction(row.getAction());
            item.setTargetType(row.getTargetType());
            item.setTargetId(row.getTargetId());
            item.setTargetLabel(trim(row.getTargetLabel(), 200));
            item.setField(trim(row.getField(), 50));
            item.setNewValue(trim(row.getNewValue(), 500));
            item.setRemark(trim(row.getRemark(), 500));
            item.setSortOrder(sort++);
            item.setCreateBy(user);
            itemMapper.insert(item);
        }
    }

    /** 明细可空：不拆行时整单只写变更说明（dev-20261207-021 收口 2026-12-08）。 */
    private List<ChangeRequestSaveDTO.Item> rows(ChangeRequestSaveDTO dto) {
        List<ChangeRequestSaveDTO.Item> rows = new ArrayList<>();
        if (dto != null && dto.getRows() != null) {
            for (ChangeRequestSaveDTO.Item row : dto.getRows()) {
                if (row == null) continue;
                if (row.getModule() == null || !MODULES.contains(row.getModule())) {
                    throw new BusinessException(422, "变更模块无效（BOM/ROUTING/FILM/DRAWING/SPEC）");
                }
                if (row.getAction() == null || !ACTIONS.contains(row.getAction())) {
                    throw new BusinessException(422, "变更动作无效（ADD/UPDATE/REMOVE）");
                }
                boolean empty = blank(row.getTargetLabel()) && blank(row.getNewValue()) && blank(row.getRemark());
                if (empty) continue;
                if (blank(row.getTargetLabel())) {
                    row.setTargetLabel(moduleLabel(row.getModule()) + " 一项");
                }
                rows.add(row);
            }
        }
        boolean noRemark = dto == null || blank(dto.getRemark());
        if (rows.isEmpty() && noRemark) {
            throw new BusinessException(422, "请录入变更明细，或填写整单变更说明");
        }
        return rows;
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private static String moduleLabel(String module) {
        return switch (module) {
            case "BOM" -> "BOM";
            case "ROUTING" -> "工艺路线";
            case "FILM" -> "菲林";
            case "DRAWING" -> "图纸";
            case "SPEC" -> "作业规范";
            default -> module;
        };
    }

    private BizRequirement require(Long requirementId) {
        BizRequirement header = requirementId == null ? null : requirementMapper.selectById(requirementId);
        if (header == null || Integer.valueOf(1).equals(header.getDeleted())) {
            throw new BusinessException(404, "变更需求不存在");
        }
        return header;
    }

    private String title(ChangeRequestSaveDTO dto, String orderNo, String productName, List<ChangeRequestSaveDTO.Item> rows) {
        if (dto != null && dto.getTitle() != null && !dto.getTitle().isBlank()) {
            return trim(dto.getTitle(), 200);
        }
        Set<String> modules = new LinkedHashSet<>();
        rows.forEach(row -> modules.add(row.getModule()));
        String product = productName == null || productName.isBlank() ? "" : productName + " ";
        String scope = modules.isEmpty() ? "整单说明" : String.join("/", modules);
        return trim("变更需求 " + (orderNo == null ? "" : orderNo + " ") + product + scope, 200);
    }

    private String description(ChangeRequestSaveDTO dto, List<ChangeRequestSaveDTO.Item> rows) {
        StringBuilder text = new StringBuilder();
        for (ChangeRequestSaveDTO.Item row : rows) {
            text.append(moduleLabel(row.getModule())).append(' ').append(actionLabel(row.getAction())).append(' ')
                    .append(row.getTargetLabel());
            if (row.getNewValue() != null && !row.getNewValue().isBlank()) text.append(": ").append(row.getNewValue());
            if (row.getRemark() != null && !row.getRemark().isBlank()) text.append("（").append(row.getRemark()).append("）");
            text.append('\n');
        }
        if (dto != null && dto.getRemark() != null && !dto.getRemark().isBlank()) {
            text.append(rows.isEmpty() ? "" : "说明：").append(dto.getRemark());
        }
        return text.toString().trim();
    }

    private static String actionLabel(String action) {
        return switch (action) {
            case "ADD" -> "新增";
            case "UPDATE" -> "修改";
            case "REMOVE" -> "删除";
            default -> action;
        };
    }

    private List<String> modules(List<BizRequirementItem> items) {
        Set<String> modules = new LinkedHashSet<>();
        items.forEach(item -> modules.add(item.getModule()));
        return new ArrayList<>(modules);
    }

    private String orderNo(Long orderId) {
        var rows = jdbc.queryForList("SELECT order_no FROM sales_order WHERE order_id=?", orderId);
        return rows.isEmpty() ? null : String.valueOf(rows.getFirst().get("order_no"));
    }

    private String productName(Long orderId) {
        var rows = jdbc.queryForList("SELECT product_name FROM sales_sample_order WHERE order_id=? AND deleted=0", orderId);
        return rows.isEmpty() ? null : (String) rows.getFirst().get("product_name");
    }

    private static Long number(Object value) {
        return value instanceof Number n ? n.longValue() : null;
    }

    private static String trim(String value, int max) {
        if (value == null) return null;
        String text = value.trim();
        return text.length() <= max ? text : text.substring(0, max);
    }
}
