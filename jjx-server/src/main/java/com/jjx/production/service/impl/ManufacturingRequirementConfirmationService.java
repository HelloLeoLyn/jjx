package com.jjx.production.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.production.domain.dto.RequirementConfirmRequest;
import com.jjx.production.domain.dto.RequirementPreviewRequest;
import com.jjx.production.domain.model.ManufacturingRequirementState.*;
import com.jjx.production.domain.vo.*;
import com.jjx.production.enums.ManufacturingRequirementEnums.*;
import com.jjx.production.mapper.ManufacturingRequirementRepository;
import com.jjx.production.mapper.ManufacturingSupplySnapshotMapper;
import com.jjx.production.service.ManufacturingRequirementService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.*;

/** 幂等确认与回读。仅迁移齐全时可用；只改预留，不写库存余额/流水。 */
@Service
@RequiredArgsConstructor
public class ManufacturingRequirementConfirmationService {
    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();
    private final ManufacturingRequirementRepository repository;
    private final ManufacturingSupplySnapshotMapper sources;
    private final ManufacturingRequirementService requirements;
    private final ManufacturingRequirementAllocationService allocations;

    public record Detail(Request request, RequirementSummaryVO summary, List<Allocation> allocations, List<Execution> executions, List<RequirementSupplyVO> currentSources) {}
    public void requireInstalled() {
        if (repository.installedTables()!=3) throw new BusinessException("需求确认存储尚未安装，请先完成已批准迁移");
    }
    public static String json(Object value) {
        try { return JSON.writeValueAsString(value); }
        catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw new IllegalStateException("需求快照序列化失败",e); }
    }
    public static <T> T read(String value, Class<T> type) {
        try { return JSON.readValue(value,type); }
        catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw new BusinessException("需求快照损坏，不能推测历史需求"); }
    }
    public static String digest(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    public static String previewToken(RequirementSummaryVO summary) {
        var tree=JSON.valueToTree(summary);
        ((com.fasterxml.jackson.databind.node.ObjectNode)tree).remove(List.of("generatedAt","previewToken"));
        // 仓库/库位名称只是展示字段，不属于需求或供给口径；同一事务内 MyBatis 一级缓存会复用已补名的供给对象，
        // 不剔除会导致同一份试算前后两次指纹不同，确认被误判为“需求或供给已变化”。
        stripDisplayNames(tree);
        return digest(normalize(tree).toString());
    }
    private static void stripDisplayNames(com.fasterxml.jackson.databind.JsonNode node) {
        if(node.isObject()) {
            ((com.fasterxml.jackson.databind.node.ObjectNode)node).remove(List.of("warehouseName","locationName"));
            node.forEach(ManufacturingRequirementConfirmationService::stripDisplayNames);
        } else if(node.isArray()) {
            node.forEach(ManufacturingRequirementConfirmationService::stripDisplayNames);
        }
    }
    private static com.fasterxml.jackson.databind.JsonNode normalize(com.fasterxml.jackson.databind.JsonNode node) {
        if(node.isNumber())return new com.fasterxml.jackson.databind.node.TextNode(node.decimalValue().stripTrailingZeros().toPlainString());
        if(node.isObject()) {
            var result=JSON.createObjectNode();var names=new TreeSet<String>();node.fieldNames().forEachRemaining(names::add);
            for(String name:names)result.set(name,normalize(node.get(name)));return result;
        }
        if(node.isArray()) { var result=JSON.createArrayNode();node.forEach(item->result.add(normalize(item)));return result; }
        return node;
    }
    static RequirementPreviewRequest input(RequirementConfirmRequest request) {
        RequirementPreviewRequest result=new RequirementPreviewRequest();
        result.setProductId(request.getProductId()); result.setBomId(request.getBomId());
        result.setQuantity(request.getQuantity()==null?null:request.getQuantity().stripTrailingZeros());
        result.setDemandDate(request.getDemandDate()); result.setWarehouseId(request.getWarehouseId());
        result.setFinishedConsume(request.getFinishedConsume());
        result.setSemiConsume(request.getSemiConsume());
        result.setSourceType(request.getSourceType());
        result.setSourceId(request.getSourceId());
        result.setSourceItemId(request.getSourceItemId());
        result.setSourceKey(request.getSourceKey());
        return result;
    }
    public static String actor() {
        String actor=com.jjx.system.utils.SecurityUtils.getUsername();
        if(actor==null||actor.isBlank())throw new BusinessException("缺少当前操作人，不能修改需求/预留记录");
        return actor;
    }

    @Transactional(rollbackFor=Exception.class,isolation=Isolation.READ_COMMITTED)
    public Detail confirm(RequirementConfirmRequest request) {
        requireInstalled();
        if (request==null || request.getIdempotencyKey()==null || !request.getIdempotencyKey().matches("[A-Za-z0-9_-]{8,80}")
                || request.getPreviewToken()==null || !request.getPreviewToken().matches("[a-f0-9]{64}"))
            throw new BusinessException("请提供有效的幂等键与最新试算凭证");
        var input=input(request);
        // 日期必须来自已显示的试算，禁止跨午夜重放时擅自改为新日期。
        if (input.getDemandDate()==null) throw new BusinessException("请重新试算并提交实际需求日期");
        String body=json(input);
        String hash=digest(body+"|"+request.getPreviewToken());
        Request header=new Request();
        header.setRequestNo("MR"+UUID.randomUUID().toString().replace("-",""));
        header.setIdempotencyKey(digest(request.getIdempotencyKey())); header.setRequestHash(hash);
        header.setPreviewHash(request.getPreviewToken()); header.setProductId(input.getProductId());header.setBomId(input.getBomId());
        header.setDemandQty(input.getQuantity());header.setDemandDate(input.getDemandDate());header.setWarehouseId(input.getWarehouseId());
        header.setStatus(RequirementStatus.CONFIRMED);header.setInputSnapshot(body);header.setResultSnapshot("{}");header.setCreateBy(actor());
        repository.insertRequest(header);
        Request locked=repository.lockByKey(digest(request.getIdempotencyKey()));
        if (locked==null || !hash.equals(locked.getRequestHash())) throw new BusinessException("同一幂等键的确认内容不同，请勿重复提交不同需求");
        if (!"{}".equals(locked.getResultSnapshot())) return detail(locked.getId());
        var first=requirements.preview(input);
        // 统一库存身份锁序，再按来源类型/来源ID锁源行，随后在READ COMMITTED下重读。
        var all=allSources(first);
        for (Long id:all.stream().map(RequirementSupplyVO::getInventoryItemId).filter(Objects::nonNull).distinct().sorted().toList()) sources.lockInventory(id);
        for (var source:all.stream().filter(s->s.getType()==SupplyType.PURCHASE).sorted(Comparator.comparing(RequirementSupplyVO::getSourceOrderId).thenComparing(RequirementSupplyVO::getSourceId)).toList()) {
            sources.lockPurchaseOrder(source.getSourceOrderId());sources.lockPurchaseItem(source.getSourceId());
        }
        for (Long id:all.stream().filter(s->s.getType()==SupplyType.PRODUCTION).map(RequirementSupplyVO::getSourceId).distinct().sorted().toList()) sources.lockProductionOrder(id);
        allocations.lockStocks(all);
        var current=requirements.preview(input);
        if (!request.getPreviewToken().equals(current.getPreviewToken())) throw new BusinessException("需求或供给已变化，请重新试算后确认");
        boolean reserve = request.getReserve() == null || request.getReserve();
        if (reserve) allocations.reserve(locked,current);
        current.setReadOnly(false);current.setStockWritten(reserve);
        current.setNote(reserve
                ? "已确认并预留供给；未改变库存结存，未生成出入库流水或执行单据。"
                : "方案已保存，未预占库存；未改变库存结存、预留、流水或单据。");
        locked.setBomId(current.getBomId());locked.setResultSnapshot(json(current));locked.setUpdateBy(actor());
        repository.updateRequest(locked);
        return detail(locked.getId());
    }
    static List<RequirementSupplyVO> allSources(RequirementSummaryVO summary) {
        List<RequirementSupplyVO> result=new ArrayList<>();
        if(summary.getProductRequirement()!=null) result.addAll(summary.getProductRequirement().getSupplies());
        summary.getSemiCoverage().forEach(s->result.addAll(s.getSupplies()==null?List.of():s.getSupplies()));
        summary.getLines().forEach(l->result.addAll(l.getSupplies()));return result;
    }
    @Transactional(rollbackFor=Exception.class,isolation=Isolation.READ_COMMITTED)
    public Detail revalidate(Long id) {
        requireInstalled();var header=repository.lockRequest(id);
        if(header==null)throw new BusinessException("需求确认单不存在");
        if(header.getStatus()!=RequirementStatus.CONFIRMED)return detail(id);
        var snapshot=read(header.getResultSnapshot(),RequirementSummaryVO.class);
        String invalid=allocations.invalidReason(header,snapshot,sources);
        if(invalid!=null)allocations.release(header,RequirementStatus.INVALIDATED,invalid);
        return detail(id);
    }
    @Transactional(readOnly=true) public Detail detail(Long id) {
        requireInstalled();Request header=repository.request(id);
        if(header==null)throw new BusinessException("需求确认单不存在");
        var snapshot=read(header.getResultSnapshot(),RequirementSummaryVO.class);
        var rows=repository.allocations(id);var documents=repository.executions(id);
        var current=new LinkedHashMap<String,RequirementSupplyVO>();
        for(var source:allSources(snapshot))current.put(source.getType()+":"+source.getSourceId(),source);
        var stockIds=rows.stream().filter(a->a.getSupplyType()==SupplyType.STOCK).map(Allocation::getSourceId).distinct().toList();
        if(!stockIds.isEmpty())for(var source:sources.selectRequirementStocks(stockIds)) {
            source.setType(SupplyType.STOCK);source.setSourceNo(source.getBatchNo());
            source.setAvailableQty(source.getOnHand().subtract(source.getReserved()));
            current.put(SupplyType.STOCK+":"+source.getSourceId(),source);
        }
        for(var row:rows) {
            var source=current.computeIfAbsent(row.getSupplyType()+":"+row.getSourceId(),key->{var value=new RequirementSupplyVO();value.setType(row.getSupplyType());value.setSourceId(row.getSourceId());return value;});
            source.setUnit(row.getUnit());
            if(source.getWarehouseId()==null)source.setWarehouseId(row.getWarehouseId());
            for(var document:documents)if(document.getDocumentType().name().equals(row.getSupplyType().name())&&Objects.equals(document.getDocumentId(),row.getSourceOrderId()))source.setSourceNo(document.getDocumentNo());
        }
        var currentSources=new ArrayList<>(current.values());fillSupplyNames(currentSources,sources);
        return new Detail(header,snapshot,rows,documents,currentSources);
    }
    /** 展示名称独立于供给数量口径：跨聚合只做批量IN与内存组装。 */
    static void fillSupplyNames(List<RequirementSupplyVO> rows,ManufacturingSupplySnapshotMapper mapper) {
        var warehouses=new HashMap<Long,String>();var locations=new HashMap<Long,String>();
        var warehouseIds=rows.stream().map(RequirementSupplyVO::getWarehouseId).filter(Objects::nonNull).distinct().toList();
        var locationIds=rows.stream().map(RequirementSupplyVO::getLocationId).filter(Objects::nonNull).distinct().toList();
        if(!warehouseIds.isEmpty())mapper.selectRequirementWarehouses(warehouseIds).forEach(w->warehouses.put(w.getWarehouseId(),w.getWarehouseName()));
        if(!locationIds.isEmpty())mapper.selectRequirementLocations(locationIds).forEach(l->locations.put(l.getLocationId(),l.getLocationName()));
        for(var row:rows){row.setWarehouseName(warehouses.get(row.getWarehouseId()));row.setLocationName(locations.get(row.getLocationId()));}
    }
    @Transactional(readOnly=true) public List<Request> recent() {
        requireInstalled();
        return repository.recent().stream()
                .filter(r -> r.getInputSnapshot() == null || !r.getInputSnapshot().contains("\"sourceKey\""))
                .toList();
    }
    @Transactional(rollbackFor=Exception.class) public Detail cancel(Long id,String reason) {
        requireInstalled();var header=repository.lockRequest(id);
        if(header==null)throw new BusinessException("需求确认单不存在");
        if(reason==null||reason.isBlank()||reason.length()>500)throw new BusinessException("请填写500字以内的取消原因");
        if(header.getStatus()==RequirementStatus.CANCELLED)return detail(id);
        allocations.release(header,RequirementStatus.CANCELLED,reason);return detail(id);
    }
}
