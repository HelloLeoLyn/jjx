package com.jjx.product.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.jjx.product.domain.entity.ProductWorkSpecVersion;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/** 产品作业规范发布版本 Mapper（dev-20261011-008） */
@Mapper
public interface ProductWorkSpecVersionMapper extends BaseMapper<ProductWorkSpecVersion> {

    /** 从发布时的路线快照反查；保留已停用规范供在制工单影响查询，不读取当前路线。 */
    @Select("SELECT DISTINCT v.id FROM product_work_spec_version v "
            + "JOIN product_work_spec_item i ON i.spec_version_id=v.id "
            + "WHERE i.resource_type=#{resourceType} "
            + "AND JSON_CONTAINS(JSON_EXTRACT(CASE WHEN JSON_VALID(i.snapshot_json) "
            + "THEN i.snapshot_json ELSE '{}' END, '$.routing**.artworkVersionId'), "
            + "CAST(#{artworkVersionId} AS JSON)) = 1 OR (i.resource_type=#{resourceType} "
            + "AND JSON_CONTAINS(JSON_EXTRACT(CASE WHEN JSON_VALID(i.snapshot_json) THEN i.snapshot_json ELSE '{}' END, '$.printingItems[*].plateSources[*].versionId'),CAST(#{artworkVersionId} AS JSON))=1) ORDER BY v.id")
    List<Long> selectReferencingArtworkVersion(@Param("artworkVersionId") Long artworkVersionId,
                                               @Param("resourceType") String resourceType);

    @Select("SELECT * FROM product_work_spec_version WHERE product_id = #{productId} AND deleted = 0 "
            + "AND status = 'PUBLISHED' ORDER BY published_at DESC, id DESC LIMIT 1")
    ProductWorkSpecVersion selectLatestPublished(@Param("productId") Long productId);

    /** 比指定已发布版本更新的未发布版本（DRAFT/PENDING），用于排产拦截。 */
    @Select("SELECT * FROM product_work_spec_version WHERE product_id = #{productId} AND deleted = 0 "
            + "AND status IN ('DRAFT','PENDING') AND id > #{afterId} ORDER BY id DESC LIMIT 1")
    ProductWorkSpecVersion selectNewerUnpublished(@Param("productId") Long productId,
                                                  @Param("afterId") Long afterId);

    /** 列表批量取每个产品最新已发布版本，避免逐产品查询。 */
    @Select("""
            <script>
            SELECT * FROM (
              SELECT v.*, ROW_NUMBER() OVER (PARTITION BY v.product_id ORDER BY v.published_at DESC, v.id DESC) AS rn
              FROM product_work_spec_version v
              WHERE v.deleted = 0 AND v.status = 'PUBLISHED' AND v.product_id IN
              <foreach collection="productIds" item="id" open="(" separator="," close=")">#{id}</foreach>
            ) t
            WHERE t.rn = 1
            </script>
            """)
    List<ProductWorkSpecVersion> selectLatestPublishedBatch(@Param("productIds") List<Long> productIds);

    /** 列表批量统计每个产品已发布版本总数（一次 GROUP BY）。 */
    @Select("""
            <script>
            SELECT product_id AS productId, COUNT(*) AS versionCount
            FROM product_work_spec_version
            WHERE deleted = 0 AND status = 'PUBLISHED' AND product_id IN
            <foreach collection="productIds" item="id" open="(" separator="," close=")">#{id}</foreach>
            GROUP BY product_id
            </script>
            """)
    List<java.util.Map<String, Object>> countPublishedByProductIds(@Param("productIds") List<Long> productIds);

    /** 按产出身份取最新已发布版本；历史空 output 列按 PRODUCT/product_id 兼容。 */
    @Select("SELECT * FROM product_work_spec_version WHERE deleted = 0 AND status = 'PUBLISHED' "
            + "AND COALESCE(output_type,'PRODUCT') = #{outputType} "
            + "AND COALESCE(output_id, product_id) = #{outputId} ORDER BY published_at DESC, id DESC LIMIT 1")
    ProductWorkSpecVersion selectLatestPublishedByOutput(@Param("outputType") String outputType,
                                                          @Param("outputId") Long outputId);

    /** 某产品的全部发布版本（新→旧） */
    @Select("SELECT * FROM product_work_spec_version WHERE product_id = #{productId} AND deleted = 0 "
            + "ORDER BY id DESC")
    List<ProductWorkSpecVersion> selectByProductId(@Param("productId") Long productId);
}
