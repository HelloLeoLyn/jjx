package com.jjx.engineering.printing.ink;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jjx.common.exception.BusinessException;
import com.jjx.framework.common.RedisSequenceService;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
@RequiredArgsConstructor
public class InkBatchService {
    private final InkBatchRepository repository;
    private final InkBatchQuery query;
    private final ObjectMapper json;
    private final RedisSequenceService sequences;
    private final InkLedgerService ledger;
    /** dev-20261216-008：调配保存自动扣原料（WH-RAW / INK / 克）；同一事务内生成原料出库单并走出库确认。 */
    private final InkRawStockService rawStock;
    /** dev-20261216-023：撤销/报废时释放该批次未领用的 PLANNED 分配；直连需求仓库避免与 InkDemandService 循环依赖。 */
    @Autowired
    private InkDemandRepository demandRepository;

    public static String color(String value) {return value==null?"":value.trim().toUpperCase(Locale.ROOT);}

    @Transactional(rollbackFor=Exception.class)
    public ObjectNode create(InkBatchCommands.Save input) {
        ObjectNode value=normalize(input,json.createObjectNode(),true);
        var place=repository.requireLocation(value,true);
        value.put("tankNo",place.code());value.put("locationId",place.id());
        try {
            // 同位置同序号只允许一个可用批次；整格（空序号）与按序号占用的批次互斥。
            if(InkBatchStatus.AVAILABLE.name().equals(value.path("status").asText()))
                requireSlotAvailable(value,null);
            value.put("batchNo",nextBatchNo());
            audit(value,null,input.reason());
            String actor=SecurityUtils.getUsername();
            long id=repository.create(value,actor);
            // 008：先按配方扣原料（同事务内生成原料出库单并走出库确认），失败整单回滚；随后才写调配入库账本。
            rawStock.deduct(id,value.path("batchNo").asText(),value.path("materials"));
            ledger.writeInbound(id,value.path("colorNo").asText(),value.path("totalGrams").decimalValue(),actor,"调配入库");
            return query.detail(id);
        } catch(DuplicateKeyException error) {
            if(isSlotDuplicate(error)) throw new BusinessException("该油墨位置该小格号已有可用批次，请先报废、撤销或用完后再新建");
            throw new BusinessException("调配单号生成冲突，请重试");
        } catch(ConcurrencyFailureException error) {
            throw new BusinessException("该油墨位置正在被其他操作占用，请稍后重试");
        }
    }

    /** 调配单号沿用业务编号序列：INK- + yyMM + '-' + 4 位月流水；存量按最大号+1 兜底，创建后只读。 */
    String nextBatchNo() {
        String prefix="INK-"+LocalDate.now().format(DateTimeFormatter.ofPattern("yyMM"))+"-";
        long floor=query.nextBatchSequenceFloor(prefix);
        return sequences.generateBusinessNumberByType("INK_BATCH","INK-","yyMM'-'",4,floor);
    }

    @Transactional(rollbackFor=Exception.class)
    public ObjectNode update(long id,InkBatchCommands.Save input) {
        if(input==null) throw new BusinessException("调配内容不能为空");
        var before=repository.lock(id);
        // 011：重复报废幂等——已报废再提交报废直接返回当前记录，不重复写 WRITE_OFF。
        if(before.status()==InkBatchStatus.VOID&&input.status()==InkBatchStatus.VOID) {releaseDemandAllocations(id);return query.detail(id);}
        if(before.status()==InkBatchStatus.VOID) throw new BusinessException("已报废调配记录不能修改，请另建新调配记录");
        if(before.status()==InkBatchStatus.CANCELLED) throw new BusinessException("已撤销调配记录不能修改，请另建新调配记录");
        // 011：撤销必须走专用入口，需要红冲原料出库/油墨入库并置 CANCELLED，不能从编辑入口直改状态。
        if(input.status()==InkBatchStatus.CANCELLED) throw new BusinessException("撤销调配请使用撤销调配入口");
        if(input.expectedRevision()==null||input.expectedRevision()!=before.revision()) throw new BusinessException(409,"调配记录已变化，请刷新后重试");
        if(input.reason()==null||input.reason().isBlank()) throw new BusinessException("请填写修改原因");
        ObjectNode value=normalize(input,before.content(),false);
        // 008：已扣原料的调配单只允许改非配方信息；原料行/数量必须按行比对，不能只看字段是否传入。
        if(rawStock.hasDeducted(before.id())&&!sameMaterials(before.content().path("materials"),value.path("materials")))
            throw new BusinessException("该调配单已扣减原料库存，不能修改原料明细/配方；如需调整请先撤销或报废后新建调配单，或通过库存红冲处理");
        var place=repository.requireLocation(value,InkBatchStatus.AVAILABLE.name().equals(value.path("status").asText()));
        value.put("tankNo",place.code());value.put("locationId",place.id());
        value.put("batchNo",before.content().path("batchNo").asText());
        if(!value.path("tankNo").asText().equals(before.content().path("tankNo").asText())
            || before.content().hasNonNull("locationId") && before.content().path("locationId").asLong()!=place.id())
            throw new BusinessException("换位请通过油墨库存位置页移库，保留原批次");
        String previousColor=before.content().path("colorNo").asText(),nextColor=value.path("colorNo").asText();
        BigDecimal previousTotal=before.content().path("totalGrams").decimalValue(),nextTotal=value.path("totalGrams").decimalValue();
        if(InkBatchStatus.VOID.name().equals(value.path("status").asText())&&!previousColor.equals(nextColor))
            throw new BusinessException("作废时不能修改色号");
        try {
            // 历史批次改回可用时，同样要保证同位置/同序号没有其他可用批次。
            if(InkBatchStatus.AVAILABLE.name().equals(value.path("status").asText()))
                requireSlotAvailable(value,before.id());
            audit(value,before.content(),input.reason());
            String actor=SecurityUtils.getUsername();
            repository.update(before,value,actor);
            // 007：剩余量只由账本驱动——作废写 WRITE_OFF 清零；配方/色号纠错走红冲+新入库。
            if(InkBatchStatus.VOID.name().equals(value.path("status").asText())) {
                ledger.writeOff(id,actor,input.reason());
                // dev-20261216-023：报废释放该批次未领用的 PLANNED 分配（同一事务、幂等，只改 PLANNED）。
                releaseDemandAllocations(id);
            } else if(previousTotal.compareTo(nextTotal)!=0||!previousColor.equals(nextColor))
                ledger.correctInbound(id,nextColor,nextTotal,input.reason(),actor);
            return query.detail(id);
        } catch(DuplicateKeyException error) {
            if(isSlotDuplicate(error)) throw new BusinessException("该油墨位置该小格号已有可用批次，请先报废、撤销或用完后再新建");
            throw new BusinessException("保存调配记录时与已有数据冲突，请刷新后重试");
        } catch(ConcurrencyFailureException error) {
            throw new BusinessException("该油墨位置正在被其他操作占用，请稍后重试");
        }
    }

    /**
     * 撤销调配：只在未领用、未实际投料且原料出库可红冲时可用；与报废 VOID 互斥、重复调用幂等。
     * 同一事务：红冲油墨入库（REVERSE，原 IN 保留）→ 批次置 CANCELLED 并记录原因 → 红冲原料出库（退回原批次/库位）。
     * 任一步失败整单回滚；原料出库单与原流水保留，不物理删除。
     */
    @Transactional(rollbackFor=Exception.class)
    public ObjectNode cancel(long id,InkBatchCommands.Cancel input) {
        var before=repository.lock(id);
        if(before.status()==InkBatchStatus.CANCELLED) {releaseDemandAllocations(id);return query.detail(id);}
        if(input==null||input.reason()==null||input.reason().isBlank()||input.reason().trim().length()>300)
            throw new BusinessException("请填写撤销原因且不能超过300字");
        String reason=input.reason().trim();
        if(before.status()==InkBatchStatus.VOID) throw new BusinessException("已报废的调配单不能撤销，只能保留报废记录");
        if(before.status()!=InkBatchStatus.AVAILABLE) throw new BusinessException("只有未领用的可用调配单才能撤销，已用完请报废");
        if(query.hasUsage(id)) throw new BusinessException("该调配单已有领用记录，不能撤销调配，只能报废");
        if(query.hasConsumptionLedger(id)) throw new BusinessException("该调配单已有领用或报废流水，不能撤销调配，只能报废");
        rawStock.requireReversible(id);
        // 油墨侧：红冲当前有效 IN，账本重算归零（原 IN 保留）。
        ledger.reverseActiveInbound(id,reason);
        ObjectNode next=before.content().deepCopy();
        next.put("status",InkBatchStatus.CANCELLED.name());
        next.put("remainingGrams",BigDecimal.ZERO);
        audit(next,before.content(),reason);
        repository.cancel(before,next,SecurityUtils.getUsername());
        // 需求侧：释放该批次未领用的 PLANNED 分配（同一事务、幂等，只改 PLANNED）。
        releaseDemandAllocations(id);
        // 库存侧：红冲原料出库并退回原批次/库位；失败由外层事务整体回滚。
        rawStock.reverse(id,reason);
        return query.detail(id);
    }

    /** 调配单撤销/报废时释放该批次未领用的 PLANNED 需求分配；同一事务、幂等，不碰 POSTED。 */
    private void releaseDemandAllocations(long batchId) {
        if(demandRepository!=null) demandRepository.releasePlanned(batchId);
    }

    /** 新建调配的表单归一（测试入口），等价于 create 模式。 */
    ObjectNode normalize(InkBatchCommands.Save input) {
        return normalize(input,json.createObjectNode(),true);
    }

    private ObjectNode normalize(InkBatchCommands.Save input,JsonNode previous,boolean creating) {
        if(input==null) throw new BusinessException("调配内容不能为空");
        ObjectNode value=json.createObjectNode();
        boolean hasLocationId=input.locationId()!=null;
        if(hasLocationId && input.locationId()<=0) throw new BusinessException("油墨位置无效");
        value.put("tankNo",text(input.tankNo(),64,"油墨位置",!hasLocationId));
        if(hasLocationId) value.put("locationId",input.locationId());
        Integer slotNo=input.slotNo();
        if(slotNo!=null) {
            if(slotNo<1||slotNo>99) throw new BusinessException("小格号须为1-99的整数");
            value.put("slotNo",slotNo);
        }
        value.put("colorNo",color(text(input.colorNo(),100,"色号",true)));
        value.put("colorSample",text(input.colorSample(),500,"色样",false));
        // 色样拆两栏：colorSample 只存屏幕色值/图片地址；说明单独存，自动带出色值时不会冲掉说明。
        value.put("colorSampleNote",text(input.colorSampleNote(),500,"色样说明",false));
        value.put("machineType",text(input.machineType(),100,"机种",false));
        // 114A：机种即产品；存 product_id，机种文本留作打印快照。
        if(input.productId()!=null) {
            if(input.productId()<=0) throw new BusinessException("产品无效");
            String productName=query.productName(input.productId());
            if(productName==null) throw new BusinessException("产品不存在或已删除");
            value.put("productId",input.productId());
            // 007：机种为空时用产品机种号 machine_model 兜底，不再把产品名称写进机种。
            if(value.path("machineType").asText().isBlank()) {
                String machineModel=query.machineModel(input.productId());
                value.put("machineType",machineModel==null?"":machineModel);
            }
        }
        // 115A：来源三类；工单/规范必须带来源单号，手工可空。
        InkBatchCommands.SourceType sourceType=input.sourceType();
        if(sourceType==null&&(input.sourceId()!=null||(input.sourceNo()!=null&&!input.sourceNo().isBlank())))
            sourceType=InkBatchCommands.SourceType.MANUAL;
        if(sourceType!=null) {
            value.put("sourceType",sourceType.name());
            if(input.sourceId()!=null) {
                if(input.sourceId()<=0) throw new BusinessException("来源单据ID无效");
                value.put("sourceId",input.sourceId());
            }
            String sourceNo=text(input.sourceNo(),64,"来源单号",sourceType!=InkBatchCommands.SourceType.MANUAL);
            if(!sourceNo.isBlank()) value.put("sourceNo",sourceNo);
            String sourceProcess=text(input.sourceProcess(),200,"印刷步骤",false);
            if(!sourceProcess.isBlank()) value.put("sourceProcess",sourceProcess);
        }
        value.put("solvent",text(input.solvent(),300,"溶剂",false));
        value.put("worker",text(input.worker(),100,"调墨员",true));
        if(input.mixedDate()==null) throw new BusinessException("请填写调墨日期");
        value.put("mixedDate",input.mixedDate().toString());
        // dev-20261213-023：用途与计划调墨量只写 content_json（不新增列、不迁移）；老数据缺省为空。
        value.put("purpose",text(input.purpose(),30,"用途",false));
        BigDecimal planned=input.plannedGrams();
        if(planned!=null) {
            if(planned.signum()<0||planned.scale()>3||planned.setScale(3).precision()>15)
                throw new BusinessException("计划调墨量须为非负克数，最多12位整数和3位小数");
            value.put("plannedGrams",planned.setScale(3));
        }
        // 007：剩余量改为账本派生值，保存命令不再直接改数（盘点/领用/作废各自写流水）。
        BigDecimal current=creating?BigDecimal.ZERO:previous.path("remainingGrams").decimalValue();
        InkBatchStatus requested=input.status()==null?InkBatchStatus.AVAILABLE:input.status();
        InkBatchStatus status;
        if(creating) {
            if(requested==InkBatchStatus.VOID||requested==InkBatchStatus.CANCELLED) throw new BusinessException("新建调配不能直接报废或撤销");
            // 新建即入库；可用结存由 IN 流水回写。
            status=InkBatchStatus.AVAILABLE;
        } else {
            if(requested==InkBatchStatus.CANCELLED) throw new BusinessException("撤销调配请使用撤销调配入口");
            if(requested==InkBatchStatus.EXHAUSTED&&current.signum()!=0)
                throw new BusinessException("剩余量不为0，不能直接改为用完；请到油墨库存页盘点核减或作废");
            status=requested==InkBatchStatus.AVAILABLE&&current.signum()==0?InkBatchStatus.EXHAUSTED:requested;
        }
        value.put("remainingGrams",current);value.put("status",status.name());
        if(input.materials()==null||input.materials().isEmpty()||input.materials().size()>100) throw new BusinessException("配方须有1至100条原料");
        Set<Long> ids=new HashSet<>();
        for(var row:input.materials()) {if(row==null) throw new BusinessException("原料不能为空");if(row.materialId()!=null) ids.add(row.materialId());}
        Map<Long,String> names=new HashMap<>();
        for(var material:previous.path("materials")) if(material.hasNonNull("materialId")) names.put(material.path("materialId").asLong(),material.path("name").asText());
        ids.removeAll(names.keySet());
        names.putAll(query.materialNames(ids));
        for(var row:input.materials()) {
            if(row.weight()==null||row.weight().signum()<=0||row.weight().scale()>3||row.weight().setScale(3).precision()>15) throw new BusinessException("原料重量须大于0，单位克，最多12位整数和3位小数");
        }
        var materials=value.putArray("materials");
        for(int i=0;i<input.materials().size();i++) {
            var row=input.materials().get(i);
            String name=row.materialId()==null?text(row.name(),200,"原料名称",true):names.get(row.materialId());
            if(name==null) throw new BusinessException("原料物料不存在或已停用，请重新选择");
            var item=materials.addObject();if(row.materialId()!=null)item.put("materialId",row.materialId());
            item.put("name",name);item.put("weight",row.weight());
        }
        InkBatchRecipe.enrich(value,materials);
        // 新建调配的剩余量快照=入库总重；建批先落0，IN 流水写入后由账本重算回写。
        if(creating) value.put("remainingGrams",value.path("totalGrams").decimalValue());
        return value;
    }

    /** 整格（空序号）独占整个位置；按序号占用时不允许同序号重复，也不允许与整格批次共存。 */
    private void requireSlotAvailable(ObjectNode value,Long excludeBatchId) {
        String tankNo=value.path("tankNo").asText();
        Integer slotNo=slotOf(value);
        if(slotNo==null) {
            if(repository.hasAvailableBatch(tankNo,excludeBatchId))
                throw new BusinessException("该油墨位置已有可用批次，整格占用前请先清空小格号批次或作废旧批次");
        } else {
            if(repository.hasAvailableWholeCell(tankNo,excludeBatchId))
                throw new BusinessException("该油墨位置已被整格批次占用，不能再用小格号放置");
            if(repository.hasAvailableSlot(tankNo,slotNo,excludeBatchId))
                throw new BusinessException("该油墨位置该小格号已有可用批次，请先报废、撤销或用完后再新建");
        }
    }

    private static Integer slotOf(JsonNode value) {
        return value.hasNonNull("slotNo")?value.path("slotNo").asInt():null;
    }

    /** 唯一索引冲突是否来自活动位置+序号索引；用于把并发冲突转成业务提示。 */
    private static boolean isSlotDuplicate(Throwable error) {
        for(Throwable current=error;current!=null;current=current.getCause())
            if(current.getMessage()!=null && current.getMessage().contains("uk_ink_active_location_slot")) return true;
        return false;
    }

    private String text(String raw,int max,String name,boolean required) {
        String value=raw==null?"":raw.trim();
        if((required&&value.isEmpty())||value.length()>max) throw new BusinessException(name+"必填且不能超过"+max+"字");
        return value;
    }

    private void audit(ObjectNode next,ObjectNode old,String reason) {
        var history=next.putArray("history");
        if(old!=null&&old.path("history").isArray()) history.addAll((com.fasterxml.jackson.databind.node.ArrayNode)old.path("history"));
        if(history.size()>=500) throw new BusinessException("调配记录修改历史已达上限，请新建调配记录");
        var entry=history.addObject();entry.put("by",SecurityUtils.getUsername());entry.put("at",LocalDateTime.now().toString());entry.put("reason",text(reason,300,"修改原因",false));
        if(old!=null) {var previous=old.deepCopy();previous.remove("history");entry.set("before",previous);}
        var after=next.deepCopy();after.remove("history");entry.set("after",after);
    }

    /** 008：按物料行与克数逐行对比配方；名称仅在没有 materialId 的历史行参与比较。 */
    private static boolean sameMaterials(JsonNode before,JsonNode after) {
        if(!before.isArray()||!after.isArray()) return before.isMissingNode()&&after.isMissingNode();
        if(before.size()!=after.size()) return false;
        for(int i=0;i<before.size();i++) {
            JsonNode a=before.get(i),b=after.get(i);
            Long aid=a.hasNonNull("materialId")?a.path("materialId").asLong():null;
            Long bid=b.hasNonNull("materialId")?b.path("materialId").asLong():null;
            if(!Objects.equals(aid,bid)) return false;
            if(aid==null&&!Objects.equals(a.path("name").asText(""),b.path("name").asText(""))) return false;
            if(a.path("weight").decimalValue().compareTo(b.path("weight").decimalValue())!=0) return false;
        }
        return true;
    }

    /** dev-20261203-016：规范只保留印刷行色号，保存不再接受或继承罐快照。历史版本读取不走此入口。 */
    public void reconcileSpec(JsonNode old,ObjectNode next) {
        next.remove("inkBatches");
    }

    /** 022 旧选罐实现保留但停用；不得从规范保存入口调用。 */
    @Deprecated
    private void reconcileLegacySpecBatches(JsonNode old,ObjectNode next) {
        if(!next.hasNonNull("inkBatches")) {if(old.has("inkBatches"))next.set("inkBatches",old.get("inkBatches").deepCopy());else next.remove("inkBatches");return;}
        JsonNode requested=next.get("inkBatches");
        if(!requested.isArray()||requested.size()>100) throw new BusinessException("规范调配记录须为不超过100罐的清单");
        Map<Long,JsonNode> saved=new HashMap<>();
        for(var row:old.path("inkBatches")) saved.put(row.path("batchId").asLong(),row);
        var result=json.createArrayNode();Set<Long> seen=new HashSet<>();
        for(var row:requested) {
            if(!row.path("batchId").isIntegralNumber()||!row.path("batchId").canConvertToLong()) throw new BusinessException("规范调配罐ID必须为整数");
            long id=row.path("batchId").asLong();
            if(id<=0||!seen.add(id)) throw new BusinessException("规范调配罐ID无效或重复");
        }
        var fresh=new TreeMap<Long,InkBatchRepository.Batch>();
        var newIds=new TreeSet<>(seen);newIds.removeAll(saved.keySet());
        if(!newIds.isEmpty()&&!Boolean.TRUE.equals(SecurityUtils.hasPermission("ink:view"))) throw new BusinessException(403,"无权选取油墨调配记录");
        for(long id:newIds) fresh.put(id,repository.lock(id));
        for(var row:requested) {
            long id=row.path("batchId").asLong();
            if(saved.containsKey(id)) {result.add(saved.get(id).deepCopy());continue;}
            var batch=fresh.get(id);
            if(batch.status()!=InkBatchStatus.AVAILABLE||batch.content().path("remainingGrams").decimalValue().signum()<=0) throw new BusinessException("所选油墨罐已报废、撤销或用完，请重新选择");
            var snapshot=batch.content().deepCopy();snapshot.remove("history");snapshot.put("batchId",id);snapshot.put("revision",batch.revision());
            result.add(snapshot);
        }
        next.set("inkBatches",result);
    }
}
