package com.jjx.sales.sampleengineering;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.enums.EngineeringResourceEnums.DieStatus;
import com.jjx.engineering.query.EngineeringDieModelQuery;
import com.jjx.engineering.repository.EngineeringDieUsageRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** Sampling references reuse the die aggregate lock, status enum and product/model association read model. */
@Service
@RequiredArgsConstructor
public class SampleDieBindingService {
    private final EngineeringDieUsageRepository dies;
    private final EngineeringDieModelQuery dieQuery;
    private final ObjectMapper json;
    public JsonNode parse(String value) {
        if (value == null || value.isBlank()) return json.nullNode();
        try { var node=json.readTree(value); if (!node.isObject()) throw new IllegalArgumentException(); return node; }
        catch (Exception ex) { throw new BusinessException("刀模关联格式无效"); }
    }
    public String plan(String requested, String previous, Long productId) {
        var next=parse(requested); var old=parse(previous);
        if (next.equals(old)) return previous; // Read unchanged historical references without consulting today's archive.
        return capture(requested, productId);
    }
    public String capture(String value, Long productId) {
        var requested=parse(value);
        if (requested.isNull()) return null;
        if ("NONE".equals(requested.path("mode").asText())) return "{\"mode\":\"NONE\"}";
        if (!"DIE".equals(requested.path("mode").asText()) || requested.path("dieId").asLong()<=0)
            throw new BusinessException("请选择刀模档案，或明确选择无刀模");
        long id=requested.path("dieId").asLong(); var die=dies.lockDie(id);
        if (die.status()!=DieStatus.AVAILABLE) throw new BusinessException("刀模【"+die.dieNo()+"】未启用或不可用");
        if (productId==null || dieQuery.byProduct(productId).stream().noneMatch(row -> row.get("resourceId") instanceof Number n && n.longValue()==id))
            throw new BusinessException("刀模【"+die.dieNo()+"】未关联该产品或机种，不能用于本次打样");
        ObjectNode ref=json.createObjectNode(); ref.put("mode","DIE"); ref.put("dieId",id); ref.put("dieNo",die.dieNo());
        ref.put("dieName",die.name()); ref.put("version",die.version()); ref.put("location",die.location()); return ref.toString();
    }
    public String execution(String planned, String requested, Long productId, String existing, String operator) {
        if (existing!=null && !existing.isBlank()) {
            if (requested!=null) {
                try { var actual=json.readTree(existing).path("actualDie"); var next=parse(requested);
                    if (!actual.path("mode").equals(next.path("mode")) || !actual.path("dieId").equals(next.path("dieId")))
                        throw new BusinessException("实际刀模已冻结，不能改写");
                } catch (BusinessException ex) { throw ex; } catch (Exception ex) { throw new BusinessException("历史刀模执行快照无法读取"); }
            }
            return existing;
        }
        if (planned==null && requested==null) return null; // Legacy/manual processes are not inferred to require a die.
        if (requested==null) throw new BusinessException("请确认本次实际使用刀模或明确无刀模");
        String actual=capture(requested,productId);
        if (actual==null) throw new BusinessException("请确认实际刀模");
        ObjectNode fact=json.createObjectNode(); fact.put("kind","DIE"); fact.set("plannedDie",parse(planned)); fact.set("actualDie",parse(actual));
        fact.put("operator",operator); fact.put("executedAt",java.time.LocalDateTime.now().toString()); return fact.toString();
    }
}
