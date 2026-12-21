package com.jjx.sales.confirmation;

import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.jjx.common.exception.BusinessException;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.util.*;
import static com.jjx.sales.confirmation.OrderConfirmation.*;
import com.jjx.sales.confirmation.OrderConfirmation.Record;

/** 确认子流程唯一后端规则；014提供能力，015—018再接主业务入口。 */
@Service
@RequiredArgsConstructor
@Transactional(isolation=Isolation.READ_COMMITTED,rollbackFor=Exception.class)
public class OrderConfirmationService {
    private final OrderConfirmationQuery query;
    private final OrderConfirmationRepository repository;
    private final OrderConfirmationImageService images;
    private final ConfirmationFingerprint fingerprints;
    private final ObjectMapper json;
    /** 002：确认结论更新时失效同明细未完成的工程任务，订单审核通过时由订单服务另行派发。 */
    private final com.jjx.engineering.workitem.EngineeringWorkItemDispatcher workItems;

    public Map<String,Object> history(long orderId,long itemId,int page,int size) {
        Basis basis=assessStored(orderId,itemId).basis();
        OrderConfirmationImageService.SourceView source=images.resolveLine(item(orderId,itemId));
        int safeSize=Math.max(1,Math.min(100,size)),safePage=Math.max(1,Math.min(100000,page));
        var records=query.history(basis.customerId(),basis.productId(),safeSize+1,(safePage-1)*safeSize);
        var decoded=records.stream().limit(safeSize).map(this::decode).toList();
        var snapshots=query.receiptSnapshots(decoded.stream().map(r->r.basis().orderId()).distinct().toList());
        var versions=query.versions(decoded.stream().map(r->r.basis().specVersionId()).toList());
        var results=decoded.stream().map(record->{
            var version=versions.get(record.basis().specVersionId());
            Map<String,Object> entry=new LinkedHashMap<>();
            entry.put("record",record);
            entry.put("imageValid",historyReusable(record,source,snapshots.get(record.basis().orderId())));
            entry.put("specVersionNo",version==null?null:version.get("versionNo"));
            entry.put("specVersionStatus",version==null?null:version.get("status"));
            return entry;
        }).toList();
        return Map.of("records",results,"hasMore",records.size()>safeSize,"pageNum",safePage,"pageSize",safeSize);
    }

    public Assessment assess(long orderId,long itemId,Declaration declaration) {
        var order=query.order(orderId);require(order!=null,"订单不存在");
        var item=query.items(orderId).stream().filter(i->number(i.get("itemId"))==itemId).findFirst().orElseThrow(()->new BusinessException("订单明细归属不符"));
        long product=number(item.get("productId")), customer=number(order.get("customerId"));
        // dev-20261216-020：确认来源改为作业规范草稿/可发送确认图，不再要求订单明细绑定已发布版本或先定版。
        OrderConfirmationImageService.SourceView source=images.resolveLine(item);
        Long spec=source.versionId();
        String version=declaration==null?"":text(declaration.customerVersion(),100);
        String changes=declaration==null?"":text(declaration.changeDescription(),1000);
        var reasons=new ArrayList<String>();
        // dev-20261214-005：客户版本自 2026-12-13（dev-20261213-015）起暂不启用，销售端已无申报入口，
        // 不再作为未决原因；工程变化仍由工程指纹（规范行状态 + 内容）判定。
        var specs=spec==null?List.<Map<String,Object>>of():query.spec(spec);
        boolean draft="DRAFT".equals(source.status());
        JsonNode engineering;
        if(spec==null) {
            reasons.add("该产品尚未制定作业规范，缺少确认图");
            engineering=fingerprints.engineering(item,specs);
        } else if(draft) {
            JsonNode draftSpec=null;
            for(var row:specs) if("SPEC_JSON".equals(row.get("resourceType"))) {
                draftSpec=fingerprints.parse(Objects.toString(row.get("snapshot"),""));break;
            }
            if(draftSpec==null) {
                reasons.add("缺少作业规范草稿内容，不能自动判断");
                engineering=fingerprints.engineering(item,specs);
            } else engineering=fingerprints.draftEngineering(item,draftSpec);
        } else {
            if(specs.stream().noneMatch(s->"DOCSET_JSON".equals(s.get("resourceType")))) reasons.add("缺少完整工程快照，不能自动判断");
            engineering=fingerprints.engineering(item,specs);
        }
        var basis=new Basis(orderId,itemId,customer,product,spec,fingerprints.hash(engineering),engineering,version,changes);
        if(!reasons.isEmpty()) return new Assessment(basis,Suggestion.MANUAL_REVIEW,List.of(),reasons);
        var histories=query.history(customer,product);
        var candidates=new ArrayList<Record>();
        for(var raw:histories) {
            Record old=decode(raw);
            if(old.basis().orderId()==orderId) continue; // 本单不能当作自己的历史依据。
            if(sameEngineering(basis,old.basis())) candidates.add(old);
        }
        var snapshots=candidates.isEmpty()?Map.<Long,String>of():query.receiptSnapshots(
                candidates.stream().map(r->r.basis().orderId()).distinct().toList());
        var reusable=new ArrayList<Long>();
        boolean invalidImage=false;
        for(var old:candidates) {
            if(historyReusable(old,source,snapshots.get(old.basis().orderId()))) reusable.add(old.id());
            else invalidImage=true;
        }
        if(!changes.isBlank()) return new Assessment(basis,Suggestion.ENGINEERING_CHANGED,List.of(),List.of("本单已申报工程变化"));
        if(!reusable.isEmpty()) return new Assessment(basis,Suggestion.REUSABLE,reusable,List.of());
        return new Assessment(basis,histories.isEmpty()?Suggestion.FIRST_CONFIRMATION:Suggestion.ENGINEERING_CHANGED,List.of(),
                List.of(invalidImage?"历史确认图已失效":"没有相同工程指纹的有效确认基准"));
    }
    /** 单明细按已存草稿申报重新评估；016 完成任务前复核工程基准，不信任前端快照。 */
    public Assessment assessItem(long orderId,long itemId) {
        return assess(orderId,itemId,declaration(item(orderId,itemId)));
    }
    public Record decide(long orderId,long itemId,Decision command) {
        StpUtil.checkPermission("sales:order:approve");
        require(command!=null && command.conclusion()!=null,"请选择确认结论");
        var item=item(orderId,itemId);
        repository.lock(orderId,itemId);
        var latest=latest(orderId,itemId);expected(latest,command.expectedRecordId());
        // 草稿申报是唯一依据；请求里的客户版本不参与判断，直接调接口不能补写申报。
        Assessment assessment=assess(orderId,itemId,declaration(item));
        require(assessment.suggestion()!=Suggestion.MANUAL_REVIEW,"确认关键字段不完整，不能记录正式结论");
        String reason=text(command.reason(),1000);
        JsonNode image=null;Stage stage=Stage.DECIDED;
        if(command.conclusion()==Conclusion.REUSE_HISTORY) {
            require(command.historyId()!=null,"请选择历史基准");
            var history=decode(query.record(command.historyId()));
            require(history!=null && history.stage()==Stage.CUSTOMER_CONFIRMED
                    && history.basis().orderId()!=orderId && sameEngineering(assessment.basis(),history.basis())
                    && assessment.basis().changeDescription().isBlank(),
                    "历史基准不适用，不能沿用");
            var source=images.resolveLine(item);
            var snapshot=query.receiptSnapshots(List.of(history.basis().orderId())).get(history.basis().orderId());
            require(historyReusable(history,source,snapshot),"历史确认图已失效");
            if(imageValid(history.image(),null)) {
                repository.lockAttachment(history.image().path("attachmentId").asLong());
                image=history.image().deepCopy();
            }
            stage=Stage.IMAGE_READY;
        } else {
            require(command.historyId()==null,"非沿用结论不能指定历史基准");
            if(command.conclusion()==Conclusion.NO_CONFIRMATION) require(!reason.isBlank(),"无需确认必须填写原因并另行批准");
        }
        Record created=append(new Record(0,assessment.basis(),command.conclusion(),stage,command.historyId(),image,reason,user(),null,null));
        workItems.onDecision(created);
        return created;
    }
    public Record approveWaiver(long orderId,long itemId,long expectedId,String reason) {
        StpUtil.checkPermission("sales:order:confirmation:waive");
        repository.lock(orderId,itemId);Record old=current(orderId,itemId,expectedId);
        require(old.conclusion()==Conclusion.NO_CONFIRMATION && old.approver()==null,"仅未批准的无需确认结论可批准");
        require(!text(reason,1000).isBlank(),"批准无需确认必须填写依据");
        return append(new Record(0,old.basis(),old.conclusion(),Stage.IMAGE_READY,null,null,old.reason(),user(),user(),reason.trim()));
    }
    /** 兼容旧流程：显式上传的独立订单确认图仍须精确归属订单明细；新口径订单确认图取作业规范 ENG_CFM 源图。 */
    @Transactional(propagation=Propagation.MANDATORY)
    public Record confirmOrderImage(long orderId,long itemId,long expectedId,long attachmentId) {
        repository.lock(orderId,itemId);Record old=current(orderId,itemId,expectedId);
        require(old.conclusion()==Conclusion.NEW_DRAWING && old.stage()==Stage.DECIDED,"当前明细不处于待出图状态");
        repository.lockAttachment(attachmentId);
        var file=query.attachment(attachmentId);
        require(file!=null,"订单确认图不存在");
        var image=json.createObjectNode().put("kind","ORDER_CONFIRMATION").put("orderItemId",itemId)
                .put("attachmentId",attachmentId).put("sha256",Objects.toString(file.get("sha256"),""))
                .put("version",Objects.toString(file.get("version"),""));
        require(imageValid(image,itemId),"确认图须为本订单明细所属的有效图片，且具有SHA-256");
        return append(new Record(0,old.basis(),old.conclusion(),Stage.IMAGE_READY,null,image,old.reason(),user(),null,null));
    }
    /** 018客户回签事务调用；本卡不开放HTTP捷径，不代替主订单客户确认流程。 */
    @Transactional(propagation=Propagation.MANDATORY)
    public Record customerConfirmed(long orderId,long itemId,long expectedId,String evidence) {
        repository.lock(orderId,itemId);Record old=current(orderId,itemId,expectedId);
        require(ready(old,images.resolveLine(item(orderId,itemId))),"确认资料尚未齐套");
        require(!text(evidence,1000).isBlank(),"必须提供客户确认依据");
        return append(new Record(0,old.basis(),old.conclusion(),Stage.CUSTOMER_CONFIRMED,old.historyId(),old.image(),
                evidence.trim(),user(),old.approver(),old.approvalReason()));
    }
    public Summary summary(long orderId) {
        var lines=new ArrayList<Line>();
        require(query.order(orderId)!=null,"订单不存在");
        for(var item:query.items(orderId)) {
            long itemId=number(item.get("itemId"));Record record=latest(orderId,itemId);
            Assessment assessment=assess(orderId,itemId,declaration(item));
            Flow flow=assessment.suggestion()==Suggestion.MANUAL_REVIEW?Flow.UNDECIDED
                    :flow(record,assessment.basis(),images.resolveLine(item));
            lines.add(new Line(itemId,Objects.toString(item.get("productCode"),""),
                    Objects.toString(item.get("productName"),""),assessment,record,flow));
        }
        Flow flow=Flow.UNDECIDED;
        if(!lines.isEmpty()) {
            if(lines.stream().allMatch(l->l.flow()==Flow.CUSTOMER_CONFIRMED)) flow=Flow.CUSTOMER_CONFIRMED;
            else if(lines.stream().allMatch(l->l.flow()==Flow.READY || l.flow()==Flow.CUSTOMER_CONFIRMED)) flow=Flow.READY;
            else if(lines.stream().anyMatch(l->l.flow()==Flow.UNDECIDED)) flow=Flow.UNDECIDED;
            else if(lines.stream().anyMatch(l->l.flow()==Flow.WAITING_APPROVAL)) flow=Flow.WAITING_APPROVAL;
            else flow=Flow.WAITING_DRAWING;
        }
        return new Summary(orderId,flow,lines);
    }
    /** 提交审核前的逐明细建议与阻断项；与正式审核共用同一判断，不信任前端。 */
    public SubmitCheck submitCheck(long orderId) {
        require(query.order(orderId)!=null,"订单不存在");
        var rows=new ArrayList<SubmitLine>();var blockers=new ArrayList<String>();
        for(var item:query.items(orderId)) {
            long itemId=number(item.get("itemId"));
            Assessment assessment=assess(orderId,itemId,declaration(item));
            boolean blocked=assessment.suggestion()==Suggestion.MANUAL_REVIEW;
            String code=Objects.toString(item.get("productCode"),""),name=Objects.toString(item.get("productName"),"");
            if(blocked) blockers.add(label(code,name,itemId)+"："+String.join("；",assessment.reasons()));
            rows.add(new SubmitLine(itemId,code,name,assessment.suggestion(),assessment.reasons(),blocked));
        }
        return new SubmitCheck(blockers.isEmpty(),blockers,rows);
    }
    /** 提交审核门禁：缺有效规范或完整工程快照时直接拒绝（客户版本暂不启用，dev-20261214-005）。 */
    public void requireSubmittable(long orderId) {
        var check=submitCheck(orderId);
        require(check.canSubmit(),"确认关键字段不完整，不能提交审核："+String.join("；",check.blockers()));
    }
    /** 审核通过门禁：每条明细都要有对当前工程基准有效的结论；待出图不阻止商务审核，待特批阻止。 */
    public void requireAuditReady(long orderId) {
        var summary=summary(orderId);var blockers=new ArrayList<String>();
        for(var line:summary.lines()) {
            if(line.flow()==Flow.UNDECIDED) blockers.add(label(line.productCode(),line.productName(),line.itemId())+"尚无有效确认结论");
            else if(line.flow()==Flow.WAITING_APPROVAL) blockers.add(label(line.productCode(),line.productName(),line.itemId())+"的无需确认结论尚未批准");
        }
        require(blockers.isEmpty(),"完成确认结论后才能审核通过："+String.join("；",blockers));
    }
    /** 017生成确认书前在订单事务中复核，禁止靠前端READY标志绕过。 */
    @Transactional(propagation=Propagation.MANDATORY)
    public Summary requireReady(long orderId) {
        var items=query.items(orderId);require(!items.isEmpty(),"订单无明细");
        repository.lock(orderId,number(items.getFirst().get("itemId")));
        var summary=summary(orderId);
        require(summary.flow()==Flow.READY || summary.flow()==Flow.CUSTOMER_CONFIRMED,"订单确认资料尚未齐套");return summary;
    }
    private Flow flow(Record record,Basis basis,OrderConfirmationImageService.SourceView source) {
        if(record==null || !sameEngineering(basis,record.basis()) || !Objects.equals(basis.specVersionId(),record.basis().specVersionId())) return Flow.UNDECIDED;
        if(record.conclusion()==Conclusion.NO_CONFIRMATION && record.approver()==null) return Flow.WAITING_APPROVAL;
        if(!ready(record,source)) return Flow.WAITING_DRAWING;
        return record.stage()==Stage.CUSTOMER_CONFIRMED?Flow.CUSTOMER_CONFIRMED:Flow.READY;
    }
    private boolean ready(Record record,OrderConfirmationImageService.SourceView source) {
        if(record==null) return false;
        if(record.conclusion()==Conclusion.NO_CONFIRMATION)
            return record.stage()!=Stage.DECIDED && record.approver()!=null;
        boolean sourceImage=source!=null && source.files()!=null && !source.files().isEmpty();
        if(record.conclusion()==Conclusion.REUSE_HISTORY)
            return record.stage()!=Stage.DECIDED && (sourceImage || imageValid(record.image(),null));
        if(record.conclusion()==Conclusion.NEW_DRAWING)
            return sourceImage || (record.stage()!=Stage.DECIDED && imageValid(record.image(),record.basis().itemId()));
        return false;
    }
    /** 历史基准是否可沿用：源 ENG_CFM 为订单确认图口径；有源确认图时校验版本与已回签快照，无源图时兼容历史独立订单确认图。 */
    private boolean historyReusable(Record history,OrderConfirmationImageService.SourceView source,String receiptSnapshot) {
        if(source==null || source.versionId()==null
                || !Objects.equals(history.basis().specVersionId(),source.versionId())) return false;
        if(source.files()!=null && !source.files().isEmpty()) {
            JsonNode signed=signedItem(receiptSnapshot,history.basis().itemId());
            if(signed==null || !Objects.equals(numberOrNull(signed.path("versionId")),source.versionId())) return false;
            return sameSignedImages(signed.path("confirmationImages"),source.files());
        }
        return imageValid(history.image(),null);
    }
    private JsonNode signedItem(String receiptSnapshot,long itemId) {
        if(receiptSnapshot==null || receiptSnapshot.isBlank()) return null;
        try {
            JsonNode rows=json.readTree(receiptSnapshot);
            if(!rows.isArray()) return null;
            for(JsonNode row:rows) if(row.path("itemId").asLong()==itemId) return row;
            return null;
        } catch(com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("客户回签确认图快照损坏",e);
        }
    }
    private boolean sameSignedImages(JsonNode images,List<OrderConfirmationImageService.FileView> sourceFiles) {
        if(images==null || !images.isArray()) return false;
        var signed=new HashSet<String>();
        for(JsonNode image:images)
            signed.add(numberOrNull(image.path("attachmentId"))+":"+image.path("sha256").asText("").toLowerCase());
        var current=new HashSet<String>();
        for(var file:sourceFiles)
            current.add(file.attachmentId()+":"+Objects.toString(file.sha256(),"").toLowerCase());
        return !signed.isEmpty() && signed.equals(current);
    }
    private Long numberOrNull(JsonNode value) {
        if(value==null || value.isNull()) return null;
        if(value.isNumber()) return value.asLong();
        if(value.isTextual() && !value.asText().isBlank()) {
            try { return Long.parseLong(value.asText().trim()); } catch(NumberFormatException ignored) { return null; }
        }
        return null;
    }
    private Record current(long order,long item,long id) {
        Record old=latest(order,item);expected(old,id);require(old!=null,"尚无确认结论");
        // 以草稿申报复核，申报为空时结论失效。
        var now=assess(order,item,declaration(item(order,item)));
        require(now.suggestion()!=Suggestion.MANUAL_REVIEW && sameEngineering(now.basis(),old.basis())
                && Objects.equals(now.basis().specVersionId(),old.basis().specVersionId()),"工程基准已变化，请重新确认");return old;
    }
    /** 工程基准比对：客户版本已暂不启用（dev-20261214-005），只比工程指纹与归属。 */
    private boolean sameEngineering(Basis a,Basis b) {
        return a.customerId()==b.customerId() && a.productId()==b.productId()
                && a.fingerprint().equals(b.fingerprint());
    }
    private boolean imageValid(JsonNode image,Long itemId) {
        if(image==null || !"ORDER_CONFIRMATION".equals(image.path("kind").asText())) return false;
        var file=query.attachment(image.path("attachmentId").asLong());if(file==null)return false;
        Object deleted=file.get("deleted");
        return (Boolean.FALSE.equals(deleted) || deleted instanceof Number n && n.intValue()==0)
                && "BOUND".equals(file.get("uploadState")) && Objects.toString(file.get("fileType"),"").startsWith("image/")
                && image.path("sha256").asText().matches("[a-fA-F0-9]{64}")
                && image.path("sha256").asText().equals(file.get("sha256"))
                && image.path("version").asText().equals(Objects.toString(file.get("version"),""))
                && "order_confirmation_item".equals(file.get("bizType"))
                && number(file.get("bizId"))==image.path("orderItemId").asLong()
                && (itemId==null || image.path("orderItemId").asLong()==itemId);
    }
    private Record append(Record record) {
        try { long id=repository.append(record,json.writeValueAsString(record));return decode(Map.of("id",id,"recordJson",json.writeValueAsString(record))); }
        catch(com.fasterxml.jackson.core.JsonProcessingException e) { throw new IllegalStateException(e); }
    }
    private Record latest(long order,long item) { return decode(query.latest(order,item)); }
    private Assessment assessStored(long orderId,long itemId) { return assess(orderId,itemId,declaration(item(orderId,itemId))); }
    private Map<String,Object> item(long orderId,long itemId) {
        return query.items(orderId).stream().filter(i->number(i.get("itemId"))==itemId).findFirst()
                .orElseThrow(()->new BusinessException("订单明细归属不符"));
    }
    private Declaration declaration(Map<String,Object> item) {
        return new Declaration(Objects.toString(item.get("customerVersion"),""),
                Objects.toString(item.get("changeDescription"),""));
    }
    private String label(String code,String name,long itemId) {
        String product=code==null || code.isBlank()?Objects.toString(name,"")
                :code+(name==null || name.isBlank()?"":" "+name);
        return (product.isBlank()?"明细"+itemId:product)+"（明细"+itemId+"）";
    }
    private Record decode(Map<String,Object> row) {
        if(row==null)return null;
        try { Record r=json.readValue(row.get("recordJson").toString(),Record.class);
            return new Record(number(row.get("id")),r.basis(),r.conclusion(),r.stage(),r.historyId(),r.image(),r.reason(),r.operator(),r.approver(),r.approvalReason(),r.operatedAt()); }
        catch(com.fasterxml.jackson.core.JsonProcessingException e) { throw new IllegalStateException("确认历史记录损坏",e); }
    }
    private void expected(Record record,Long expected) {
        if(expected==null || expected!=(record==null?0:record.id())) throw new BusinessException(409,"确认结论已变化，请刷新后重试");
    }
    private String user() { String name=SecurityUtils.getUsername();require(name!=null && !name.isBlank(),"无法确认操作人");return name; }
    private String text(String text,int max) { String value=text==null?"":text.trim();require(value.length()<=max,"确认文本超长");return value; }
    private long number(Object value) { return value instanceof Number n?n.longValue():0; }
    private void require(boolean ok,String message) { if(!ok)throw new BusinessException(message); }
}
