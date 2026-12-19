package com.jjx.engineering.service;

import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.domain.dto.DieImportDTO;
import com.jjx.engineering.enums.EngineeringResourceEnums.ActionType;
import com.jjx.engineering.query.EngineeringStorageLocationQuery;
import com.jjx.inventory.enums.StorageLocationStatusEnum;
import com.jjx.engineering.enums.EngineeringResourceEnums.DieStatus;
import com.jjx.engineering.enums.EngineeringResourceEnums.DieUsageStatus;
import com.jjx.engineering.enums.EngineeringResourceEnums.ResourceType;
import com.jjx.engineering.enums.EngineeringResourceEnums.ScreenFrameStatus;
import com.jjx.engineering.enums.EngineeringResourceEnums.ScreenPlateStatus;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class EngineeringResourceService {
    private final JdbcTemplate jdbc;
    private final com.jjx.engineering.repository.EngineeringDieModelRepository dieModels;
    private final com.jjx.engineering.query.EngineeringDieModelQuery dieQuery;
    private final EngineeringStorageLocationQuery storageLocations;
    private final com.jjx.engineering.repository.EngineeringDieSetRepository dieSetRepository;
    private final DieSetService dieSets;
    public EngineeringResourceService(JdbcTemplate jdbc) {
        this.jdbc=jdbc;
        this.dieModels=new com.jjx.engineering.repository.EngineeringDieModelRepository(jdbc);
        this.dieQuery=new com.jjx.engineering.query.EngineeringDieModelQuery(jdbc);
        this.storageLocations=new EngineeringStorageLocationQuery(jdbc);
        this.dieSetRepository=new com.jjx.engineering.repository.EngineeringDieSetRepository(jdbc);
        this.dieSets=new DieSetService(dieSetRepository);
    }
    @org.springframework.beans.factory.annotation.Autowired private com.jjx.engineering.repository.EngineeringDieUsageRepository dieUsages;

    /**
     * 网框分页列表（2026-09-21 性能改造）：
     * 老台账导入后网框 7,291 条，原实现全表返回 2.8MB JSON + 前端一次渲染上万行，页面卡死。
     * 现改为：分页 + 关键字/状态过滤 + 版面内容只回前 60 字（编辑/制版不依赖列表里的全文）。
     */
    public Map<String, Object> pageFrames(String keyword, String status, String frameNo, String frameType,
                                          String mesh, String location, String plateNo, String content,
                                          String productKeyword, Integer pageNum, Integer pageSize) {
        int pn = pageNum == null || pageNum < 1 ? 1 : pageNum;
        int ps = pageSize == null || pageSize < 1 ? 20 : Math.min(pageSize, 200);
        List<Object> args = new ArrayList<>();
        StringBuilder extra = new StringBuilder();
        if (keyword != null && !keyword.isBlank()) {
            extra.append(" AND (f.frame_no LIKE ? OR p.plate_no LIKE ? OR p.content LIKE ? OR f.remark LIKE ?)");
            String like = "%" + keyword.trim() + "%";
            args.add(like); args.add(like); args.add(like); args.add(like);
        }
        if (frameNo != null && !frameNo.isBlank()) {
            extra.append(" AND f.frame_no LIKE ?");
            args.add("%" + frameNo.trim() + "%");
        }
        if (frameType != null && !frameType.isBlank()) {
            extra.append(" AND f.frame_type LIKE ?");
            args.add("%" + frameType.trim() + "%");
        }
        if (mesh != null && !mesh.isBlank()) {
            extra.append(" AND f.mesh LIKE ?");
            args.add("%" + mesh.trim() + "%");
        }
        if (location != null && !location.isBlank()) {
            extra.append(" AND f.location LIKE ?");
            args.add("%" + location.trim() + "%");
        }
        if (plateNo != null && !plateNo.isBlank()) {
            extra.append(" AND p.plate_no LIKE ?");
            args.add("%" + plateNo.trim() + "%");
        }
        if (content != null && !content.isBlank()) {
            extra.append(" AND p.content LIKE ?");
            args.add("%" + content.trim() + "%");
        }
        if (productKeyword != null && !productKeyword.isBlank()) {
            // 用 EXISTS 子查询按关联产品过滤，避免在 JOIN 上过滤而把「关联产品」列的 GROUP_CONCAT 截短
            extra.append(" AND EXISTS (SELECT 1 FROM engineering_resource_product_rel r2"
                    + " JOIN product d2 ON d2.product_id=r2.product_id"
                    + " WHERE r2.resource_type=? AND r2.is_active=1 AND r2.resource_id=p.plate_id"
                    + " AND (d2.product_code LIKE ? OR d2.product_name LIKE ?))");
            args.add(ResourceType.SCREEN_PLATE.name());
            String likeP = "%" + productKeyword.trim() + "%";
            args.add(likeP);
            args.add(likeP);
        }
        if (status != null && !status.isBlank()) {
            ScreenFrameStatus.valueOf(status);
            extra.append(" AND f.status=?");
            args.add(status);
        }
        // 修复（2026-09-21）：SELECT 里用了 pr/prod 两个别名，FROM 必须带上对应 JOIN，
        // 否则报 bad SQL grammar（未知表别名）。参数顺序：p.status → pr.resource_type → 过滤条件 → 分页。
        String from = """
            FROM engineering_screen_frame f
            LEFT JOIN engineering_screen_plate p ON p.frame_id=f.frame_id AND p.status=?
            LEFT JOIN engineering_resource_product_rel pr ON pr.resource_type=? AND pr.resource_id=p.plate_id AND pr.is_active=1
            LEFT JOIN product prod ON prod.product_id=pr.product_id
            WHERE f.del_flag='0' AND f.v2_registered=0
            """;
        List<Object> countArgs = new ArrayList<>();
        countArgs.add(ScreenPlateStatus.ACTIVE.name());
        countArgs.add(ResourceType.SCREEN_PLATE.name());
        countArgs.addAll(args);
        Integer total = jdbc.queryForObject("SELECT COUNT(DISTINCT f.frame_id) " + from + extra,
                Integer.class, countArgs.toArray());
        List<Object> pageArgs = new ArrayList<>(countArgs);
        pageArgs.add(ps);
        pageArgs.add((pn - 1) * ps);
        List<Map<String, Object>> records = jdbc.queryForList("""
                SELECT f.*,p.plate_id plate_id,p.plate_no plate_no,LEFT(p.content,60) content,
                  GROUP_CONCAT(DISTINCT CONCAT(pr.product_id, ':', prod.product_code, ' ', prod.product_name)
                    ORDER BY prod.product_code SEPARATOR '||') product_refs
                """ + from + extra + " GROUP BY f.frame_id,p.plate_id ORDER BY f.frame_no LIMIT ? OFFSET ?",
                pageArgs.toArray());
        Map<String, Object> result = new java.util.LinkedHashMap<>();
        result.put("records", records);
        result.put("total", total == null ? 0 : total);
        return result;
    }

    /**
     * 刀模分页列表（2026-09-21 性能改造）：老台账导入后 12,134 条，原全表返回 4.8MB JSON。
     */
    public Map<String, Object> pageDies(String keyword, String status, Integer pageNum, Integer pageSize) {
        return pageDies(keyword,status,null,null,pageNum,pageSize);
    }

    public Map<String, Object> pageDies(String keyword, String status, Boolean onlyBorrowed, Integer pageNum, Integer pageSize) {
        return pageDies(keyword,status,onlyBorrowed,null,pageNum,pageSize);
    }

    public Map<String, Object> pageDies(String keyword, String status, Boolean onlyBorrowed, Boolean effective, Integer pageNum, Integer pageSize) {
        return pageDies(keyword,status,onlyBorrowed,effective,null,pageNum,pageSize);
    }
    public Map<String,Object> pageDies(String keyword,String status,Boolean onlyBorrowed,Boolean effective,String setCondition,Integer pageNum,Integer pageSize) {
        int pn = pageNum == null || pageNum < 1 ? 1 : pageNum;
        int ps = pageSize == null || pageSize < 1 ? 20 : Math.min(pageSize, 200);
        List<Object> args = new ArrayList<>();
        String extra = dieQuery.filter(keyword,status,onlyBorrowed,effective,setCondition,args);
        Integer total=dieQuery.count(extra,args);
        List<Map<String,Object>> records=dieQuery.dieRows(extra,args,ps,(pn-1)*ps);
        Map<String, Object> result = new java.util.LinkedHashMap<>();
        for(var row:records) {
            Object value=row.get("is_borrowed");
            row.put("is_borrowed",Boolean.TRUE.equals(value) || value instanceof Number n && n.intValue()!=0);
        }
        result.put("records", records);
        result.put("total", total == null ? 0 : total);
        return result;
    }

    /** 刀模筛选条件（列表与导出共用）：返回 WHERE 之后片段，参数按顺序追加到 args。 */
    private String dieFilter(String keyword,String status,Boolean onlyBorrowed,List<Object> args) {
        return dieQuery.filter(keyword,status,onlyBorrowed,null,args);
    }

    /** 有效口径：effective=true 只看已关联已建档产品的刀模，false 只看待关联（dev-20261205-020）。 */
    private String dieFilter(String keyword,String status,Boolean onlyBorrowed,Boolean effective,List<Object> args) {
        return dieQuery.filter(keyword,status,onlyBorrowed,effective,args);
    }

    /**
     * 刀模台账导出（dev-20261202-006）：与列表同筛选口径，导出当前条件全部行。
     *
     * <p>权限沿用页面查看权限；12,134 条老台账一次导出为单文件，不做分片。</p>
     */
    public void exportDies(String keyword, String status, jakarta.servlet.http.HttpServletResponse response) {
        exportDies(keyword,status,null,response);
    }

    public void exportDies(String keyword, String status, Boolean onlyBorrowed, jakarta.servlet.http.HttpServletResponse response) {
        exportDies(keyword,status,onlyBorrowed,null,response);
    }
    public void exportDies(String keyword,String status,Boolean onlyBorrowed,String setCondition,jakarta.servlet.http.HttpServletResponse response) {
        List<Object> args = new ArrayList<>();
        String extra = dieQuery.filter(keyword,status,onlyBorrowed,null,setCondition,args);
        List<Map<String,Object>> rows = dieQuery.dieRows(extra,args,null,null);
        if (rows.isEmpty()) {
            throw new BusinessException("导出数据为空");
        }
        List<com.jjx.engineering.domain.vo.DieExportVO> list = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            com.jjx.engineering.domain.vo.DieExportVO vo = new com.jjx.engineering.domain.vo.DieExportVO();
            vo.setDieNo(text(r.get("die_no")));
            vo.setDieName(text(r.get("die_name")));
            vo.setPurpose(text(r.get("purpose")));
            vo.setSpecification(text(r.get("specification")));
            vo.setVersion(text(r.get("version")));
            vo.setQuantity(r.get("quantity") == null ? null : ((Number) r.get("quantity")).intValue());
            vo.setManagementMode("SET".equals(r.get("management_mode"))?"整套":"SINGLE".equals(r.get("management_mode"))?"单把":"待确认");
            vo.setSetLabel(text(r.get("set_label")));
            vo.setLocation(text(r.get("location")));
            vo.setLocationCode(text(r.get("location_code")));
            vo.setLocationName(text(r.get("location_name")));
            vo.setSlotNo(r.get("slot_no") == null ? null : ((Number) r.get("slot_no")).intValue());
            Object date = r.get("stock_in_date");
            vo.setStockInDate(date == null ? null : java.time.LocalDate.parse(String.valueOf(date)));
            vo.setStatus(dieStatusLabel(text(r.get("status"))));
            vo.setProductRefs(refText(text(r.get("product_refs"))));
            vo.setRemark(text(r.get("remark")));
            list.add(vo);
        }
        com.jjx.common.utils.ExcelUtils.export(response, list, com.jjx.engineering.domain.vo.DieExportVO.class, "刀模台账");
    }

    private String dieStatusLabel(String status) {
        if (status == null) {
            return "";
        }
        try {
            return switch (DieStatus.valueOf(status)) {
                case AVAILABLE -> "可用";
                case MAINTENANCE -> "维护中";
                case STOPPED -> "停用";
                case REPLACED -> "已重做";
                case SCRAPPED -> "已报废";
            };
        } catch (IllegalArgumentException e) {
            return status;
        }
    }

    /** GROUP_CONCAT 的「产品ID:编码 名称||…」转导出用「编码 名称；…」。 */
    private String refText(String refs) {
        if (refs == null || refs.isBlank()) {
            return "";
        }
        List<String> out = new ArrayList<>();
        for (String part : refs.split("\\|\\|")) {
            int idx = part.indexOf(':');
            out.add(idx >= 0 ? part.substring(idx + 1) : part);
        }
        return String.join("；", out);
    }

    @Transactional
    public Long saveDie(Map<String, Object> body) {
        Long id = longValue(body.get("dieId"));
        boolean creating = id == null;
        DieSetService.Definition definition=null,previousDefinition=null;
        if(creating||body.containsKey("managementMode")) {
            var command=new java.util.LinkedHashMap<>(body);
            if(creating)command.putIfAbsent("managementMode","SET");
            previousDefinition=creating?null:dieSets.get(id,true);
            definition=dieSets.prepare(command,previousDefinition);
            if(!creating&&!dieUsages.unreturned(id).isEmpty())throw new BusinessException("刀模仍在借，不能修改套装总数或清单，请先核对归还");
        }
        String no = id==null ? dieModels.nextNumber() : dieModels.existingNumber(id); String name = text(body.get("dieName")); if(name==null||name.isBlank())name=no;
        Object rawLocationId = body.containsKey("locationId") ? body.get("locationId") : body.get("location_id");
        Object rawSlotNo = body.containsKey("slotNo") ? body.get("slotNo") : body.get("slot_no");
        Long locationId = longValue(rawLocationId);
        Integer slotNo = slotNoValue(rawSlotNo);
        boolean retired = isRetiredDie(creating ? DieStatus.AVAILABLE.name() : dieQuery.dieStatus(id));
        validateDiePositionPresence(locationId, slotNo, retired);
        if (locationId != null) requireDieLeaf(locationId);
        if (id == null) {
            id = insertDie(no, name, text(body.get("purpose")), text(body.get("specification")), text(body.get("version")), locationId, slotNo, null, text(body.get("remark")));
        } else {
            jdbc.update("UPDATE engineering_die SET die_no=?,die_name=?,purpose=?,specification=?,version=?,location_id=?,slot_no=?,remark=?,update_by=? WHERE die_id=? AND del_flag='0'",
                    no,name,text(body.get("purpose")),text(body.get("specification")),text(body.get("version")),locationId,slotNo,text(body.get("remark")),username(),id);
        }
        if(definition!=null) {
            dieSets.save(id,definition,username());
            if(!definition.equals(previousDefinition))log(ResourceType.DIE,id,ActionType.UPDATE_SET,null,null,null,null,
                    "套装维护："+definition.managementMode()+"；"+(definition.setLabel()==null?"":definition.setLabel())+"；总把数"+definition.quantity()+"；清单"+definition.members().size()+"行");
        }
        if(body.containsKey("detail")) {
            String detail=text(body.get("detail"));
            if(detail!=null&&detail.length()>500)throw new BusinessException("刀模详情不能超过500字");
            jdbc.update("UPDATE engineering_die SET detail=? WHERE die_id=?",detail,id);
        }
        if(body.containsKey("machineModels")) {
            List<String> models = machineModels(body);
            // 新建刀模的机种必须已建档为产品：机种↔产品一对一，产品未建档不允许新建（dev-20261205-020）。
            if (creating) requireBuiltProducts(models);
            dieModels.replace(id, models, text(body.get("purpose")), username());
        } else if (creating) {
            throw new BusinessException("新建刀模必须关联已建档产品（机种号）");
        } else syncProducts(ResourceType.DIE, id, productIds(body), text(body.get("purpose")));
        return id;
    }

    /** 新建刀模前置校验：每个机种号都必须已有产品档案。 */
    private void requireBuiltProducts(List<String> models) {
        if (models.isEmpty()) throw new BusinessException("新建刀模必须关联已建档产品（机种号）");
        Map<String, Long> built = dieModels.productIds(models);
        List<String> missing = models.stream()
                .filter(model -> !built.containsKey(model == null ? "" : model.toUpperCase(Locale.ROOT)))
                .toList();
        if (!missing.isEmpty())
            throw new BusinessException("机种未建档，请先在产品档案建产品：" + String.join("、", missing));
    }

    /**
     * 存量刀模手动关联已建档产品（dev-20261205-020）。
     *
     * <p>存量机种尚未建档时只保留机种号；产品建档后由操作员在刀模管理逐个关联，不做系统自动回填。</p>
     */
    @Transactional
    public void associateDieProducts(Long dieId, Map<String, Object> body) {
        var die = dieUsages.lockDie(dieId);
        List<Long> productIds = productIds(body);
        if (productIds.isEmpty()) throw new BusinessException("请选择要关联的产品");
        List<String> linked = new ArrayList<>();
        for (Long productId : productIds) {
            if (productId == null) continue;
            String model = dieModels.productModel(productId);
            dieModels.associateProduct(dieId, productId, model, username());
            linked.add(model);
        }
        if (linked.isEmpty()) throw new BusinessException("请选择要关联的产品");
        log(ResourceType.DIE, dieId, ActionType.LINK_PRODUCT, die.status().name(), die.status().name(), null, null,
                "关联产品（机种号）：" + String.join("、", linked));
    }

    /** 解除刀模与产品的关联：只清 product_id，机种号保留为待关联。 */
    @Transactional
    public void unlinkDieProduct(Long dieId, Long productId) {
        var die = dieUsages.lockDie(dieId);
        String model = dieModels.productModel(productId);
        if (dieModels.detachProduct(dieId, productId, username()) == 0)
            throw new BusinessException("该刀模未关联此产品");
        log(ResourceType.DIE, dieId, ActionType.UNLINK_PRODUCT, die.status().name(), die.status().name(), null, null,
                "解除产品关联（机种号）：" + model);
    }

    @Transactional
    public Long actOnDie(Long dieId, Map<String, Object> body) {
        ActionType action = ActionType.valueOf(required(body, "actionType"));
        var die = dieUsages.lockDie(dieId);
        DieStatus before = die.status();
        if (before == DieStatus.SCRAPPED || before == DieStatus.REPLACED)
            throw new BusinessException("已报废或已重做的刀模不可再维护");
        if (action == ActionType.REPAIR || action == ActionType.STOP || action == ActionType.REMAKE || action == ActionType.SCRAP) {
            var active = dieUsages.unreturned(dieId);
            if (!active.isEmpty()) throw new BusinessException("刀模仍在借，不可维护；" + active.stream()
                    .map(usage -> "借用人：" + usage.borrower() + "，预计归还：" + (usage.dueDate() == null ? "未填写" : usage.dueDate()))
                    .collect(java.util.stream.Collectors.joining("；")));
        }
        String description = text(body.get("description"));
        if (action == ActionType.REMAKE) {
            String newNo = dieModels.nextNumber();
            Long successor = insertDie(newNo, die.name(), die.purpose(),
                    die.specification(), die.version(), null, null, dieId, description);
            dieModels.copyDetail(dieId,successor);
            dieSetRepository.copy(dieId,successor);
            dieModels.copyLocation(dieId,successor);
            jdbc.update("INSERT INTO engineering_resource_product_rel(resource_type,resource_id,product_id,machine_model,purpose,is_active,create_by) SELECT resource_type,?,product_id,machine_model,purpose,is_active,? FROM engineering_resource_product_rel WHERE resource_type=? AND resource_id=? AND is_active=1",
                    successor, username(), ResourceType.DIE.name(), dieId);
            jdbc.update("UPDATE engineering_die SET status=?,update_by=? WHERE die_id=?", DieStatus.REPLACED.name(), username(), dieId);
            log(ResourceType.DIE, dieId, action, before.name(), DieStatus.REPLACED.name(), ResourceType.DIE, successor, description);
            return successor;
        }
        DieStatus after = switch (action) {
            case REPAIR -> DieStatus.MAINTENANCE;
            case STOP -> DieStatus.STOPPED;
            case ENABLE -> DieStatus.AVAILABLE;
            case SCRAP -> DieStatus.SCRAPPED;
            default -> throw new BusinessException("该动作不适用于刀模");
        };
        jdbc.update("UPDATE engineering_die SET status=?,update_by=? WHERE die_id=?", after.name(), username(), dieId);
        log(ResourceType.DIE, dieId, action, before.name(), after.name(), null, null, description);
        return dieId;
    }

    public List<Map<String, Object>> products(String type, Long id) {
        ResourceType.valueOf(type);
        return dieQuery.products(type,id);
    }

    /**
     * 反查：某产品关联的工程资源（含库位）——目前支持刀模 DIE（dev-20260929-023）。
     */
    public List<Map<String, Object>> resourcesByProduct(String type, Long productId) {
        ResourceType rt = ResourceType.valueOf(type);
        if (rt == ResourceType.DIE) {
            return dieQuery.byProduct(productId);
        }
        return List.of();
    }

    @Transactional
    public void replaceProducts(String type, Long id, Map<String, Object> body) {
        ResourceType resourceType = ResourceType.valueOf(type);
        if (resourceType != ResourceType.DIE)
            throw new BusinessException("菲林和网版的适用产品由图案关联确定");
        if(body.containsKey("machineModels")) dieModels.replace(id,machineModels(body),text(body.get("purpose")),username());
        else syncProducts(resourceType, id, productIds(body), text(body.get("purpose")));
    }

    public List<Map<String, Object>> maintenance(String type, Long id) {
        ResourceType.valueOf(type);
        return jdbc.queryForList("SELECT * FROM engineering_resource_maintenance WHERE resource_type=? AND resource_id=? ORDER BY operate_time DESC,maintenance_id DESC", type, id);
    }

    /** 刀模使用记录（领用/归还）列表，dev-20261202-008。 */
    public List<Map<String, Object>> dieUsages(Long dieId) {
        Integer exists = jdbc.queryForObject(
                "SELECT COUNT(*) FROM engineering_die WHERE die_id=? AND del_flag='0'", Integer.class, dieId);
        if (exists == null || exists == 0) {
            throw new BusinessException("刀模不存在：" + dieId);
        }
        return dieQuery.usages(dieId);
    }

    /**
     * 领用刀模（dev-20261202-008）：只有可用状态可领，且同一刀模同时只能有一条在借。
     *
     * <p>并发：事务内对刀模行 FOR UPDATE 后再判在借，避免两人同时领同一把。</p>
     */
    @Transactional
    public Long borrowDie(Long dieId, Map<String, Object> body) {
        String borrower = required(body, "borrower");
        var die = dieUsages.lockDie(dieId);
        if (die.status() != DieStatus.AVAILABLE)
            throw new BusinessException("只有可用状态的刀模才能领用（当前：" + dieStatusLabel(die.status().name()) + "）");
        if (!dieUsages.unreturned(dieId).isEmpty())
            throw new BusinessException("该刀模仍在借，请先登记归还");
        int quantity;
        try {
            Object rawQuantity = body.get("quantity");
            quantity = rawQuantity == null || String.valueOf(rawQuantity).isBlank() ? 1
                    : new java.math.BigDecimal(String.valueOf(rawQuantity)).intValueExact();
        } catch (NumberFormatException | ArithmeticException error) {
            throw new BusinessException("领用把数必须为正整数");
        }
        if (quantity < 1) throw new BusinessException("领用把数必须大于 0");
        // Owner 选择A：数量为空保留原领用规则，不补写数量；已录数量严格校验上限。
        if (die.quantity() != null && quantity > die.quantity())
            throw new BusinessException("领用把数不得超过刀模数量（" + die.quantity() + "）");
        // 只有关联了已建档产品的刀模才是有效刀模，未关联的不允许领用（dev-20261205-020）。
        if (!dieModels.hasBuiltProduct(dieId))
            throw new BusinessException("刀模未关联已建档产品，不是有效刀模，不能领用；请先在刀模管理关联产品");
        var definition=dieSets.get(dieId,false);
        if(definition!=null&&definition.managementMode()!=null) {
            if(definition.quantity()==null||definition.quantity()<=0)throw new BusinessException("请先维护套内总把数");
            if(body.get("quantity")==null)quantity=definition.quantity();
            if(quantity!=definition.quantity())throw new BusinessException("整套/单把档案需完整领用，共"+definition.quantity()+"把");
            if(definition.members().stream().anyMatch(member -> !"AVAILABLE".equals(member.get("status"))))
                throw new BusinessException("套内存在缺件或维修，不能整套领用；请核实所需项目清单");
        }
        String orderNo = text(body.get("orderNo"));
        String remark = text(body.get("remark"));
        java.sql.Date due = parseDate(text(body.get("dueDate")));
        long id = dieUsages.borrow(dieId, borrower, quantity, due == null ? null : due.toLocalDate(), orderNo, remark, username());
        if(definition!=null&&definition.managementMode()!=null) dieSetRepository.snapshotUsage(id,definition.managementMode(),definition.setLabel());
        log(ResourceType.DIE, dieId, ActionType.BORROW, die.status().name(), die.status().name(), null, null,
                usageDescription(id, borrower, quantity, due == null ? null : due.toLocalDate(), orderNo));
        return id;
    }

    /** 归还刀模（dev-20261202-008）：只改本行，幂等失败提示。 */
    @Transactional
    public void returnDie(Long usageId) {
        returnDie(usageId,Map.of());
    }

    @Transactional
    public void returnDie(Long usageId,Map<String,Object> body) {
        // 初查只取父ID；随后先锁刀模，再锁使用记录，与维护/领用锁顺序一致。
        var initial = dieUsages.findUsage(usageId, false);
        var die = dieUsages.lockDie(initial.dieId());
        var usage = dieUsages.findUsage(usageId, true);
        if(body.containsKey("quantity")) {
            int quantity=DieSetService.positive(body.get("quantity"),"本次归还把数");
            String requestId=DieSetService.text(body.get("requestId"));
            if(requestId==null||!requestId.matches("[A-Za-z0-9_-]{8,64}"))throw new BusinessException("请提供有效归还请求号，避免重复登记");
            String remark=DieSetService.text(body.get("remark"));
            if(remark!=null&&remark.length()>500)throw new BusinessException("归还说明最多500字");
            var prior=dieSetRepository.priorReturn(usageId,requestId);
            if(prior!=null) {
                if(((Number)prior.get("quantity")).intValue()!=quantity||!java.util.Objects.equals(DieSetService.text(prior.get("remark")),remark))
                    throw new BusinessException("归还请求号已使用，请刷新核对");
                return;
            }
            if(!usage.unreturned())throw new BusinessException("该领用记录已归还");
            if(die.status()==DieStatus.SCRAPPED||die.status()==DieStatus.REPLACED)throw new BusinessException("刀模已报废或已重做，不能登记归还");
            int returned=dieSetRepository.returned(usageId);
            if(quantity>usage.quantity()-returned)throw new BusinessException("本次归还不得超过未归还把数（"+(usage.quantity()-returned)+"）");
            dieSetRepository.recordReturn(usageId,quantity,requestId,remark,username());
            if(returned+quantity==usage.quantity()&&!dieUsages.returnUsage(usageId,username()))throw new BusinessException("归还状态已变化，请刷新");
            log(ResourceType.DIE,die.id(),ActionType.RETURN,die.status().name(),die.status().name(),null,null,
                    truncate("使用记录#"+usageId+"；本次实还"+quantity+"把，累计"+(returned+quantity)+"/"+usage.quantity()+"把"+(remark==null?"":"；"+remark),500));
            return;
        }
        if (!usage.unreturned()) throw new BusinessException("该领用记录不存在或已归还");
        if (die.status() == DieStatus.SCRAPPED || die.status() == DieStatus.REPLACED)
            throw new BusinessException("刀模已报废或已重做，不能登记归还；请核实刀模与领用记录");
        if(dieSetRepository.usageMode(usageId)!=null)throw new BusinessException("整套/单把领用必须填写实际归还把数");
        if(dieSetRepository.returned(usageId)>0)throw new BusinessException("已有部分归还，请填写本次实际归还把数");
        if (!dieUsages.returnUsage(usageId, username())) throw new BusinessException("该领用记录不存在或已归还");
        log(ResourceType.DIE, die.id(), ActionType.RETURN, die.status().name(), die.status().name(), null, null,
                usageDescription(usage.id(), usage.borrower(), usage.quantity(), usage.dueDate(), usage.orderNo()));
    }

    private String usageDescription(long id, String borrower, int quantity, java.time.LocalDate dueDate, String orderNo) {
        return truncate("使用记录#" + id + "；领用人：" + borrower + "；把数：" + quantity + "；预计归还："
                + (dueDate == null ? "未填写" : dueDate) + (orderNo == null || orderNo.isBlank() ? "" : "；工单/机台：" + orderNo), 500);
    }

    private String truncate(String s, int max) {
        return s != null && s.length() > max ? s.substring(0, max) : s;
    }

    /**
     * 刀模 Excel 导入（2026-09-21）。
     *
     * <p>规则：
     * · 按刀模编号 upsert（存在→更新，不存在→新增），编号大写去空格；
     * · 刀模名称留空 → 用编号；
     * · 状态支持中文（可用/维护中/停用/已重做/报废，以及 无刀/空档/只印刷/打样款… → 停用）与英文枚举；
     * · 存放位置：多个库位（2 个以上空格 / 、 / , / ; 分隔）规范化为「；」分隔并去重；
     * · 共用刀模号 → 备注前缀「共用 XX-000」；备注超 500 字截断；
     * · 单行失败不中断整体，返回失败明细（最多 20 条）。</p>
     *
     * @return {total, inserted, updated, failed, errors}
     */
    @Transactional
    public Map<String, Object> importDies(List<DieImportDTO> rows) {
        int inserted = 0;
        int updated = 0;
        int failed = 0;
        List<String> errors = new ArrayList<>();
        int rowNo = 1; // 第 1 行是表头
        for (DieImportDTO dto : rows) {
            rowNo++;
            try {
                String no = normalizeDieNo(dto.getDieNo());
                if (no == null) {
                    throw new BusinessException("刀模编号为空");
                }
                String name = text(dto.getDieName());
                if (name == null) {
                    name = no;
                }
                String status = parseDieStatus(dto.getStatus());
                boolean retired = isRetiredDie(status);
                String locationText = dto.getLocation() == null ? null : dto.getLocation().trim();
                Long locationId = null;
                if (locationText != null && !locationText.isEmpty()) {
                    Long warehouseId = storageLocations.dieWarehouseId();
                    var location = storageLocations.dieLocationByText(warehouseId, locationText);
                    if (location == null)
                        throw new BusinessException("存放位置匹配不到刀模仓 WH-DIE 的标准库位名称或编码：" + locationText);
                    locationId = location.locationId();
                    requireDieLeaf(locationId);
                }
                Integer slotNo = dto.getSlotNo();
                validateDiePositionPresence(locationId, slotNo, retired);
                String remark = buildDieRemark(dto.getShareDieNo(), dto.getRemark());
                java.sql.Date stockIn = parseDate(dto.getStockInDate());

                Long existId = dieIdByNo(no);
                var previous=existId==null?null:dieSets.get(existId,true);
                if(existId!=null&&!dieUsages.unreturned(existId).isEmpty())throw new BusinessException("刀模仍在借，不能通过导入改动套装数量");
                DieSetService.Definition imported=null;
                if(DieSetService.text(dto.getManagementMode())!=null||(previous!=null&&previous.managementMode()!=null)) {
                    Map<String,Object> command=new java.util.LinkedHashMap<>();
                    String mode=DieSetService.text(dto.getManagementMode());
                    command.put("managementMode",mode==null?previous.managementMode():parseDieManagementMode(mode));
                    command.put("quantity",dto.getQuantity()==null&&previous!=null?previous.quantity():dto.getQuantity());
                    command.put("setLabel",dto.getSetLabel()==null&&previous!=null?previous.setLabel():dto.getSetLabel());
                    command.put("members",previous==null?List.of():previous.members());
                    imported=dieSets.prepare(command,previous);
                }
                if (existId == null) {
                    jdbc.update("""
                            INSERT INTO engineering_die(die_no,die_name,purpose,specification,version,quantity,location_id,slot_no,stock_in_date,status,remark,create_by)
                            VALUES(?,?,?,?,?,?,?,?,?,?,?,?)
                            """, no, name, text(dto.getPurpose()), text(dto.getSpecification()), text(dto.getVersion()),
                            dto.getQuantity(), locationId, slotNo, stockIn, status, remark, username());
                    inserted++;
                } else {
                    jdbc.update("""
                            UPDATE engineering_die SET die_name=?,purpose=?,specification=?,version=?,quantity=?,location_id=?,slot_no=?,stock_in_date=?,status=?,remark=?,update_by=?
                             WHERE die_id=? AND del_flag='0'
                            """, name, text(dto.getPurpose()), text(dto.getSpecification()), text(dto.getVersion()),
                            dto.getQuantity(), locationId, slotNo, stockIn, status, remark, username(), existId);
                    updated++;
                }
                if(imported!=null)dieSets.save(existId==null?dieIdByNo(no):existId,imported,username());
            } catch (Exception e) {
                failed++;
                if (errors.size() < 20) {
                    errors.add("第" + rowNo + "行[" + (dto.getDieNo() == null ? "" : dto.getDieNo()) + "]：" + e.getMessage());
                }
            }
        }
        Map<String, Object> result = new java.util.LinkedHashMap<>();
        result.put("total", rows.size());
        result.put("inserted", inserted);
        result.put("updated", updated);
        result.put("failed", failed);
        result.put("errors", errors);
        return result;
    }

    private String parseDieManagementMode(String mode) {
        return switch(mode.toUpperCase(Locale.ROOT)) {case "整套", "套", "SET" -> "SET";case "单把", "把", "SINGLE" -> "SINGLE";default -> throw new BusinessException("管理方式只能为整套或单把");};
    }

    /** 刀模编号规范化：大写、去所有空白。 */
    private String normalizeDieNo(String raw) {
        if (raw == null) {
            return null;
        }
        String no = raw.replaceAll("\\s+", "").toUpperCase();
        return no.isBlank() ? null : no;
    }

    private Long dieIdByNo(String dieNo) {
        List<Long> ids = jdbc.queryForList(
                "SELECT die_id FROM engineering_die WHERE die_no=? AND del_flag='0' ORDER BY die_id LIMIT 1", Long.class, dieNo);
        return ids.isEmpty() ? null : ids.get(0);
    }

    /**
     * 状态解析：支持英文枚举 + 中文（含老台账里的写法）。
     * 老台账里「无刀 / 空档 / 只印刷 / 打样款(无刀) / 暂不用」按 停用 处理（口径 2026-09-21 Leo 确认）。
     */
    private String parseDieStatus(String raw) {
        String s = raw == null ? "" : raw.replaceAll("\\s+", "").trim();
        if (s.isEmpty()) {
            return DieStatus.AVAILABLE.name();
        }
        for (DieStatus st : DieStatus.values()) {
            if (st.name().equalsIgnoreCase(s)) {
                return st.name();
            }
        }
        if (s.contains("报废")) {
            return DieStatus.SCRAPPED.name();
        }
        if (s.contains("重做")) {
            return DieStatus.REPLACED.name();
        }
        if (s.contains("维修") || s.contains("送修") || s.contains("维护") || s.contains("委外")) {
            return DieStatus.MAINTENANCE.name();
        }
        if (s.contains("停用") || s.contains("无刀") || s.contains("空档") || s.contains("只印刷")
                || s.contains("不印刷") || s.contains("打样") || s.contains("暂不用")) {
            return DieStatus.STOPPED.name();
        }
        if (s.contains("可用") || s.contains("正常") || s.contains("使用中")) {
            return DieStatus.AVAILABLE.name();
        }
        throw new BusinessException("状态无法识别：" + raw + "（可用 维护中 停用 已重做 报废）");
    }

    private String buildDieRemark(String shareDieNo, String remark) {
        StringBuilder sb = new StringBuilder();
        String share = text(shareDieNo);
        if (share != null) {
            sb.append("共用 ").append(share.replaceAll("\\s+", "").toUpperCase()).append("；");
        }
        String r = text(remark);
        if (r != null) {
            sb.append(r);
        }
        String out = sb.toString();
        if (out.isEmpty()) {
            return null;
        }
        return out.length() > 500 ? out.substring(0, 500) : out;
    }

    private java.sql.Date parseDate(String raw) {
        String s = raw == null ? "" : raw.trim();
        if (s.isEmpty()) {
            return null;
        }
        String normalized = s.replace('/', '-').replace('.', '-');
        if (normalized.length() >= 10) {
            normalized = normalized.substring(0, 10);
        }
        try {
            return java.sql.Date.valueOf(java.time.LocalDate.parse(normalized));
        } catch (Exception e) {
            throw new BusinessException("入库日期格式应为 yyyy-MM-dd：" + raw);
        }
    }

    private Long insertDie(String no,String name,String purpose,String spec,String version,Long locationId,Integer slotNo,Long predecessor,String remark) {
        KeyHolder key = new GeneratedKeyHolder();
        jdbc.update(c -> {
            PreparedStatement ps = c.prepareStatement("INSERT INTO engineering_die(die_no,die_name,purpose,specification,version,location_id,slot_no,status,predecessor_id,remark,create_by) VALUES(?,?,?,?,?,?,?,?,?,?,?)", Statement.RETURN_GENERATED_KEYS);
            ps.setString(1,no); ps.setString(2,name); ps.setString(3,purpose); ps.setString(4,spec); ps.setString(5,version);
            if(locationId==null)ps.setNull(6,java.sql.Types.BIGINT);else ps.setLong(6,locationId);
            if(slotNo==null)ps.setNull(7,java.sql.Types.INTEGER);else ps.setInt(7,slotNo);
            ps.setString(8,DieStatus.AVAILABLE.name()); if(predecessor==null) ps.setNull(9,java.sql.Types.BIGINT); else ps.setLong(9,predecessor);
            ps.setString(10,remark); ps.setString(11,username()); return ps;
        }, key); return key.getKey().longValue();
    }

    /** 已报废/已重做刀模允许不填存放位置。 */
    private boolean isRetiredDie(String status) {
        return DieStatus.SCRAPPED.name().equals(status) || DieStatus.REPLACED.name().equals(status);
    }

    private Integer slotNoValue(Object value) {
        if (value == null || String.valueOf(value).isBlank()) return null;
        try {
            return new java.math.BigDecimal(String.valueOf(value).trim()).intValueExact();
        } catch (NumberFormatException | ArithmeticException e) {
            throw new BusinessException("小格号须为 1-99 的整数，或留空");
        }
    }

    /** 位置必填与序号范围：非 SCRAPPED/REPLACED 必有库位；小格号仅 1-99 或空。 */
    private void validateDiePositionPresence(Long locationId, Integer slotNo, boolean retired) {
        if (slotNo != null && (slotNo < 1 || slotNo > 99))
            throw new BusinessException("小格号须为 1-99 的整数，或留空");
        if (locationId == null) {
            if (slotNo != null) throw new BusinessException("请选择库位后再填写小格号");
            if (!retired) throw new BusinessException("请选择存放库位（已报废或已重做刀模可不填）");
        }
    }

    /** 刀模库位只能是 WH-DIE 的启用末级位；上级停用/他仓/不存在同样拒绝。 */
    private void requireDieLeaf(Long locationId) {
        Long dieWarehouseId = storageLocations.dieWarehouseId();
        var location = storageLocations.location(locationId);
        if (location == null) throw new BusinessException("库位不存在：" + locationId);
        if (!java.util.Objects.equals(dieWarehouseId, location.warehouseId()))
            throw new BusinessException("只能选择刀模仓（WH-DIE）的库位：" + location.locationName());
        if (!StorageLocationStatusEnum.NORMAL.getCode().equals(location.status()))
            throw new BusinessException("库位已停用：" + location.locationName());
        if (storageLocations.childrenCount(locationId) > 0)
            throw new BusinessException("请选择末级库位（格）：" + location.locationName());
        Long parentId = location.parentId();
        int depth = 0;
        while (parentId != null) {
            if (++depth > 50) throw new BusinessException("库位层级异常：" + location.locationName());
            var parent = storageLocations.location(parentId);
            if (parent == null || !java.util.Objects.equals(dieWarehouseId, parent.warehouseId()))
                throw new BusinessException("库位上级不存在或不属于刀模仓：" + location.locationName());
            if (!StorageLocationStatusEnum.NORMAL.getCode().equals(parent.status()))
                throw new BusinessException("库位上级已停用：" + location.locationName());
            parentId = parent.parentId();
        }
    }

    private List<String> machineModels(Map<String,Object> body) {
        Object raw=body.get("machineModels");if(!(raw instanceof List<?> list))throw new BusinessException("关联机种号格式错误");
        List<String> models=list.stream().map(v->com.jjx.engineering.service.DieRegisterPlanner.normalize(String.valueOf(v))).filter(v->!v.isBlank()).distinct().toList();
        if(models.stream().anyMatch(v->v.length()>50))throw new BusinessException("机种号不能超过50字符");return models;
    }
    private void syncProducts(ResourceType type, Long id, List<Long> productIds, String purpose) {
        if(type==ResourceType.DIE) {dieModels.replace(id,dieModels.modelsForProducts(productIds),purpose,username());return;}
        jdbc.update("UPDATE engineering_resource_product_rel SET is_active=0 WHERE resource_type=? AND resource_id=?", type.name(), id);
        for (Long productId : productIds) {
            Integer exists = jdbc.queryForObject("SELECT COUNT(*) FROM product WHERE product_id=?", Integer.class, productId);
            if (exists == null || exists == 0) throw new BusinessException("产品不存在：" + productId);
            jdbc.update("INSERT INTO engineering_resource_product_rel(resource_type,resource_id,product_id,purpose,is_active,create_by) VALUES(?,?,?,?,1,?) ON DUPLICATE KEY UPDATE purpose=VALUES(purpose),is_active=1,update_time=NOW()",
                    type.name(),id,productId,purpose,username());
        }
    }

    private void log(ResourceType type,Long id,ActionType action,String before,String after,ResourceType successorType,Long successorId,String description) {
        jdbc.update("INSERT INTO engineering_resource_maintenance(resource_type,resource_id,action_type,before_status,after_status,successor_type,successor_id,description,operator) VALUES(?,?,?,?,?,?,?,?,?)",
                type.name(),id,action.name(),before,after,successorType==null?null:successorType.name(),successorId,description,username());
    }

    @SuppressWarnings("unchecked")
    private List<Long> productIds(Map<String,Object> body) {
        Object raw=body.get("productIds"); if(!(raw instanceof List<?> list)) return List.of();
        return list.stream().map(this::longValue).filter(java.util.Objects::nonNull).distinct().toList();
    }
    private String required(Map<String,Object> b,String key){String v=text(b.get(key));if(v==null||v.isBlank())throw new BusinessException(key+"不能为空");return v.trim();}
    private Long longValue(Object value){if(value==null||String.valueOf(value).isBlank())return null;return value instanceof Number n?n.longValue():Long.valueOf(String.valueOf(value));}
    private int intValue(Object value,int def){if(value==null||String.valueOf(value).isBlank())return def;return value instanceof Number n?n.intValue():Integer.parseInt(String.valueOf(value).trim());}
    private String text(Object value){return value==null?null:String.valueOf(value);}
    private String username(){try{return SecurityUtils.getUsername();}catch(Exception e){return "system";}}
}
