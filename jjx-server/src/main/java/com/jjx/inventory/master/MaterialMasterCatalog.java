package com.jjx.inventory.master;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.enums.StatusEnum;
import com.jjx.common.exception.BusinessException;
import com.jjx.inventory.domain.InventoryMaterialCategory;
import com.jjx.inventory.mapper.InventoryMaterialCategoryMapper;
import com.jjx.system.domain.entity.SysDictItem;
import com.jjx.system.mapper.SysDictItemMapper;
import com.jjx.system.mapper.SysDictMapper;
import com.jjx.system.domain.entity.SysDict;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.util.*;

@Service
@RequiredArgsConstructor
public class MaterialMasterCatalog {
    private final InventoryMaterialCategoryMapper categoryMapper;
    private final AttributeTemplateMapper templateMapper;
    private final SysDictItemMapper dictMapper;
    private final SysDictMapper dictTypeMapper;
    private final ObjectMapper objectMapper;

    public static final Map<String, String> ROOT_TYPES = Map.of("RAW", "R", "SEMI", "S", "FINISHED", "F", "RAW_INK", "I");
    public static final List<String> DICTIONARIES = List.of("material_meta", "form", "color", "unit", "brand");

    public record Category(Long categoryId, String categoryCode, String categoryName, Long parentId,
                           int categoryLevel, String materialType, String pathName, boolean selectable, Integer sortOrder, Integer status,
                           String modelPrefix, boolean colorMulti) {
        public Category(Long categoryId, String categoryCode, String categoryName, Long parentId,
                        int categoryLevel, String materialType, String pathName, boolean selectable,
                        Integer sortOrder, Integer status) {
            this(categoryId, categoryCode, categoryName, parentId, categoryLevel, materialType, pathName,
                    selectable, sortOrder, status, null, false);
        }
        public Category(Long categoryId, String categoryCode, String categoryName, Long parentId,
                        int categoryLevel, String materialType, String pathName, boolean selectable,
                        Integer sortOrder, Integer status, String modelPrefix) {
            this(categoryId, categoryCode, categoryName, parentId, categoryLevel, materialType, pathName,
                    selectable, sortOrder, status, modelPrefix, false);
        }
    }
    public record Configuration(Category category, List<Category> path, InventoryAttributeTemplate template,
                                MaterialAttributeSchema schema) { }
    public record DictionaryOption(String code, String label) { }

    public List<InventoryMaterialCategory> allCategories() {
        return categoryMapper.selectList(new LambdaQueryWrapper<InventoryMaterialCategory>()
                .orderByAsc(InventoryMaterialCategory::getSortOrder, InventoryMaterialCategory::getCategoryId));
    }

    public List<Category> categories() {
        return categories(false);
    }

    public List<Category> categories(boolean includeDisabled) {
        List<InventoryMaterialCategory> all = allCategories();
        Map<Long, InventoryMaterialCategory> byId = new HashMap<>();
        all.forEach(c -> byId.put(c.getCategoryId(), c));
        Set<Long> templateCategories = new HashSet<>();
        templateMapper.selectList(new LambdaQueryWrapper<InventoryAttributeTemplate>()
                .eq(InventoryAttributeTemplate::getStatus, StatusEnum.NORMAL.getCode()))
                .forEach(t -> templateCategories.add(t.getCategoryId()));
        List<Category> result = new ArrayList<>();
        List<String> resultKeys = new ArrayList<>();
        for (InventoryMaterialCategory category : all) {
            List<InventoryMaterialCategory> path = path(category.getCategoryId(), byId, false);
            if (path.isEmpty() || !includeDisabled && path.stream().anyMatch(c -> !enabled(c))) continue;
            boolean leaf = all.stream().noneMatch(c -> Objects.equals(category.getCategoryId(), c.getParentId()));
            result.add(toCategory(category, path, leaf && templateCategories.contains(category.getCategoryId())));
            resultKeys.add(treeKey(path));
        }
        // 按分类树序返回：一级 sort → 二级 sort → 末级 sort → id（dev-20261030-009）
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < result.size(); i++) order.add(i);
        order.sort(Comparator.comparing(resultKeys::get));
        List<Category> sorted = new ArrayList<>();
        for (Integer index : order) sorted.add(result.get(index));
        return sorted;
    }

    /** 树序遍历键：把每一级的 (sortOrder, id) 拼成可比较字符串，保证同级按设置序号、再按 id。 */
    private static String treeKey(List<InventoryMaterialCategory> path) {
        StringBuilder key = new StringBuilder();
        for (InventoryMaterialCategory node : path) {
            int sort = node.getSortOrder() == null ? Integer.MAX_VALUE : node.getSortOrder();
            key.append(String.format("%010d#%010d;", sort, node.getCategoryId()));
        }
        return key.toString();
    }

    public Configuration configuration(Long categoryId) {
        return configuration(categoryId, true);
    }

    /** 保存/重算允许尚未绑定模板的分类；分类路径校验仍然保留。 */
    public Configuration optionalConfiguration(Long categoryId) {
        return categoryId == null ? null : configuration(categoryId, false);
    }

    /** 命名重算不重新判定分类合法性；没有绑定模板的历史分类仍可保留原规格。 */
    public MaterialAttributeSchema specificationSchema(Long categoryId) {
        if (categoryId == null) return null;
        InventoryAttributeTemplate template = templateMapper.selectOne(new LambdaQueryWrapper<InventoryAttributeTemplate>()
                .eq(InventoryAttributeTemplate::getCategoryId, categoryId));
        return template == null || !StatusEnum.NORMAL.getCode().equals(template.getStatus())
                ? null : MaterialAttributeSchema.parse(template.getAttributeSchema(), objectMapper);
    }

    private Configuration configuration(Long categoryId, boolean requireTemplate) {
        Map<Long, InventoryMaterialCategory> byId = new HashMap<>();
        allCategories().forEach(c -> byId.put(c.getCategoryId(), c));
        List<InventoryMaterialCategory> path = path(categoryId, byId, true);
        if (path.stream().anyMatch(c -> !enabled(c))) throw new BusinessException("分类或上级分类已停用");
        if (byId.values().stream().anyMatch(c -> Objects.equals(categoryId, c.getParentId()))) throw new BusinessException("请选择末级品类");
        InventoryAttributeTemplate template = templateMapper.selectOne(new LambdaQueryWrapper<InventoryAttributeTemplate>()
                .eq(InventoryAttributeTemplate::getCategoryId, categoryId));
        if (template == null || !StatusEnum.NORMAL.getCode().equals(template.getStatus())) {
            if (requireTemplate) throw new BusinessException("该品类尚未配置启用的属性模板");
            return null;
        }
        MaterialAttributeSchema schema = MaterialAttributeSchema.parse(template.getAttributeSchema(), objectMapper);
        List<Category> ancestors = new ArrayList<>();
        for (int i = 0; i < path.size(); i++) ancestors.add(toCategory(path.get(i), path.subList(0, i + 1), i == path.size() - 1));
        return new Configuration(ancestors.get(ancestors.size() - 1), ancestors, template, schema);
    }

    private List<InventoryMaterialCategory> path(Long id, Map<Long, InventoryMaterialCategory> byId, boolean required) {
        List<InventoryMaterialCategory> path = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        while (id != null && id != 0L) {
            InventoryMaterialCategory c = byId.get(id);
            // 2026-11-04 dev-20261104-008：层级上限由三级放到四级（电子元件/辅料 → LED/端子/塑体…）。
            if (c == null || !seen.add(id) || path.size() == 4) {
                if (required) throw new BusinessException("分类路径无效或超过四级");
                return List.of();
            }
            path.add(0, c);
            id = c.getParentId();
        }
        if (path.isEmpty() || !ROOT_TYPES.containsKey(path.get(0).getCategoryCode())) {
            if (required) throw new BusinessException("请选择新模型分类树内的品类");
            return List.of();
        }
        for (int i = 0; i < path.size(); i++) {
            if (!Integer.valueOf(i + 1).equals(path.get(i).getCategoryLevel())) {
                if (required) throw new BusinessException("分类层级与父子关系不一致");
                return List.of();
            }
        }
        return path;
    }

    private Category toCategory(InventoryMaterialCategory category, List<InventoryMaterialCategory> path, boolean selectable) {
        return new Category(category.getCategoryId(), category.getCategoryCode(), category.getCategoryName(), category.getParentId(),
                path.size(), ROOT_TYPES.get(path.get(0).getCategoryCode()),
                String.join(" / ", path.stream().map(InventoryMaterialCategory::getCategoryName).toList()), selectable,
                category.getSortOrder(), enabled(category) ? StatusEnum.NORMAL.getCode() : StatusEnum.DISABLE.getCode(),
                category.getModelPrefix(), "1".equals(category.getColorMulti()));
    }

    private static boolean enabled(InventoryMaterialCategory c) { return StatusEnum.NORMAL.getCode().toString().equals(c.getStatus()); }

    public Map<String, List<DictionaryOption>> dictionaries() {
        Map<String, List<DictionaryOption>> result = new LinkedHashMap<>();
        Set<String> active = new HashSet<>(dictTypeMapper.selectList(new LambdaQueryWrapper<SysDict>()
                .in(SysDict::getDictCode, DICTIONARIES).eq(SysDict::getIsActive, StatusEnum.NORMAL.getCode())
                .eq(SysDict::getTenantId, 1L)).stream().map(SysDict::getDictCode).toList());
        for (String code : DICTIONARIES) {
            if (!active.contains(code)) { result.put(code, List.of()); continue; }
            result.put(code, dictMapper.selectList(new LambdaQueryWrapper<SysDictItem>()
                    .eq(SysDictItem::getDictCode, code).eq(SysDictItem::getIsActive, StatusEnum.NORMAL.getCode())
                    .eq(SysDictItem::getTenantId, 1L).orderByAsc(SysDictItem::getSortOrder, SysDictItem::getItemId))
                    .stream().map(d -> new DictionaryOption(d.getItemValue(), d.getLabel())).toList());
        }
        return result;
    }

    public String dictionaryLabel(String dict, String code, boolean required) {
        if (code == null || code.isBlank()) {
            if (required) throw new BusinessException(dict + "不能为空");
            return "";
        }
        return dictionaries().getOrDefault(dict, List.of()).stream().filter(d -> code.equals(d.code()))
                .map(DictionaryOption::label).findFirst().orElseThrow(() -> new BusinessException("字典选项不存在或已停用：" + dict + "/" + code));
    }

    /**
     * 品牌缩写：取品牌字典项 ext_data 里的 abbr（dev-20261107-014）。
     * 未配置/解析失败返回 null，由调用方回落到品牌中文名；不改变 item_value 存量口径。
     */
    public String brandAbbreviation(String code) {
        if (code == null || code.isBlank()) return null;
        SysDictItem item = dictMapper.selectList(new LambdaQueryWrapper<SysDictItem>()
                .eq(SysDictItem::getDictCode, "brand").eq(SysDictItem::getItemValue, code)
                .eq(SysDictItem::getTenantId, 1L).last("LIMIT 1"))
                .stream().findFirst().orElse(null);
        if (item == null || item.getExtData() == null || item.getExtData().isBlank()) return null;
        try {
            var node = objectMapper.readTree(item.getExtData()).path("abbr");
            String abbr = node.isMissingNode() || node.isNull() ? null : node.asText();
            return abbr == null || abbr.isBlank() ? null : abbr.trim();
        } catch (Exception ignored) {
            return null;
        }
    }
}
