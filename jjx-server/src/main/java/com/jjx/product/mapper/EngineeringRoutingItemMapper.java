package com.jjx.product.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.jjx.engineering.domain.entity.EngineeringRoutingItem;
import com.jjx.product.domain.vo.EngineeringRoutingItemVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface EngineeringRoutingItemMapper extends BaseMapper<EngineeringRoutingItem> {

    /** 与路线列表相同的路线集合；入口要求 routing:view，当前路线列表无行级数据过滤。
     * 只读取根行 remark，子行仅用于计算标准工序 ID 集合。结果聚合后限制十条。
     */
    @Select("SELECT TRIM(i.remark) AS suggestion FROM engineering_routing_item i "
            + "JOIN engineering_routing r ON r.routing_id = i.routing_id "
            + "LEFT JOIN (SELECT parent_id, GROUP_CONCAT(DISTINCT process_id ORDER BY process_id SEPARATOR ',') AS process_key "
            + "FROM engineering_routing_item WHERE parent_id IS NOT NULL GROUP BY parent_id) c ON c.parent_id = i.detail_id "
            + "WHERE i.parent_id IS NULL AND COALESCE(i.process_category, '') = #{category} "
            + "AND COALESCE(i.major_category, 'ASSEMBLY') = 'ASSEMBLY' "
            + "AND TRIM(COALESCE(i.remark, '')) != '' "
            + "AND LOCATE(LOWER(#{keyword}), LOWER(TRIM(i.remark))) > 0 "
            + "GROUP BY TRIM(i.remark) "
            + "ORDER BY MAX(CASE WHEN #{processKey} != '' AND "
            + "COALESCE(c.process_key, CAST(i.process_id AS CHAR), '') = #{processKey} THEN 1 ELSE 0 END) DESC, "
            + "COUNT(*) DESC, MAX(COALESCE(i.update_time, i.create_time, r.update_time, r.create_time)) DESC, suggestion ASC LIMIT 10")
    List<String> selectRemarkSuggestions(@Param("category") String category,
                                        @Param("processKey") String processKey,
                                        @Param("keyword") String keyword);

    /**
     * 根据路线ID查询明细（按组 + 工序顺序排序；子件跟随其父工序）
     * dev-20260929-027：process_order 是「组内序号」（历史档案按 面板/上线/下线 分组各自从 1），
     * 故排序键为 (workflow_seq, 组内序号)；子件 process_order 为 NULL，取其父行的序号落在父行之后，
     * 同一父行下再按 group_order 排子件。
     * 手写SELECT显式将detail_id映射itemId，保证父子匹配及后续复制读取真实明细ID。
     */
    @Select("SELECT i.*, i.detail_id AS item_id FROM engineering_routing_item i "
            + "LEFT JOIN engineering_routing_item pr ON pr.detail_id = i.parent_id "
            + "WHERE i.routing_id = #{routingId} "
            + "ORDER BY i.workflow_seq, COALESCE(pr.process_order, i.process_order), COALESCE(i.group_order, 0), i.detail_id")
    List<EngineeringRoutingItem> selectByRoutingId(@Param("routingId") Long routingId);

    @Select("SELECT " +
            "i.detail_id AS item_id, i.routing_id, i.process_order, " +
            "i.workflow_seq, " +
            "i.custom_labor_hours, i.custom_machine_hours, " +
            "i.custom_process_params, i.description, i.work_instruction, i.remark, " +
            "i.create_time, i.update_time, " +
            "i.major_category, " +
            "i.group_id, i.group_order, i.group_name, " +
            "i.parent_id, " +
            "i.index_number, i.precondition, i.precondition_display, i.is_optional, " +
            // P08（dev-20261125-014）：印刷工序绑定的图案版本，读回图案编号与版本号
            "i.artwork_version_id, i.film_id, i.film_style_json, a.artwork_no AS artwork_no, a.name AS artwork_name, av.version_no AS artwork_version_no, " +
            "i.default_plate_id, i.print_requirements, dp.plate_no AS default_plate_no, df.frame_no AS default_frame_no, " +
            // 2026-08-12：印刷等自定义工序名称冗余在 i.process_name（COALESCE 兑底）
            "p.process_id, p.process_code, COALESCE(p.process_name, i.process_name) AS process_name, " +
            // 路线明细的 process_category 表示面板/上线/下线分组，不能被标准工序自身类别覆盖。
            "p.process_type, i.process_category AS process_category, " +
            "p.standard_labor_hours, p.standard_machine_hours, " +
            "p.equipment_type, p.skill_requirement, " +
            "p.is_enabled, p.display_order, p.icon, p.has_index, p.has_work_instruction " +
            "FROM engineering_routing_item i " +
            "LEFT JOIN engineering_standard_process p ON i.process_id = p.process_id " +
            "LEFT JOIN print_artwork_version av ON av.version_id = i.artwork_version_id " +
            "LEFT JOIN print_artwork a ON a.artwork_id = av.artwork_id " +
            "LEFT JOIN engineering_screen_plate dp ON dp.plate_id = i.default_plate_id " +
            "LEFT JOIN engineering_screen_frame df ON df.frame_id = dp.frame_id " +
            "LEFT JOIN engineering_routing_item pr ON pr.detail_id = i.parent_id " +
            "WHERE i.routing_id = #{routingId} " +
            // dev-20260929-027：先按组（workflow_seq），组内按工序序号；子件取父行序号跟随父行（子件 group_order 排其后）
            "ORDER BY i.workflow_seq, COALESCE(pr.process_order, i.process_order), COALESCE(i.group_order, 0), i.detail_id")
    List<EngineeringRoutingItemVO> selectVOsByRoutingId(@Param("routingId") Long routingId);

    /**
     * 删除路线的所有明细
     */
    @Select("DELETE FROM engineering_routing_item WHERE routing_id = #{routingId}")
    void deleteByRoutingId(@Param("routingId") Long routingId);
}
