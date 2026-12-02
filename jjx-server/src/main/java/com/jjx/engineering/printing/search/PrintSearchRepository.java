package com.jjx.engineering.printing.search;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/** 印刷资源统一搜索查询（只读，dev-20261125-011）。含无图案版本的网框候选。 */
@Mapper
public interface PrintSearchRepository {

    String ARTWORK_ROWS = "SELECT a.artwork_id, v.version_id, f.film_id, p.plate_id, p.frame_id, " +
            "a.artwork_no, a.name, a.purpose, v.version_no, v.status AS version_status, " +
            "f.film_no, f.status AS film_status, p.plate_no, p.status AS plate_status, p.position, " +
            "fr.frame_no, fr.status AS frame_status, st.mesh, st.tension_n_cm, st.qualified, " +
            "NULL product_code, NULL product_name, " +
            "CASE WHEN a.artwork_no = #{q} OR f.film_no = #{q} OR p.plate_no = #{q} OR fr.frame_no = #{q} THEN 0 " +
            "WHEN a.artwork_no LIKE CONCAT(#{q},'%') OR f.film_no LIKE CONCAT(#{q},'%') " +
            "OR p.plate_no LIKE CONCAT(#{q},'%') OR fr.frame_no LIKE CONCAT(#{q},'%') THEN 1 ELSE 2 END AS `rank` " +
            "FROM print_artwork_version v " +
            "JOIN print_artwork a ON a.artwork_id = v.artwork_id " +
            "LEFT JOIN print_film_copy_pattern cp ON cp.artwork_id = v.artwork_id " +
            "LEFT JOIN print_film_copy f ON f.film_id = cp.copy_id " +
            "LEFT JOIN engineering_screen_plate p ON p.version_id = v.version_id AND p.film_copy_id=f.film_id " +
            "LEFT JOIN engineering_screen_frame fr ON fr.frame_id = p.frame_id " +
            "LEFT JOIN print_frame_stretch st ON st.stretch_id = p.stretch_id ";

    String FRAME_ROWS = "SELECT NULL artwork_id, NULL version_id, NULL film_id, NULL plate_id, f.frame_id, " +
            "NULL artwork_no, NULL name, NULL purpose, NULL version_no, NULL version_status, " +
            "NULL film_no, NULL film_status, NULL plate_no, NULL plate_status, NULL position, " +
            "f.frame_no, f.status AS frame_status, st.mesh, st.tension_n_cm, st.qualified, " +
            "NULL product_code, NULL product_name, " +
            "CASE WHEN f.frame_no = #{q} THEN 0 WHEN f.frame_no LIKE CONCAT(#{q},'%') THEN 1 ELSE 2 END AS `rank` " +
            "FROM engineering_screen_frame f " +
            "LEFT JOIN print_frame_stretch st ON st.stretch_id=(SELECT last_stretch.stretch_id FROM print_frame_stretch last_stretch " +
            "WHERE last_stretch.frame_id=f.frame_id ORDER BY last_stretch.stretch_id DESC LIMIT 1) ";

    String PRODUCT_MATCH = "EXISTS (SELECT 1 FROM engineering_resource_product_rel rel JOIN product prod ON prod.product_id=rel.product_id " +
            "WHERE rel.resource_type='ARTWORK' AND rel.resource_id=a.artwork_id AND rel.is_active=1 " +
            "AND (prod.product_code LIKE CONCAT('%',#{t},'%') OR prod.product_name LIKE CONCAT('%',#{t},'%')))";
    String GENERAL_FILTER = "WHERE 1=1 <foreach collection='tokens' item='t'> " +
            "AND (a.artwork_no LIKE CONCAT('%',#{t},'%') OR a.name LIKE CONCAT('%',#{t},'%') " +
            "OR v.version_no LIKE CONCAT('%',#{t},'%') OR f.film_no LIKE CONCAT('%',#{t},'%') " +
            "OR p.plate_no LIKE CONCAT('%',#{t},'%') OR fr.frame_no LIKE CONCAT('%',#{t},'%') " +
            "OR a.purpose LIKE CONCAT('%',#{t},'%') OR " + PRODUCT_MATCH + ") </foreach> " +
            "<if test='productId != null'>AND EXISTS (SELECT 1 FROM engineering_resource_product_rel rel " +
            "WHERE rel.resource_type='ARTWORK' AND rel.resource_id=a.artwork_id AND rel.is_active=1 AND rel.product_id=#{productId})</if> ";
    String FRAME_FILTER = "WHERE f.del_flag='0' <foreach collection='tokens' item='t'> " +
            "AND (f.frame_no LIKE CONCAT('%',#{t},'%') OR f.frame_type LIKE CONCAT('%',#{t},'%')) </foreach> ";

    // 单版详情口径（plate() 与样式搜索的 plates CTE 用）：按版面自身关联，保证一行一版。
    String PLATE_PRIMARY_ROWS = "SELECT p.sources_json,p.layout,p.plate_id,p.plate_no,p.status plate_status,p.position,p.version_id,p.frame_id, " +
            "p.stretch_id,st.stretch_time,st.material stretch_material, " +
            "v.version_no,v.status version_status,a.artwork_id,a.artwork_no,a.name,a.purpose, " +
            "f.film_id,f.film_no,f.status film_status,fr.frame_no,fr.status frame_status, " +
            "st.mesh,st.tension_n_cm,st.qualified, " +
            "(p.status='RELEASED' AND v.status='RELEASED' AND fr.status='READY' " +
            "AND fr.del_flag='0' AND fr.v2_registered=1 AND p.washed_time IS NULL " +
            "AND p.occupied_frame_id=fr.frame_id AND st.open_frame_id=fr.frame_id " +
            "AND st.qualified=1 AND st.end_time IS NULL " +
            "AND NOT EXISTS (SELECT 1 FROM JSON_TABLE(p.sources_json, '$[*]' COLUMNS(versionId BIGINT PATH '$.versionId')) src " +
            "LEFT JOIN print_artwork_version sv ON sv.version_id=src.versionId WHERE sv.version_id IS NULL OR sv.status!='RELEASED')) availability " +
            "FROM engineering_screen_plate p " +
            "JOIN print_artwork_version v ON v.version_id=p.version_id " +
            "JOIN print_artwork a ON a.artwork_id=v.artwork_id " +
            "JOIN engineering_screen_frame fr ON fr.frame_id=p.frame_id " +
            "JOIN print_frame_stretch st ON st.stretch_id=p.stretch_id AND st.frame_id=p.frame_id " +
            "JOIN print_film_copy f ON f.film_id=p.film_copy_id ";

    /**
     * 网版搜索口径（dev-20261201-022）：按「网版覆盖的图案」展开，一行 = 网版 × 覆盖图案。
     * 版本取该图案的已发布版本（优先 default_version_id，否则取最大 released），因此一张多图案网版
     * 能被它覆盖的每个图案/版本命中，不再只命中 p.version_id 那一个主版本。
     * §17 备注：本查询是读模型，分页/过滤/排序依赖同一结果集，暂未拆成「主表单表 + 批量 IN」；
     * 待新模型（film/style/copy_style）落地后整体替换为单表 + IN 组装。
     */
    String PLATE_PATTERN_ROWS = "SELECT p.sources_json,p.layout,p.plate_id,p.plate_no,p.status plate_status,p.position, " +
            "v.version_id version_id,p.frame_id,p.stretch_id,st.stretch_time,st.material stretch_material, " +
            "v.version_no,v.status version_status,a.artwork_id,a.artwork_no,a.name,a.purpose, " +
            "p.film_copy_id film_id,f.film_no,f.status film_status,fr.frame_no,fr.status frame_status, " +
            "st.mesh,st.tension_n_cm,st.qualified, " +
            "(p.status='RELEASED' AND v.status='RELEASED' AND fr.status='READY' " +
            "AND fr.del_flag='0' AND fr.v2_registered=1 AND p.washed_time IS NULL " +
            "AND p.occupied_frame_id=fr.frame_id AND st.open_frame_id=fr.frame_id " +
            "AND st.qualified=1 AND st.end_time IS NULL " +
            "AND NOT EXISTS (SELECT 1 FROM JSON_TABLE(p.sources_json, '$[*]' COLUMNS(versionId BIGINT PATH '$.versionId')) src " +
            "LEFT JOIN print_artwork_version sv ON sv.version_id=src.versionId WHERE sv.version_id IS NULL OR sv.status!='RELEASED')) availability " +
            "FROM engineering_screen_plate p " +
            "JOIN engineering_screen_plate_pattern pp ON pp.plate_id=p.plate_id " +
            "JOIN print_artwork a ON a.artwork_id=pp.artwork_id " +
            "JOIN print_artwork_version v ON v.artwork_id=a.artwork_id AND v.status='RELEASED' " +
            "AND v.version_id=COALESCE(" +
            "(SELECT dv.version_id FROM print_artwork_version dv WHERE dv.version_id=a.default_version_id AND dv.status='RELEASED')," +
            "(SELECT MAX(rv.version_id) FROM print_artwork_version rv WHERE rv.artwork_id=a.artwork_id AND rv.status='RELEASED')) " +
            "JOIN engineering_screen_frame fr ON fr.frame_id=p.frame_id " +
            "JOIN print_frame_stretch st ON st.stretch_id=p.stretch_id AND st.frame_id=p.frame_id " +
            "LEFT JOIN print_film_copy f ON f.film_id=p.film_copy_id ";

    @Select({"<script>", PLATE_PATTERN_ROWS, "WHERE p.v2_registered=1 ",
            "<foreach collection='tokens' item='t'>",
            "AND (p.plate_no LIKE CONCAT('%',#{t},'%') OR a.artwork_no LIKE CONCAT('%',#{t},'%') " +
            "OR a.name LIKE CONCAT('%',#{t},'%') OR v.version_no LIKE CONCAT('%',#{t},'%') " +
            "OR f.film_no LIKE CONCAT('%',#{t},'%') OR fr.frame_no LIKE CONCAT('%',#{t},'%') " +
            "OR EXISTS (SELECT 1 FROM JSON_TABLE(p.sources_json, '$[*]' COLUMNS(filmId BIGINT PATH '$.filmId',versionId BIGINT PATH '$.versionId')) src " +
            "JOIN print_film_copy sf ON sf.film_id=src.filmId JOIN print_artwork_version sv ON sv.version_id=src.versionId " +
            "JOIN print_artwork sa ON sa.artwork_id=sv.artwork_id WHERE sf.film_no LIKE CONCAT('%',#{t},'%') OR sa.artwork_no LIKE CONCAT('%',#{t},'%') OR sa.name LIKE CONCAT('%',#{t},'%') OR EXISTS (SELECT 1 FROM engineering_resource_product_rel sr JOIN product sp ON sp.product_id=sr.product_id WHERE sr.resource_type='ARTWORK' AND sr.resource_id=sa.artwork_id AND sr.is_active=1 AND (sp.product_code LIKE CONCAT('%',#{t},'%') OR sp.product_name LIKE CONCAT('%',#{t},'%')))) " +
            "OR EXISTS (SELECT 1 FROM engineering_resource_product_rel rel JOIN product prod ON prod.product_id=rel.product_id " +
            "WHERE rel.resource_type='ARTWORK' AND rel.resource_id=a.artwork_id AND rel.is_active=1 " +
            "AND (prod.product_code LIKE CONCAT('%',#{t},'%') OR prod.product_name LIKE CONCAT('%',#{t},'%'))))",
            "</foreach>",
            "<if test='productId != null'>AND EXISTS (SELECT 1 FROM engineering_resource_product_rel rel " +
            "WHERE rel.resource_type='ARTWORK' AND rel.is_active=1 AND rel.product_id=#{productId} AND (rel.resource_id=a.artwork_id OR EXISTS (SELECT 1 FROM JSON_TABLE(p.sources_json,'$[*]' COLUMNS(versionId BIGINT PATH '$.versionId')) src JOIN print_artwork_version sv ON sv.version_id=src.versionId WHERE sv.artwork_id=rel.resource_id)))</if>",
            "ORDER BY CASE WHEN p.plate_no=#{q} OR a.artwork_no=#{q} OR f.film_no=#{q} OR fr.frame_no=#{q} THEN 0 ELSE 1 END,p.plate_id DESC",
            "</script>"})
    IPage<PrintSearchRow> searchPlates(Page<PrintSearchRow> page, @Param("tokens") List<String> tokens,
                                      @Param("q") String q, @Param("productId") Long productId);

    /**
     * 按「版本 + 样式号」查可用网版（dev-20261130-012）：
     * 只从网版的制版来源里匹配版本与样式，不做样式候选与网版候选的混合 UNION。
     */
    @Select({"<script>", "WITH plates AS (", PLATE_PATTERN_ROWS, "WHERE p.v2_registered=1 ",
            "AND (EXISTS (SELECT 1 FROM JSON_TABLE(p.sources_json, '$[*]' COLUMNS(",
            "versionId BIGINT PATH '$.versionId', NESTED PATH '$.styles[*]' COLUMNS(",
            "style_no VARCHAR(100) PATH '$.styleNo'))) src ",
            "WHERE src.versionId=#{versionId} AND src.style_no=#{styleNo})",
            "OR EXISTS (SELECT 1 FROM print_style ps WHERE ps.version_id=#{versionId} AND ps.style_no=#{styleNo} ",
            "AND ps.artwork_id=a.artwork_id))",
            ") SELECT * FROM plates WHERE plate_id IS NOT NULL AND availability=1 ",
            "ORDER BY plate_id DESC", "</script>"})
    IPage<PrintSearchRow> searchPlatesByStyle(Page<PrintSearchRow> page, @Param("versionId") long versionId,
                                             @Param("styleNo") String styleNo);

    @Select(PLATE_PRIMARY_ROWS + "WHERE p.v2_registered=1 AND p.plate_id=#{plateId}")
    PrintSearchRow plate(@Param("plateId") long plateId);

    // 先确定实体网版与可用性，再一次展开来源及样式；按样式分页，不把网版页交给前端展开。
    // 同版本同样式即使使用多张实体菲林也只返回一个候选；产品关系用 EXISTS 避免放大行数。
    @Select({"<script>", "WITH plates AS (", PLATE_PRIMARY_ROWS, "WHERE p.v2_registered=1 ",
            "<if test='productId != null'>AND EXISTS (SELECT 1 FROM JSON_TABLE(p.sources_json,'$[*]' COLUMNS(versionId BIGINT PATH '$.versionId')) selected_source " +
            "JOIN print_artwork_version selected_version ON selected_version.version_id=selected_source.versionId " +
            "JOIN engineering_resource_product_rel selected_rel ON selected_rel.resource_type='ARTWORK' AND selected_rel.resource_id=selected_version.artwork_id " +
            "AND selected_rel.is_active=1 AND selected_rel.product_id=#{productId})</if>",
            "), candidates AS (",
            "SELECT DISTINCT p.plate_id,p.plate_no,p.frame_id,p.frame_no,p.availability, " +
            "a.artwork_id,a.artwork_no,a.name,v.version_id,v.version_no,v.status version_status, " +
            "src.style_no,src.style_name,src.ink_color,src.ink_no,src.ink_material_id " +
            "FROM plates p JOIN JSON_TABLE(p.sources_json, '$[*]' COLUMNS(" +
            "source_version_id BIGINT PATH '$.versionId',film_id BIGINT PATH '$.filmId', " +
            "NESTED PATH '$.styles[*]' COLUMNS(style_no VARCHAR(100) PATH '$.styleNo', " +
            "style_name VARCHAR(200) PATH '$.name',ink_color VARCHAR(100) PATH '$.inkColor', " +
            "ink_no VARCHAR(300) PATH '$.inkNo',ink_material_id BIGINT PATH '$.inkMaterialId'))) src " +
            "JOIN print_artwork_version v ON v.version_id=src.source_version_id " +
            "JOIN print_artwork a ON a.artwork_id=v.artwork_id " +
            "JOIN print_film_copy f ON f.film_id=src.film_id " +
            "WHERE src.style_no IS NOT NULL AND src.style_no!='' ",
            "<foreach collection='tokens' item='t'>",
            "AND (p.plate_no LIKE CONCAT('%',#{t},'%') OR p.frame_no LIKE CONCAT('%',#{t},'%') " +
            "OR a.artwork_no LIKE CONCAT('%',#{t},'%') OR a.name LIKE CONCAT('%',#{t},'%') " +
            "OR v.version_no LIKE CONCAT('%',#{t},'%') OR f.film_no LIKE CONCAT('%',#{t},'%') " +
            "OR src.style_no LIKE CONCAT('%',#{t},'%') OR src.style_name LIKE CONCAT('%',#{t},'%') " +
            "OR src.ink_color LIKE CONCAT('%',#{t},'%') " +
            "OR EXISTS (SELECT 1 FROM engineering_resource_product_rel rel JOIN product prod ON prod.product_id=rel.product_id " +
            "WHERE rel.resource_type='ARTWORK' AND rel.resource_id=a.artwork_id AND rel.is_active=1 " +
            "AND (prod.product_code LIKE CONCAT('%',#{t},'%') OR prod.product_name LIKE CONCAT('%',#{t},'%'))))",
            "</foreach>",
            "<if test='productId != null'>AND EXISTS (SELECT 1 FROM engineering_resource_product_rel rel " +
            "WHERE rel.resource_type='ARTWORK' AND rel.resource_id=a.artwork_id AND rel.is_active=1 AND rel.product_id=#{productId})</if>",
            "UNION ALL SELECT NULL plate_id,NULL plate_no,NULL frame_id,NULL frame_no,0 availability, " +
            "a.artwork_id,a.artwork_no,a.name,v.version_id,v.version_no,v.status version_status, " +
            "s.style_no,s.name style_name,s.color_no ink_color,s.ink_no,s.ink_material_id " +
            "FROM print_artwork_version v JOIN print_artwork a ON a.artwork_id=v.artwork_id " +
            "JOIN print_style s ON s.version_id=v.version_id " +
            "WHERE v.status IN ('DRAFT','REVIEW','APPROVED','RELEASED') AND s.style_no!='' ",
            "<foreach collection='tokens' item='t'>",
            "AND (a.artwork_no LIKE CONCAT('%',#{t},'%') OR a.name LIKE CONCAT('%',#{t},'%') " +
            "OR v.version_no LIKE CONCAT('%',#{t},'%') OR s.style_no LIKE CONCAT('%',#{t},'%') " +
            "OR s.style_name LIKE CONCAT('%',#{t},'%') OR s.ink_color LIKE CONCAT('%',#{t},'%') OR " + PRODUCT_MATCH + ")",
            "</foreach>",
            "<if test='productId != null'>AND EXISTS (SELECT 1 FROM engineering_resource_product_rel rel " +
            "WHERE rel.resource_type='ARTWORK' AND rel.resource_id=a.artwork_id AND rel.is_active=1 AND rel.product_id=#{productId})</if>",
            ") SELECT * FROM candidates WHERE 1=1 ",
            "<if test='boundVersionId != null'>AND version_id=#{boundVersionId} AND plate_id IS NOT NULL AND availability=1</if>",
            "<if test='boundStyleNo != null'>AND style_no=#{boundStyleNo}</if>",
            "ORDER BY CASE WHEN plate_no=#{q} OR artwork_no=#{q} OR style_no=#{q} THEN 0 ELSE 1 END,plate_id DESC,version_id,style_no",
            "</script>"})
    IPage<PrintSearchRow> searchStyles(Page<PrintSearchRow> page, @Param("tokens") List<String> tokens,
                                      @Param("q") String q, @Param("productId") Long productId,
                                      @Param("boundVersionId") Long boundVersionId, @Param("boundStyleNo") String boundStyleNo);

    @Select({"<script>", "SELECT * FROM ((",ARTWORK_ROWS,GENERAL_FILTER,
            ") UNION ALL (",FRAME_ROWS,FRAME_FILTER,
            ")) t ORDER BY t.`rank`,t.version_id,t.film_id,t.plate_id,t.frame_id",
            "</script>"})
    IPage<PrintSearchRow> search(Page<PrintSearchRow> page,
                                 @Param("tokens") List<String> tokens,
                                 @Param("q") String q,
                                 @Param("productId") Long productId);

    @Select({"<script>","SELECT COUNT(*) FROM (SELECT v.version_id FROM print_artwork_version v ",
            "JOIN print_artwork a ON a.artwork_id=v.artwork_id LEFT JOIN print_film_copy_pattern cp ON cp.artwork_id=v.artwork_id LEFT JOIN print_film_copy f ON f.film_id=cp.copy_id ",
            "LEFT JOIN engineering_screen_plate p ON p.version_id=v.version_id AND p.film_copy_id=f.film_id ",
            "LEFT JOIN engineering_screen_frame fr ON fr.frame_id=p.frame_id ",GENERAL_FILTER,
            "UNION ALL SELECT NULL FROM engineering_screen_frame f ",FRAME_FILTER,
            ") candidates","</script>"})
    long countSearch(@Param("tokens") List<String> tokens,@Param("productId") Long productId);

    @Select({"<script>","SELECT rel.resource_id AS artworkId, ",
            "GROUP_CONCAT(p.product_code ORDER BY p.product_code SEPARATOR ' / ') AS productCode, ",
            "GROUP_CONCAT(p.product_name ORDER BY p.product_code SEPARATOR ' / ') AS productName ",
            "FROM engineering_resource_product_rel rel JOIN product p ON p.product_id=rel.product_id ",
            "WHERE rel.resource_type='ARTWORK' AND rel.is_active=1 AND rel.resource_id IN ",
            "<foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach>",
            "GROUP BY rel.resource_id","</script>"})
    List<java.util.Map<String,Object>> productsForArtworks(@Param("ids") List<Long> ids);
}
