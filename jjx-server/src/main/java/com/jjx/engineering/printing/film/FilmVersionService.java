package com.jjx.engineering.printing.film;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jjx.common.exception.BusinessException;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.util.*;
import static com.jjx.engineering.printing.film.FilmVersionModels.*;
import static com.jjx.engineering.printing.film.FilmVersionSnapshot.require;

/** 唯一规则在后端；主档锁顺序固定，已发布内容不接受任何覆盖写入。 */
@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(isolation=Isolation.READ_COMMITTED,rollbackFor=Exception.class)
public class FilmVersionService {
    private final FilmVersionRepository repository;
    private final FilmVersionQuery query;
    private final FilmVersionSnapshot snapshots;

    public Master createMaster(long productId) {
        require(productId>0 && repository.productExists(productId),"关联产品不存在");
        var existing=repository.master(productId,false);
        if(existing!=null) return existing;
        try { repository.createMaster(productId,user()); }
        catch(DuplicateKeyException e) { /* 唯一键是并发创建同一产品主档的最终防线。 */ }
        return master(productId,true);
    }
    public Map<String,Object> list(long productId,int page,int size) {
        var master=repository.master(productId,false);
        if(master==null) return Map.of("records",List.of(),"total",0L);
        int safeSize=Math.min(100,Math.max(1,size)), safePage=Math.max(1,page);
        return Map.of("master",master,"records",query.versions(master.masterId(),safeSize,(safePage-1)*safeSize),
                "total",query.count(master.masterId()));
    }
    public Map<String,Object> detail(long productId,long versionId) {
        var master=master(productId,false);
        var version=version(master,versionId);
        var content=snapshots.parse(version.contentSnapshot());
        if(version.status()==Status.DRAFT) refreshStyleNos(content);
        return Map.of("master",master,"version",version,"content",content);
    }
    public Version create(long productId,Draft command) {
        var master=master(productId,true);
        require(command!=null,"缺少版本内容");
        revision(command.expectedRevision(),master.revision());
        String content=build(productId,command).toString();
        int number=repository.nextNumber(master.masterId());
        long id=repository.insert(master.masterId(),number,content,user());
        repository.touched(master,user());
        return repository.version(id);
    }
    public Version update(long productId,long versionId,Draft command) {
        var master=master(productId,true);
        var version=version(master,versionId);
        require(command!=null,"缺少版本内容");
        revision(command.expectedRevision(),version.revision());
        require(version.status()==Status.DRAFT,"已发布或历史版本不可修改，请创建新版本");
        require(repository.updateDraft(version,build(productId,command).toString(),user())==1,"版本已变化，请刷新");
        repository.touched(master,user());
        return repository.version(versionId);
    }
    public Version publish(long productId,long versionId,Revision command) {
        var master=master(productId,true);
        var version=version(master,versionId);
        revision(command==null?null:command.expectedRevision(),version.revision());
        require(version.status()==Status.DRAFT,"仅草稿版本可以发布");
        var content=snapshots.parse(version.contentSnapshot());
        if(refreshStyleNos(content))
            require(repository.updateDraft(version,content.toString(),user())==1,"版本已变化，请刷新");
        List<Long> ids=new ArrayList<>();
        content.path("styles").forEach(row->ids.add(row.path("styleId").asLong()));
        Long source=content.has("sourceFilm")?content.path("sourceFilm").path("filmId").asLong():null;
        var fresh=build(productId,new Draft(source,ids,null));
        require(snapshots.same(content,fresh),"版本草稿的样式或设计资料已变化，请重新保存后发布");
        // 行级生效：发布前取上一已发布版本，逐 styleId 比对行身份；未变的行继续沿用旧版本。
        var previous=repository.current(master.masterId());
        var previousContent=previous==null?null:snapshots.parse(previous.contentSnapshot());
        repository.publish(version,user());
        pointStyles(master,previous,previousContent,version,content);
        repository.touched(master,user());
        return repository.version(versionId);
    }
    /** 指针与发布同一事务：变化/新增行指向新版本，未变行保持上一已发布版本。 */
    private void pointStyles(Master master,Version previous,ObjectNode previousContent,Version version,ObjectNode content) {
        var previousStyles=previousContent==null?Map.<Long,JsonNode>of():snapshots.stylesById(previousContent);
        Map<Long,Long> targets=new LinkedHashMap<>();
        snapshots.stylesById(content).forEach((styleId,row)->{
            boolean unchanged=previous!=null && snapshots.sameStyle(previousStyles.get(styleId),row);
            targets.put(styleId,unchanged?previous.versionId():version.versionId());
        });
        repository.pointStyles(master.masterId(),targets,user());
    }
    /**
     * 读接口：按样式取当前生效版本，返回 versionId/versionNo。
     * 优先行级指针；没有指针时回退到“该样式所在的 PUBLISHED 版本”并记录来源，不抛 500。
     */
    @Transactional(readOnly=true)
    public EffectiveVersion effectiveVersion(long productId,long styleId) {
        require(productId>0 && styleId>0,"产品与样式ID无效");
        var master=master(productId,false);
        var pointer=query.effectiveVersion(master.masterId(),styleId);
        if(pointer!=null) return effective(pointer,EffectiveSource.POINTER);
        var published=query.publishedVersionsForStyle(master.masterId(),styleId);
        if(published.isEmpty())
            throw new BusinessException(422,"菲林样式【"+label(styleId)+"】没有已发布菲林版本，请先发布版本后再提交");
        if(published.size()>1)
            throw new BusinessException(422,"菲林样式【"+label(styleId)+"】命中 "+published.size()
                    +" 个已发布菲林版本，无法自动推导唯一版本，请先收敛版本");
        var row=published.getFirst();
        log.info("菲林样式 {}({}) 无行级生效指针，回退到已发布版本 versionId={} versionNo={}",
                styleId,label(styleId),row.get("versionId"),row.get("versionNo"));
        return effective(row,EffectiveSource.PUBLISHED_FALLBACK);
    }
    private EffectiveVersion effective(Map<String,Object> row,EffectiveSource source) {
        return new EffectiveVersion(((Number)row.get("versionId")).longValue(),
                ((Number)row.get("versionNo")).intValue(),source);
    }
    private String label(long styleId) {
        String no=query.styleNo(styleId);
        return no==null||no.isBlank()?"#"+styleId:no;
    }
    /** 出片005解析版本所属产品；版本不存在返回404，不猜默认主档。 */
    @Transactional(readOnly=true)
    public long productOf(long versionId) {
        Long product=query.productId(versionId);
        if(product==null) throw new BusinessException(404,"菲林版本不存在");
        return product;
    }
    /** 按来源档案列出该档案的版本，供菲林片页按版本出片（只读）。 */
    @Transactional(readOnly=true)
    public List<Map<String,Object>> byFilm(long filmId) {
        return query.versionsOfFilm(filmId);
    }
    /** 路线004在自己的保存/提交事务内调用；锁主档直到调用者事务结束。 */
    @Transactional(propagation=Propagation.MANDATORY)
    public ObjectNode freezeCurrent(long productId,List<Long> styleIds) {
        var master=master(productId,true);
        var current=repository.current(master.masterId());
        require(current!=null,"产品尚无已发布菲林版本");
        return snapshots.freeze(master,current,styleIds);
    }
    /** 出片005按指定版本捕获，允许历史已发布版本；绝不追最新。 */
    @Transactional(propagation=Propagation.MANDATORY)
    public ObjectNode freezeVersion(long productId,long versionId,List<Long> styleIds) {
        var master=master(productId,true);
        var version=version(master,versionId);
        require(version.status()!=Status.DRAFT,"草稿菲林版本不能用于冻结");
        return snapshots.freeze(master,version,styleIds);
    }
    /** 草稿/发布前刷新色版号；历史快照不调用、不改写。 */
    private boolean refreshStyleNos(ObjectNode content) {
        Map<Long,JsonNode> rows=snapshots.stylesById(content);
        if(rows.isEmpty()) return false;
        return snapshots.refreshStyleNos(content,query.styleNos(rows.keySet()));
    }
    private ObjectNode build(long productId,Draft command) {
        require(command.styleIds()!=null && !command.styleIds().isEmpty() && command.styleIds().size()<=100,"请选择1至100个样式");
        require(command.styleIds().stream().allMatch(id->id!=null && id>0),"样式ID无效");
        var ids=command.styleIds().stream().distinct().sorted().toList();
        require(ids.size()==command.styleIds().size(),"样式不能重复");
        // 与旧出片/停用一致：样式按主键排序 → 档案 → 关联 → 附件。
        var rows=query.styles(ids);
        require(rows.size()==ids.size(),"样式不存在");
        Map<String,Object> film=null;
        if(command.sourceFilmId()!=null) {
            film=query.film(command.sourceFilmId());
            require(film!=null && FilmService.STATUS_ACTIVE.equals(film.get("status")),"设计来源菲林不存在或已停用");
            require(query.linkedStyles(command.sourceFilmId()).containsAll(ids),"所选样式不属于设计来源菲林");
        }
        for(var row:rows) {
            require(row.get("productId") instanceof Number p && p.longValue()==productId,"样式不属于当前产品");
            require(FilmService.STATUS_ACTIVE.equals(row.get("status")),"请先启用全部样式，再保存菲林版本");
            query.requireFile(row.get("imageFileId"),"film-style",((Number)row.get("styleId")).longValue(),true);
        }
        if(film!=null && film.get("designFileId")!=null)
            query.requireFile(film.get("designFileId"),"print_film",command.sourceFilmId(),false);
        return snapshots.content(productId,rows,film);
    }
    private Master master(long productId,boolean lock) {
        var master=repository.master(productId,lock);
        if(master==null) throw new BusinessException(404,"产品尚未建立菲林主档");
        return master;
    }
    private Version version(Master master,long id) {
        var version=repository.version(id);
        if(version==null || version.masterId()!=master.masterId()) throw new BusinessException(404,"产品菲林版本不存在");
        return version;
    }
    private void revision(Integer expected,int actual) {
        if(expected==null || expected!=actual) throw new BusinessException(409,"菲林版本已变化，请刷新后重试");
    }
    private String user() {
        String name=SecurityUtils.getUsername();
        if(name==null || name.isBlank()) throw new BusinessException(403,"无法确认操作人");
        return name;
    }
}
