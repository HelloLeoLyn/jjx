package com.jjx.engineering.printing.screen;

import com.jjx.common.exception.BusinessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.dao.DuplicateKeyException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import static com.jjx.engineering.printing.screen.ScreenCommands.*;

@Service
@RequiredArgsConstructor
public class ScreenService {

    private final ScreenRepository repo;
    @org.springframework.beans.factory.annotation.Autowired private ScreenPlatePatternService platePatterns;
    private final ObjectMapper json;
    @org.springframework.beans.factory.annotation.Autowired private com.jjx.engineering.printing.artwork.PrintStyleService styles;
    @org.springframework.beans.factory.annotation.Autowired private com.jjx.framework.common.RedisSequenceService numbers;
    @org.springframework.beans.factory.annotation.Autowired private ScreenWorkflowNotifications workflowNotifications;
    @org.springframework.beans.factory.annotation.Autowired private com.jjx.engineering.printing.artwork.PrintingResourceImpact resourceImpact;
    @org.springframework.beans.factory.annotation.Autowired private com.jjx.engineering.printing.film.FilmPlateService filmPlates;

    private void validateSelectedStyles(com.fasterxml.jackson.databind.JsonNode required) {
        if (!required.has("styles")) return;
        var selected=required.get("styles");
        require(selected.isArray() && !selected.isEmpty() && selected.size()<=100,"工序必须选择1至100个样式");
        var keys=new java.util.HashSet<String>();
        for (var style:selected) {
            boolean modern=style.has("styleId");
            String identity=modern?"styleId":"versionId";
            require(style.isObject() && style.path(identity).isIntegralNumber() && style.path(identity).asLong()>0
                && !(modern && style.has("versionId"))
                && style.path("styleNo").isTextual() && !style.path("styleNo").asText().isBlank(),"工序样式缺少版本或编号");
            style.fieldNames().forEachRemaining(k -> require(java.util.Set.of(identity,"styleNo","inkColor").contains(k),"未知工序样式字段："+k));
            require(keys.add(identity+":"+style.path(identity).asLong()+":"+style.path("styleNo").asText()),"工序样式重复");
            require(!style.has("inkColor") || (style.path("inkColor").isTextual() && style.path("inkColor").asText().length()<=100),"油墨色号最多100字");
        }
    }

    private com.fasterxml.jackson.databind.JsonNode sources(Map<String,Object> plate) {
        return readSources(Objects.toString(plate.get("sourcesJson"),null));
    }

    private com.fasterxml.jackson.databind.JsonNode readSources(String raw) {
        try { return raw==null ? json.createArrayNode() : json.readTree(raw); }
        catch (JsonProcessingException e) { throw new BusinessException(422,"网版来源格式异常"); }
    }

    private void requireVersionInPlate(Map<String,Object> plate,long versionId) {
        if (plate.get("versionId") instanceof Number n && n.longValue()==versionId) return;
        for (var source:sources(plate)) if (source.path("versionId").asLong()==versionId) return;
        throw new BusinessException(422,"网版未包含指定菲林版本");
    }

    private void lockSourceVersions(Map<String,Object> plate) {
        java.util.TreeSet<Long> ids=new java.util.TreeSet<>();
        for(var source:sources(plate)) if(source.path("versionId").asLong()>0) ids.add(source.path("versionId").asLong());
        for(long id:ids) repo.one("SELECT status FROM print_artwork_version WHERE version_id=? FOR UPDATE",id);
    }

    private boolean selectedStylesMatch(com.fasterxml.jackson.databind.JsonNode required,String raw) {
        var available=readSources(raw);
        if (available.isEmpty()) return !required.has("styles");
        if (!required.has("styles")) return false;
        var keys=new java.util.HashSet<String>();
        for (var source:available) for (var style:source.path("styles"))
            keys.add(source.path("versionId").asLong()+":"+style.path("styleNo").asText());
        for (var selected:required.path("styles")) if (!keys.contains(selected.path("versionId").asLong()+":"+selected.path("styleNo").asText())) return false;
        return true;
    }

    private void requireSelectedStyles(com.fasterxml.jackson.databind.JsonNode required,Map<String,Object> plate) {
        require(selectedStylesMatch(required,Objects.toString(plate.get("sourcesJson"),null)),"工序漏选样式，或所选样式不在该网版中");
        for (var source:sources(plate)) {
            var version=repo.one("SELECT status FROM print_artwork_version WHERE version_id=? FOR UPDATE",source.path("versionId").asLong());
            require("RELEASED".equals(version.get("status")),"网版来源版本已停用");
        }
    }

    /** 自动带出只填缺失项；工序显式填写的色号（含空串）始终保留。 */
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.MANDATORY)
    public String normalizeStyleRequirements(long plateId,String raw) {
        var required=validateRequirements(raw);
        var plate=repo.plate(plateId,false);
        requireSelectedStyles(required,plate);
        for (var selected:required.path("styles")) {
            if (selected.has("inkColor")) continue;
            for (var source:sources(plate)) if(source.path("versionId").asLong()==selected.path("versionId").asLong())
                for (var style:source.path("styles")) if(style.path("styleNo").equals(selected.path("styleNo")))
                    ((com.fasterxml.jackson.databind.node.ObjectNode)selected).put("inkColor",style.path("inkColor").asText());
        }
        return required.toString();
    }

    /** 调用方先通过requireUsablePlate持有框/版锁，跨生产与打样串行检查同一实物。 */
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void requireAvailableForUse(long plateId,Long executionId,Long sampleProcessId) {
        conflict(repo.exists("SELECT segment_id FROM print_use_segment WHERE open_plate_id=? AND (? IS NULL OR execution_id<>?) FOR UPDATE",plateId,executionId,executionId)
            || repo.exists("SELECT process_id FROM sales_sample_process WHERE actual_plate_id=? AND status=? AND (? IS NULL OR process_id<>?) FOR UPDATE",
                plateId,com.jjx.sales.enums.SampleProcessStatusEnum.IN_PROGRESS.getValue(),sampleProcessId,sampleProcessId),"该实体网版正在其他工单或打样工序使用");
    }

    /** 工程、齐套和生产共用要求口径；张力单位固定 N/cm，不接受自由单位换算。 */
    public com.fasterxml.jackson.databind.JsonNode validateRequirements(String raw) {
        try {
            var value = raw == null || raw.isBlank() ? json.createObjectNode() : json.readTree(raw);
            if (!value.isObject()) throw new BusinessException(422, "印刷要求必须是JSON对象");
            var allowed = java.util.Set.of("position", "meshMin", "meshMax", "tensionMin", "tensionMax", "styles");
            value.fieldNames().forEachRemaining(key -> {
                if (!allowed.contains(key)) throw new BusinessException(422, "未知印刷要求：" + key);
            });
            if (value.has("position") && (!value.path("position").isTextual()
                    || value.path("position").asText().isBlank() || value.path("position").asText().length() > 64))
                throw new BusinessException(422, "印刷位置必须为1至64字文本");
            for (String prefix : java.util.List.of("mesh", "tension")) {
                for (String suffix : java.util.List.of("Min", "Max")) {
                    var bound = value.get(prefix + suffix);
                    if (bound != null && (!bound.isNumber() || bound.decimalValue().signum() <= 0
                            || (prefix.equals("mesh") && !bound.isIntegralNumber())))
                        throw new BusinessException(422, "目数必须为正整数，张力必须为正数（N/cm）");
                }
                if (value.has(prefix + "Min") && value.has(prefix + "Max")
                        && value.get(prefix + "Min").decimalValue().compareTo(value.get(prefix + "Max").decimalValue()) > 0)
                    throw new BusinessException(422, "印刷要求下限不能大于上限");
            }
            validateSelectedStyles(value);
            return value;
        } catch (JsonProcessingException e) {
            throw new BusinessException(422, "印刷要求JSON格式无效");
        }
    }

    /** 齐套检查复用实际用版的工艺参数口径，可由同版本合格备用版满足。 */
    @Transactional(readOnly = true)
    public int countUsablePlate(long versionId) {
        return countUsablePlate(versionId, null);
    }

    @Transactional(readOnly = true)
    public int countUsablePlate(long versionId, String requirements) {
        return usablePlateCounter(List.of(versionId)).apply(versionId,requirements);
    }

    /** 仅存活于一次预检的候选快照；不缓存到后续操作，不替代实际用版锁校验。 */
    @Transactional(readOnly = true)
    public java.util.function.BiFunction<Long,String,Integer> usablePlateCounter(List<Long> versionIds) {
        return compareUsablePlates(versionIds,null,java.util.Set.of()).current();
    }

    public record UsablePlateComparison(java.util.function.BiFunction<Long,String,Integer> current,
                                        java.util.function.BiFunction<Long,String,Integer> excluding) {}

    @Transactional(readOnly=true)
    public UsablePlateComparison compareUsablePlates(List<Long> versionIds,Long excludedPlate,java.util.Set<Long> disabledVersions) {
        if(!versionIds.isEmpty())com.jjx.engineering.printing.LegacyPrintingRetirement.reject();
        var requested=versionIds.stream().filter(Objects::nonNull).filter(id->id>0).distinct().toList();
        var requestedSet=new java.util.HashSet<>(requested);
        var grouped=new java.util.HashMap<Long,java.util.List<Map<String,Object>>>();
        var remaining=new java.util.HashMap<Long,java.util.List<Map<String,Object>>>();
        var candidates=repo.usablePlateCandidates(requested);
        var covered=repo.releasedVersionsOfPlates(
                candidates.stream().map(row->((Number)row.get("plate_id")).longValue()).distinct().toList());
        for(var row:candidates) {
            var identities=new java.util.HashSet<Long>();
            identities.add(((Number)row.get("version_id")).longValue());
            identities.addAll(covered.getOrDefault(((Number)row.get("plate_id")).longValue(),java.util.List.of()));
            for(var source:readSources(Objects.toString(row.get("sources_json"),null))) identities.add(source.path("versionId").asLong());
            boolean keep=(excludedPlate==null || ((Number)row.get("plate_id")).longValue()!=excludedPlate) && java.util.Collections.disjoint(identities,disabledVersions);
            for(long id:identities) if(requestedSet.contains(id)) {
                grouped.computeIfAbsent(id,key->new java.util.ArrayList<>()).add(row);
                if(keep) remaining.computeIfAbsent(id,key->new java.util.ArrayList<>()).add(row);
            }
        }
        return new UsablePlateComparison((versionId,requirements)->countCandidates(validateRequirements(requirements),grouped.getOrDefault(versionId,List.of())),
            (versionId,requirements)->countCandidates(validateRequirements(requirements),remaining.getOrDefault(versionId,List.of())));
    }

    private int countCandidates(com.fasterxml.jackson.databind.JsonNode required,List<Map<String,Object>> candidates) {
        return (int) candidates.stream()
                .filter(row -> matchesRequirements(required, row.get("position"), row.get("mesh"), row.get("tension_n_cm")))
                .filter(row -> selectedStylesMatch(required,Objects.toString(row.get("sources_json"),null)))
                .count();
    }

    private boolean matchesRequirements(com.fasterxml.jackson.databind.JsonNode required,
                                        Object position, Object mesh, Object tension) {
        if (required.has("position") && !required.path("position").asText().equals(position)) return false;
        for (String prefix : List.of("mesh", "tension")) {
            Object value = prefix.equals("mesh") ? mesh : tension;
            if (value == null) return false;
            var actual = new java.math.BigDecimal(value.toString());
            if (required.has(prefix + "Min") && actual.compareTo(required.get(prefix + "Min").decimalValue()) < 0) return false;
            if (required.has(prefix + "Max") && actual.compareTo(required.get(prefix + "Max").decimalValue()) > 0) return false;
        }
        return true;
    }

    /** 调用方先持有图案版本锁，再按版本→框→版顺序锁定。 */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void requireUsablePlate(long versionId, long plateId, String requirements) {
        com.jjx.engineering.printing.LegacyPrintingRetirement.reject();
        var required = validateRequirements(requirements);
        var locked=lockPlateIdentity(versionId,plateId);
        var frame=locked.frame();var plate=locked.plate();
        requireSelectedStyles(required,plate);
        conflict(!PlateStatus.RELEASED.name().equals(plate.get("status")), "默认网版尚未放行或已经结束");
        conflict(!FrameStatus.READY.name().equals(frame.get("status")), "默认网版的网框不可用");
        var stretch = repo.one("select mesh,tension_n_cm,qualified,end_time from print_frame_stretch where stretch_id=? and frame_id=? for update",
                plate.get("stretchId"), plate.get("frameId"));
        conflict(!Boolean.TRUE.equals(stretch.get("qualified")) && !Integer.valueOf(1).equals(stretch.get("qualified")), "默认网版的绷网未合格");
        conflict(stretch.get("end_time") != null, "默认网版的绷网已结束");
        conflict(!matchesRequirements(required, plate.get("position"), stretch.get("mesh"), stretch.get("tension_n_cm")),
                "网版位置或工艺参数不符合要求");
    }

    /** 历史引用/幂等重放只锁身份，不把历史资源当前状态当成新领用条件。 */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void lockPlateReference(long versionId,long plateId) { com.jjx.engineering.printing.LegacyPrintingRetirement.reject(); lockPlateIdentity(versionId,plateId); }

    /** 新档案用版不伪造图案版本；仍采用框→版→绷网的既有锁序与参数判定。 */
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void requireUsableFilmPlate(long plateId,String binding,String requirements) {
        var required=validateRequirements(requirements);
        var snapshot=jsonValue(binding);
        filmPlates.lockAvailableCopies(snapshot);
        var identity=repo.plate(plateId,false);
        long frameId=((Number)identity.get("frameId")).longValue();
        var frame=repo.frame(frameId,true);var plate=repo.plate(plateId,true);
        require(Objects.equals(identity.get("frameId"),plate.get("frameId")),"网版身份已变化，请刷新");
        require(plate.get("versionId")==null && filmPlates.isFilmSource(Objects.toString(plate.get("sourcesJson"),null)),"所选网版未采用新档案样式模型");
        require(filmPlates.sourceStyleIds(Objects.toString(plate.get("sourcesJson"),null)).containsAll(filmPlates.styleIds(snapshot)),"网版未覆盖工序所需样式");
        conflict(!PlateStatus.RELEASED.name().equals(plate.get("status")) || plate.get("washedTime")!=null,"网版尚未放行或已经结束");
        conflict(!FrameStatus.READY.name().equals(frame.get("status")),"网框不可用");
        var stretch=repo.one("SELECT mesh,tension_n_cm,qualified,end_time FROM print_frame_stretch WHERE stretch_id=? AND frame_id=? FOR UPDATE",plate.get("stretchId"),frameId);
        conflict(!(Boolean.TRUE.equals(stretch.get("qualified")) || Integer.valueOf(1).equals(stretch.get("qualified"))) || stretch.get("end_time")!=null,"网版绷网未合格或已结束");
        conflict(!matchesRequirements(required,plate.get("position"),stretch.get("mesh"),stretch.get("tension_n_cm")),"网版位置或工艺参数不符合要求");
    }
    private com.fasterxml.jackson.databind.JsonNode jsonValue(String raw) {
        try {var value=json.readTree(raw);require(value!=null && value.isObject() && value.path("styles").isArray() && !value.path("styles").isEmpty(),"缺少菲林样式快照");return value;}
        catch(JsonProcessingException e){throw new BusinessException(422,"菲林快照格式异常");}
    }

    private record PlateIdentity(Map<String,Object> frame,Map<String,Object> plate) {}
    private PlateIdentity lockPlateIdentity(long versionId,long plateId) {
        var identity = repo.plate(plateId, false);
        requireVersionInPlate(identity,versionId);
        lockSourceVersions(identity);
        var frame = repo.frame(((Number) identity.get("frameId")).longValue(), true);
        var plate = repo.plate(plateId, true);
        requireVersionInPlate(plate,versionId);
        return new PlateIdentity(frame,plate);
    }

    enum PlateStatus {
        PENDING, FAILED, RELEASED, WASHED, SCRAPPED;

        boolean occupiesFrame() {
            return this == PENDING || this == FAILED || this == RELEASED;
        }
    }

    enum FrameStatus { READY, MAINTENANCE, SCRAPPED }

    void requirePlateCreation(FrameStatus frame, boolean occupied, boolean currentQualifiedStretch,
                              boolean publishedUsableVersion, boolean availableFilmOfVersion) {
        if (frame != FrameStatus.READY || occupied) {
            throw new BusinessException(409, "制版需要空闲且可用的网框");
        }
        if (!currentQualifiedStretch) {
            throw new BusinessException(409, "请选择该框当前合格的绷网记录");
        }
        if (!publishedUsableVersion || !availableFilmOfVersion) {
            throw new BusinessException(409, "请选择已发布可用版本及其可用实体底片");
        }
    }

    PlateStatus inspect(PlateStatus status, boolean passed) {
        if (status != PlateStatus.PENDING && status != PlateStatus.FAILED) {
            throw new BusinessException(409, "仅待检或检验失败的版面可检验");
        }
        return passed ? PlateStatus.RELEASED : PlateStatus.FAILED;
    }

    PlateStatus retire(PlateStatus status, PlateStatus terminal, boolean inUse) {
        if (terminal != PlateStatus.WASHED && terminal != PlateStatus.SCRAPPED) {
            throw new IllegalArgumentException("结束版面需要洗版或报废状态");
        }
        if (!status.occupiesFrame() || inUse) {
            throw new BusinessException(409, "仅占框且未在用的版面可洗版或报废");
        }
        return terminal;
    }
    @Transactional
    public Map<String,Object> execute(boolean frame, long target, String action, ScreenCommands cmd) {
        cmd.validate();
        String operator = SecurityUtils.getUsername();
        String type = frame ? "SCREEN_FRAME" : "SCREEN_PLATE";
        try {
            var payload=(com.fasterxml.jackson.databind.node.ObjectNode)json.valueToTree(cmd);
            if (cmd.sourcesJson()==null) payload.remove("sourcesJson");
            if (cmd.frameSeries()==null) payload.remove("frameSeries");
            if (cmd.layout()==null) payload.remove("layout");
            if (cmd.remark()==null) payload.remove("remark"); // 保持部署前命令的摘要与重放能力。
            if (cmd.impactToken()==null) payload.remove("impactToken");
            String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(
                    json.writeValueAsBytes(List.of(type,target,action,operator,payload))));
            repo.update("""
                insert into engineering_resource_maintenance(resource_type,resource_id,action_type,operator,request_id,request_hash)
                values (?,?,?,?,?,?) on duplicate key update maintenance_id=maintenance_id
                """,type,target,action,operator,cmd.requestId(),hash);
            var event = repo.one("select request_hash,result_snapshot from engineering_resource_maintenance where request_id=? for update",cmd.requestId());
            conflict(!hash.equals(event.get("request_hash")), "requestId 已用于其他命令");
            if (event.get("result_snapshot") != null) {
                return json.readValue(event.get("result_snapshot").toString(),new TypeReference<>() {});
            }
            var change = frame ? changeFrame(target,action,cmd,operator) : changePlate(target,action,cmd,operator);
            repo.update("""
                update engineering_resource_maintenance set resource_id=?,before_status=?,after_status=?,description=?,
                result_snapshot=? where request_id=?
                """,change.id(),change.before(),change.result().get("status"),change.description(),
                    json.writeValueAsString(change.result()),cmd.requestId());
            if(!frame && workflowNotifications!=null) workflowNotifications.after(action,change.id(),cmd.requestId(),change.description(),operator);
            return change.result();
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(409,"编号重复或网框已被占用");
        } catch (NoSuchAlgorithmException | JsonProcessingException ex) {
            throw new IllegalStateException("无法保存动作履历",ex);
        }
    }

    private record Change(long id,String before,String description,Map<String,Object> result) {}

    private static void conflict(boolean condition,String message) {
        if (condition) throw new BusinessException(409,message);
    }

    static final class RevisionConflict extends BusinessException {
        final int revision;

        RevisionConflict(int revision) {
            super(409, "资源已变化，请刷新");
            this.revision = revision;
        }
    }

    private static void checkRevision(ScreenCommands c, int revision) {
        if (c.expectedRevision() != revision) throw new RevisionConflict(revision);
    }

    private Change changeFrame(long id,String action,ScreenCommands c,String operator) {
        String before = null;
        String description = c.reason();
        Object beforeRemark = null;
        if (action.equals("create")) {
            checkRevision(c,0);
            required(c.frameNo(),50,"框号");
            repo.update("""
                insert into engineering_screen_frame(frame_no,frame_type,location,status,v2_registered,create_by)
                values (?,?,?,'READY',1,?)
                """,c.frameNo(),c.frameType(),c.location(),operator);
            if (c.frameSeries()!=null) {
                require(c.frameSeries().matches("[A-Za-z0-9_-]{1,64}"),"编码系列格式无效");
                repo.update("UPDATE engineering_screen_frame SET frame_series=? WHERE frame_id=LAST_INSERT_ID()",c.frameSeries());
            }
            id = repo.insertedId();
        } else {
            var row = repo.frame(id,true);
            before = row.get("status").toString();
            checkRevision(c,((Number)row.get("revision")).intValue());
            conflict(before.equals("SCRAPPED"),"网框已报废");
            String after = before;
            switch (action) {
                case "remark" -> {
                    beforeRemark = row.get("remark");
                    description = "修改网框备注（前后内容见动作快照）";
                    repo.update("update engineering_screen_frame set remark=? where frame_id=?", c.remark(), id);
                }
                case "edit" -> {
                    required(c.frameNo(),50,"框号");
                    repo.update("update engineering_screen_frame set frame_no=?,frame_type=?,location=? where frame_id=?",
                            c.frameNo(),c.frameType(),c.location(),id);
                }
                case "clean" -> required(c.reason(),500,"清洁记录");
                case "stretch" -> {
                    conflict(!before.equals("READY") || repo.occupied(id),"重绷需要可用空框");
                    require(c.mesh()!=null && c.mesh()>0 && c.tensionNcm()!=null && c.tensionNcm().signum()>0
                            && c.tensionNcm().scale()<=2 && c.tensionNcm().compareTo(new java.math.BigDecimal("1000000"))<0
                            && c.qualified()!=null,"请填写有效目数、张力及合格结论");
                    repo.update("update print_frame_stretch set end_time=now(3) where open_frame_id=?",id);
                    repo.update("""
                        insert into print_frame_stretch(frame_id,mesh,tension_n_cm,material,qualified,stretch_time,create_by,stretch_no)
                        values (?,?,?,?,?,now(3),?,?)
                        """,id,c.mesh(),c.tensionNcm(),c.material(),c.qualified(),operator,styles.next("BW",row.get("frameNo").toString()));
                }
                case "maintain", "resume", "scrap" -> {
                    required(c.reason(),500,"原因");
                    if (action.equals("resume")) {
                        conflict(!before.equals("MAINTENANCE"),"网框不在维护中");
                        after="READY";
                    } else {
                        conflict(repo.occupied(id),"请先结束占框版面");
                        if (action.equals("scrap")) {
                            after="SCRAPPED";
                            repo.update("update print_frame_stretch set end_time=now(3) where open_frame_id=?",id);
                        } else {
                            conflict(!before.equals("READY"),"网框已在维护中");
                            after="MAINTENANCE";
                        }
                    }
                }
                default -> throw new BusinessException(422,"未知网框动作");
            }
            repo.update("update engineering_screen_frame set status=?,revision=revision+1,update_by=? where frame_id=?",after,operator,id);
        }
        var result=repo.frame(id,true);
        if (action.equals("remark")) result.put("beforeRemark", beforeRemark);
        var stretch=repo.queryForList("select stretch_id from print_frame_stretch where open_frame_id=?",Long.class,id);
        var active=repo.queryForList("select plate_id from engineering_screen_plate where occupied_frame_id=?",Long.class,id);
        result.put("stretchId",stretch.isEmpty()?null:stretch.getFirst());
        result.put("plateId",active.isEmpty()?null:active.getFirst());
        return new Change(id,before,description,result);
    }

    private Change changePlate(long id,String action,ScreenCommands c,String operator) {
        if (action.equals("create")) return createPlate(c,operator);
        var identity=repo.plate(id,false);
        long frame=((Number)identity.get("frameId")).longValue();
        if(identity.get("versionId")!=null)com.jjx.engineering.printing.LegacyPrintingRetirement.reject();
        if(identity.get("versionId")!=null) repo.one("select version_id from print_artwork_version where version_id=? for update",identity.get("versionId"));
        repo.frame(frame,true);
        var plate=repo.plate(id,true);
        int revision=((Number)plate.get("revision")).intValue();
        checkRevision(c,revision);
        PlateStatus before=PlateStatus.valueOf(plate.get("status").toString());
        PlateStatus after;
        String description;
        Map<String,Object> preview=null;
        if (action.equals("release") || action.equals("fail")) { // case-gate-allow: 网版动作 release/fail，非质检结果
            required(c.inspection(),500,"检验记录");
            description=c.inspection();
            after=inspect(before,action.equals("release"));
            if (after==PlateStatus.RELEASED) {
                if (operator.equals(plate.get("createdBy"))) throw new BusinessException(403,"制版人不能放行本人制版");
                repo.update("update engineering_screen_plate set released_by=?,released_time=now(3) where plate_id=?",operator,id);
            }
        } else {
            require(action.equals("wash") || action.equals("scrap"),"未知网版动作");
            required(c.reason(),500,"结束原因");
            description=c.reason();
            boolean used=repo.exists("select segment_id from print_use_segment where open_plate_id=? for update",id);
            used = used || repo.exists("select process_id from sales_sample_process where actual_plate_id=? and status=? for update",
                    id,com.jjx.sales.enums.SampleProcessStatusEnum.IN_PROGRESS.getValue());
            after=retire(before,action.equals("wash")?PlateStatus.WASHED:PlateStatus.SCRAPPED,used);
            if(resourceImpact!=null) {
                preview=resourceImpact.plate(id);
                if(c.impactToken()!=null && !c.impactToken().equals(preview.get("impactToken"))) throw new BusinessException(409,"处置影响已变化，请重新预览");
            }
            repo.update("update engineering_screen_plate set end_reason=?,washed_time=if(?='wash',now(),null) where plate_id=?",description,action,id);
            repo.update("update engineering_screen_frame set revision=revision+1 where frame_id=?",frame);
        }
        repo.update("update engineering_screen_plate set status=?,revision=revision+1,update_by=? where plate_id=?",after.name(),operator,id);
        if(preview!=null) resourceImpact.after(preview,c.requestId(),plate.get("plateNo").toString());
        return new Change(id,before.name(),description,Map.of("plateId",id,"status",after.name(),"frameId",frame,"revision",revision+1));
    }

    private Change createPlate(ScreenCommands c,String operator) {
        require(c.frameId()!=null && c.stretchId()!=null,"缺少网框或绷网");
        boolean modern=filmPlates!=null && filmPlates.isFilmSource(c.sourcesJson());
        if(!modern)com.jjx.engineering.printing.LegacyPrintingRetirement.reject();
        var sources=c.sourcesJson()==null ? null : modern ? filmPlates.captureSources(c.sourcesJson()) : styles.captureSources(c.sourcesJson());
        Long filmId=modern ? null : sources==null ? c.filmId() : sources.get(0).path("filmId").asLong();
        require(modern || filmId!=null,"缺少实体菲林");
        java.util.List<Long> mounted=java.util.List.of();
        Long versionId=null;
        boolean film=modern;
        if(!modern) {
        // dev-20261201-022：实体片不带版本，制版按「片的覆盖图案集合」建版。
        java.util.List<Long> copyPatterns=repo.queryForList(
                "select artwork_id from print_film_copy_pattern where copy_id=? order by artwork_id",Long.class,filmId);
        require(!copyPatterns.isEmpty(),"该实体片没有记录覆盖图案，无法制版");
        mounted=(c.artworkIds()==null||c.artworkIds().isEmpty())
                ? copyPatterns : new java.util.ArrayList<>(new java.util.LinkedHashSet<>(c.artworkIds()));
        for(Long artworkId:mounted) require(copyPatterns.contains(artworkId),"所选图案不在该实体片的覆盖范围内");
        required(c.position(),100,"印刷位置");
        versionId=sources==null ? c.versionId() : sources.get(0).path("versionId").asLong();
        if(versionId==null) versionId=repo.queryForList(
                "select default_version_id from print_artwork where artwork_id=?",Long.class,mounted.getFirst())
                .stream().filter(java.util.Objects::nonNull).findFirst().orElse(null);
        require(versionId!=null,"所选图案没有默认版本，请先维护版本");
        var version=repo.one("select status from print_artwork_version where version_id=? for update",versionId);
        require("RELEASED".equals(version.get("status")),"制版需要已发布的图案版本");
        require(sources!=null || !styles.hasStyles(versionId),"该版本已定义样式，请明确制版来源和所选样式");
        film=repo.exists("select film_id from print_film_copy where film_id=? and status IN ('AVAILABLE','REMAINING') for update",filmId);
        }
        if(modern) required(c.position(),100,"印刷位置");
        var frame=repo.frame(c.frameId(),true);
        String plateNo=c.plateNo();
        if(plateNo!=null && !plateNo.isBlank()) require(plateNo.length()<=80,"版号最多80字");
        checkRevision(c,((Number)frame.get("revision")).intValue());
        boolean stretch=repo.exists("select stretch_id from print_frame_stretch where open_frame_id=? and stretch_id=? and qualified=1 for update",c.frameId(),c.stretchId());
        requirePlateCreation(FrameStatus.valueOf(frame.get("status").toString()),repo.occupied(c.frameId()),stretch,true,film);
        if(plateNo==null || plateNo.isBlank())
            plateNo=numbers.generateBusinessNumberByTypeWithPrefix("print_plate",frame.get("frameNo")+"-","yyMMdd'-'",2);
        long id=repo.createPlate(c.frameId(),plateNo,versionId,filmId,c.stretchId(),c.position(),operator,sources==null?null:sources.toString(),c.layout());
        if (!modern && platePatterns!=null) platePatterns.register(id,mounted);
        repo.update("update engineering_screen_frame set revision=revision+1 where frame_id=?",c.frameId());
        return new Change(id,null,c.reason(),Map.of("plateId",id,"status","PENDING","frameId",c.frameId(),"revision",0,
                "artworkIds",mounted));
    }
}
