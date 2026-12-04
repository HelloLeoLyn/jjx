package com.jjx.engineering.service;

import com.jjx.common.exception.BusinessException;
import org.apache.poi.ss.usermodel.*;
import org.springframework.stereotype.Component;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.*;
import java.util.regex.*;

/** 存放登记表纯解析与并查集规划：预演/接口/离线命令使用同一实现，无数据库写入。 */
@Component
public class DieRegisterPlanner {
    public record Row(int line, String model, String detail, Integer quantity, LocalDate date,
                      String location, String remark, String breakdown) {}
    public record Issue(int line, String machineModel, String reason) {}
    public record Group(List<String> models, Row main, String detail, boolean placeholder) {}
    public record Plan(int total, int uniqueModels, List<Group> groups, List<Issue> errors,
                       List<Issue> warnings, List<Issue> skipped) {
        public int relations() { return groups.stream().mapToInt(g -> g.models().size()).sum(); }
        public Map<String,Object> summary() {
            Map<String,Object> out = new LinkedHashMap<>();
            out.put("total",total); out.put("uniqueModels",uniqueModels); out.put("groups",groups.size());
            out.put("relations",relations()); out.put("failed",errors.size()); out.put("errors",errors);
            out.put("warnings",warnings); out.put("skipped",skipped); return out;
        }
    }
    private static final Pattern TARGET = Pattern.compile("[A-Z][A-Z0-9]*-[A-Z0-9]+(?:/[A-Z0-9]+)*");
    public Plan read(InputStream input) throws Exception {
        try (Workbook book = WorkbookFactory.create(input)) {
            Sheet sheet=book.getSheetAt(0); DataFormatter f=new DataFormatter(Locale.ROOT);
            org.apache.poi.ss.usermodel.Row header=sheet.getRow(0);
            String[] names={"客户","刀模祥情","数量","入库日期","A-Fc","备注","刀模明细"};
            for(int i=0;i<names.length;i++) if(header==null || !names[i].equals(value(header.getCell(i),f)))
                throw new BusinessException("存放登记表表头不匹配，第"+(i+1)+"列应为"+names[i]);
            List<Row> rows=new ArrayList<>(); List<Issue> cellErrors=new ArrayList<>();
            for(int i=1;i<=sheet.getLastRowNum();i++) {
                var r=sheet.getRow(i); if(r==null) { rows.add(new Row(i+1,null,null,null,null,null,null,null)); continue; }
                String model=value(r.getCell(0),f); Integer qty=null; LocalDate date=null;
                try {
                    String q=value(r.getCell(2),f);
                    if(q!=null) { qty=new java.math.BigDecimal(q.replace(",","")).intValueExact(); if(qty<0) throw new IllegalArgumentException("数量为负数"); }
                    Cell c=r.getCell(3); String d=value(c,f);
                    if(d!=null) {
                        if(c.getCellType()==CellType.NUMERIC && DateUtil.isCellDateFormatted(c)) date=c.getLocalDateTimeCellValue().toLocalDate();
                        else date=LocalDate.parse(d.replace('/', '-').replace('.', '-').replaceAll("[ T].*$",""));
                    }
                } catch(Exception e) { if(model!=null) cellErrors.add(new Issue(i+1,normalize(model),"数量/日期无法解析："+e.getMessage())); }
                rows.add(new Row(i+1,model,rawValue(r.getCell(1),f),qty,date,rawValue(r.getCell(4),f),rawValue(r.getCell(5),f),rawValue(r.getCell(6),f)));
            }
            return plan(rows,cellErrors);
        }
    }
    private String rawValue(Cell cell,DataFormatter f) { if(cell==null)return null;String s=f.formatCellValue(cell);return s.isBlank()?null:s; }
    private String value(Cell cell,DataFormatter f) { if(cell==null)return null;String s=f.formatCellValue(cell).trim();return s.isEmpty()?null:s; }
    public static String normalize(String s) { return s==null?null:s.trim().toUpperCase(Locale.ROOT); }
    public Plan plan(List<Row> input) { return plan(input,List.of()); }
    private Plan plan(List<Row> input,List<Issue> initialErrors) {
        List<Issue> errors=new ArrayList<>(initialErrors),warnings=new ArrayList<>(),skipped=new ArrayList<>();
        LinkedHashMap<String,Row> rows=new LinkedHashMap<>();
        for(Row r:input) {
            String model=normalize(r.model());
            if(model==null||model.isBlank()) { skipped.add(new Issue(r.line(),"","机种号为空，跳过"));continue; }
            Row normalized=new Row(r.line(),model,r.detail(),r.quantity(),r.date(),r.location(),r.remark(),r.breakdown());
            Row previous=rows.put(model,normalized);
            if(previous!=null) warnings.add(new Issue(r.line(),model,"重复机种号：保留本行，覆盖第"+previous.line()+"行"));
        }
        Map<String,String> parent=new LinkedHashMap<>();rows.keySet().forEach(k->parent.put(k,k));
        Map<String,List<String>> edges=new LinkedHashMap<>();Set<String> invalid=new HashSet<>();
        for(Issue e:initialErrors) { Row retained=rows.get(e.machineModel());if(retained!=null&&retained.line()==e.line())invalid.add(e.machineModel()); }
        for(Row r:rows.values()) {
            if(r.model().length()>50 || text(r.detail(),r.breakdown()).length()>500 || length(r.location())>200 || length(r.remark())>500) {
                errors.add(new Issue(r.line(),r.model(),"机种号/详情/库位/备注超过字段长度"));invalid.add(r.model());
            }
            if(r.detail()==null||!r.detail().contains("共用"))continue;
            try {
                List<String> targets=targets(r.detail()); edges.put(r.model(),targets);
                for(String target:targets) { parent.putIfAbsent(target,target);union(parent,r.model(),target); }
            } catch(BusinessException e) { errors.add(new Issue(r.line(),r.model(),e.getMessage()));invalid.add(r.model()); }
        }
        // 有向共享图检查环；并查集只用于分组，不能把有向环误当正常共用。
        Map<String,Integer> colors=new HashMap<>();List<String> stack=new ArrayList<>();Set<String> cyclic=new HashSet<>();
        for(String model:parent.keySet()) visit(model,edges,colors,stack,cyclic);
        for(String model:cyclic) { Row r=rows.get(model);errors.add(new Issue(r==null?0:r.line(),model,"共用关系存在环"));invalid.add(model); }
        Map<String,List<String>> components=new LinkedHashMap<>();for(String model:parent.keySet())components.computeIfAbsent(find(parent,model),k->new ArrayList<>()).add(model);
        List<Group> groups=new ArrayList<>();
        for(List<String> models:components.values()) {
            List<Row> mains=models.stream().map(rows::get).filter(Objects::nonNull).filter(r->r.detail()==null||!r.detail().contains("共用")).toList();
            if(mains.size()>1) {
                for(Row r:mains) errors.add(new Issue(r.line(),r.model(),"共享组包含多条非共用主行，无法确定物理刀模："+String.join("、",models)));
                invalid.addAll(models);
            }
            if(models.stream().anyMatch(invalid::contains)) {
                for(String model:models) { Row r=rows.get(model);if(r!=null&&errors.stream().noneMatch(e->e.line()==r.line()&&e.machineModel().equals(model)))errors.add(new Issue(r.line(),model,"所在共用组存在错误，整组暂不导入")); }
                continue;
            }
            Row main=mains.isEmpty()?null:mains.get(0);
            if(main==null) {
                String missing=models.stream().filter(m->!rows.containsKey(m)).findFirst().orElse(null);
                if(missing==null) { for(String m:models)errors.add(new Issue(rows.get(m).line(),m,"共享组无明确主行"));continue; }
                main=new Row(0,missing,null,null,null,null,null,null);
                warnings.add(new Issue(0,missing,"共用目标缺少原始行，建立占位刀模"));
            }
            for(String target:models)if(!rows.containsKey(target)&&warnings.stream().noneMatch(w->w.machineModel().equals(target)))
                warnings.add(new Issue(0,target,"共用目标无独立原始行，按原文机种号建立占位关联，不推断为其他编码"));
            groups.add(new Group(List.copyOf(models),main,text(main.detail(),main.breakdown()),main.line()==0));
        }
        return new Plan(input.size(),rows.size(),List.copyOf(groups),List.copyOf(errors),List.copyOf(warnings),List.copyOf(skipped));
    }
    static String text(String detail,String breakdown) {
        String s=detail==null?"":detail;
        if(breakdown!=null&&!breakdown.isBlank())s+=(s.isEmpty()?"":"；")+"明细："+breakdown;
        return s;
    }
    private int length(String s){return s==null?0:s.length();}
    public List<String> targets(String detail) {
        LinkedHashSet<String> result=new LinkedHashSet<>();
        // 每个“共用”后都必须存在可识别目标，括号仅剔除其后的备注，保留括号内实际共用描述。
        String[] segments=detail.toUpperCase(Locale.ROOT).split("共用",-1);
        for(int i=1;i<segments.length;i++) {
            String s=segments[i].replaceAll("[（(][^）)]*[）)]","");Matcher m=TARGET.matcher(s);
            if(!m.find()||!s.substring(0,m.start()).isBlank())throw new BusinessException("共用目标解析失败："+detail);
            String first=m.group(); expand(first,result);
            // “共用A和B”后续显式目标亦保留；不把库位或括号备注当目标。
            while(m.find())expand(m.group(),result);
        }
        if(result.isEmpty())throw new BusinessException("共用目标解析失败："+detail);
        return List.copyOf(result);
    }
    private void expand(String value,Set<String> out) {
        String[] parts=value.split("/");out.add(parts[0]);String prefix=parts[0].substring(0,parts[0].lastIndexOf('-')+1);
        int width=parts[0].substring(prefix.length()).length();
        for(int i=1;i<parts.length;i++)out.add(prefix+(parts[i].matches("[0-9]+")?"0".repeat(Math.max(0,width-parts[i].length()))+parts[i]:parts[i]));
    }
    private String find(Map<String,String> p,String x){String r=x;while(!p.get(r).equals(r))r=p.get(r);while(!x.equals(r)){String next=p.get(x);p.put(x,r);x=next;}return r;}
    private void union(Map<String,String> p,String a,String b){String x=find(p,a),y=find(p,b);if(!x.equals(y))p.put(x,y);}
    private void visit(String v,Map<String,List<String>> edges,Map<String,Integer> colors,List<String> stack,Set<String> cyclic) {
        int c=colors.getOrDefault(v,0);if(c==2)return;
        if(c==1){int start=stack.indexOf(v);cyclic.addAll(stack.subList(start,stack.size()));return;}
        colors.put(v,1);stack.add(v);for(String next:edges.getOrDefault(v,List.of()))visit(next,edges,colors,stack,cyclic);stack.remove(stack.size()-1);colors.put(v,2);
    }
}
