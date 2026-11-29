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
            "prod.product_code, prod.product_name, " +
            "CASE WHEN a.artwork_no = #{q} OR f.film_no = #{q} OR p.plate_no = #{q} OR fr.frame_no = #{q} THEN 0 " +
            "WHEN a.artwork_no LIKE CONCAT(#{q},'%') OR f.film_no LIKE CONCAT(#{q},'%') " +
            "OR p.plate_no LIKE CONCAT(#{q},'%') OR fr.frame_no LIKE CONCAT(#{q},'%') THEN 1 ELSE 2 END AS `rank` " +
            "FROM print_artwork_version v " +
            "JOIN print_artwork a ON a.artwork_id = v.artwork_id " +
            "LEFT JOIN print_film_copy f ON f.version_id = v.version_id " +
            "LEFT JOIN engineering_screen_plate p ON p.version_id = v.version_id " +
            "LEFT JOIN engineering_screen_frame fr ON fr.frame_id = p.frame_id " +
            "LEFT JOIN print_frame_stretch st ON st.stretch_id = p.stretch_id " +
            "LEFT JOIN engineering_resource_product_rel rel ON rel.resource_type='ARTWORK' AND rel.resource_id=a.artwork_id AND rel.is_active=1 " +
            "LEFT JOIN product prod ON prod.product_id = rel.product_id ";

    String FRAME_ROWS = "SELECT NULL artwork_id, NULL version_id, NULL film_id, NULL plate_id, f.frame_id, " +
            "NULL artwork_no, NULL name, NULL purpose, NULL version_no, NULL version_status, " +
            "NULL film_no, NULL film_status, NULL plate_no, NULL plate_status, NULL position, " +
            "f.frame_no, f.status AS frame_status, st.mesh, st.tension_n_cm, st.qualified, " +
            "NULL product_code, NULL product_name, " +
            "CASE WHEN f.frame_no = #{q} THEN 0 WHEN f.frame_no LIKE CONCAT(#{q},'%') THEN 1 ELSE 2 END AS `rank` " +
            "FROM engineering_screen_frame f " +
            "LEFT JOIN (SELECT s1.* FROM print_frame_stretch s1 JOIN (SELECT frame_id, MAX(stretch_id) mid FROM print_frame_stretch GROUP BY frame_id) m ON m.mid=s1.stretch_id) st ON st.frame_id=f.frame_id ";

    // 实体网版场景按版面自身的 film_copy_id 关联，禁止把同版本其他底片拼到版面上。
    String PLATE_ROWS = "SELECT p.sources_json,p.layout,p.plate_id,p.plate_no,p.status plate_status,p.position,p.version_id,p.frame_id, " +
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
            "JOIN print_film_copy f ON f.film_id=p.film_copy_id AND f.version_id=p.version_id ";

    @Select({"<script>", PLATE_ROWS, "WHERE p.v2_registered=1 ",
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

    @Select(PLATE_ROWS + "WHERE p.v2_registered=1 AND p.plate_id=#{plateId}")
    PrintSearchRow plate(@Param("plateId") long plateId);

    // 先确定实体网版与可用性，再一次展开来源及样式；按样式分页，不把网版页交给前端展开。
    // 同版本同样式即使使用多张实体菲林也只返回一个候选；产品关系用 EXISTS 避免放大行数。
    @Select({"<script>", "WITH plates AS (", PLATE_ROWS, "WHERE p.v2_registered=1), candidates AS (",
            "SELECT DISTINCT p.plate_id,p.plate_no,p.frame_id,p.frame_no,p.availability, " +
            "a.artwork_id,a.artwork_no,a.name,v.version_id,v.version_no, " +
            "src.style_no,src.style_name,src.ink_color,src.ink_no,src.ink_material_id " +
            "FROM plates p JOIN JSON_TABLE(p.sources_json, '$[*]' COLUMNS(" +
            "source_version_id BIGINT PATH '$.versionId',film_id BIGINT PATH '$.filmId', " +
            "NESTED PATH '$.styles[*]' COLUMNS(style_no VARCHAR(100) PATH '$.styleNo', " +
            "style_name VARCHAR(200) PATH '$.name',ink_color VARCHAR(100) PATH '$.inkColor', " +
            "ink_no VARCHAR(300) PATH '$.inkNo',ink_material_id BIGINT PATH '$.inkMaterialId'))) src " +
            "JOIN print_artwork_version v ON v.version_id=src.source_version_id " +
            "JOIN print_artwork a ON a.artwork_id=v.artwork_id " +
            "JOIN print_film_copy f ON f.film_id=src.film_id AND f.version_id=v.version_id " +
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
            ") SELECT * FROM candidates ORDER BY CASE WHEN plate_no=#{q} OR artwork_no=#{q} OR style_no=#{q} THEN 0 ELSE 1 END,plate_id DESC,version_id,style_no",
            "</script>"})
    IPage<PrintSearchRow> searchStyles(Page<PrintSearchRow> page, @Param("tokens") List<String> tokens,
                                      @Param("q") String q, @Param("productId") Long productId);

    @Select({"<script>",
            "SELECT * FROM (",
            "(", ARTWORK_ROWS, "WHERE 1=1 ",
            "<foreach collection='tokens' item='t'>",
            "AND (a.artwork_no LIKE CONCAT('%',#{t},'%') OR a.name LIKE CONCAT('%',#{t},'%') " +
            "OR v.version_no LIKE CONCAT('%',#{t},'%') OR f.film_no LIKE CONCAT('%',#{t},'%') " +
            "OR p.plate_no LIKE CONCAT('%',#{t},'%') OR fr.frame_no LIKE CONCAT('%',#{t},'%') " +
            "OR prod.product_code LIKE CONCAT('%',#{t},'%') OR prod.product_name LIKE CONCAT('%',#{t},'%') " +
            "OR a.purpose LIKE CONCAT('%',#{t},'%'))",
            "</foreach>",
            "<if test='productId != null'>AND rel.product_id = #{productId} </if>",
            ") UNION ALL (", FRAME_ROWS, "WHERE f.del_flag=0 ",
            "<foreach collection='tokens' item='t'>",
            "AND (f.frame_no LIKE CONCAT('%',#{t},'%') OR f.frame_type LIKE CONCAT('%',#{t},'%'))",
            "</foreach>",
            ")",
            ") t ORDER BY t.`rank`, t.version_id, t.plate_id, t.frame_id",
            "</script>"})
    IPage<PrintSearchRow> search(Page<PrintSearchRow> page,
                                 @Param("tokens") List<String> tokens,
                                 @Param("q") String q,
                                 @Param("productId") Long productId);
}
