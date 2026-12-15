package com.jjx.product.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.domain.entity.EngineeringRoutingItem;
import com.jjx.product.domain.entity.Product;
import com.jjx.product.domain.entity.ProductWorkSpecItem;
import com.jjx.product.domain.entity.ProductWorkSpecVersion;
import com.jjx.product.domain.vo.ProductVo;
import com.jjx.product.mapper.EngineeringRoutingItemMapper;
import com.jjx.product.mapper.ProductMapper;
import com.jjx.product.mapper.ProductWorkSpecItemMapper;
import com.jjx.product.mapper.ProductWorkSpecMapper;
import com.jjx.product.mapper.ProductWorkSpecVersionMapper;
import com.jjx.system.mapper.SysAttachmentMapper;
import org.junit.jupiter.api.BeforeEach;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 列表筛选分页（任务码 dev-20261205-013）：制定状态/负责人/依据已变在后端过滤并分页。
 * 本测试为 Mock 下的口径核对，不代表页面运行态或生产库验证。
 */
class ProductWorkSpecFilterPageTest {

    private ProductWorkSpecVersionService service;
    private final ProductWorkSpecMapper specs = mock(ProductWorkSpecMapper.class);
    private final ProductMapper products = mock(ProductMapper.class);
    private final SysAttachmentMapper attachments = mock(SysAttachmentMapper.class);
    private final ProductWorkSpecVersionMapper versions = mock(ProductWorkSpecVersionMapper.class);
    private final ProductWorkSpecItemMapper items = mock(ProductWorkSpecItemMapper.class);
    private final EngineeringRoutingItemMapper routingItems = mock(EngineeringRoutingItemMapper.class);
    private final ObjectMapper json = new ObjectMapper();

    @BeforeEach
    void setUp() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "filter-page"), Product.class);
        service = new ProductWorkSpecVersionService(specs, products, attachments, versions, items,
                null, null, json, routingItems);
        when(attachments.selectList(any())).thenReturn(List.of());
        when(routingItems.selectList(any())).thenReturn(List.of());
        states = new ArrayList<>();
        states.add(state(1L, null, null, null, null));
        states.add(state(2L, 7L, "张三", null, null));
        states.add(state(3L, 7L, "张三", 10L, null));
        when(specs.candidateStates(any(), any(), any())).thenReturn(states);
        when(specs.countFilterPage(any(), any(), any(), any(), any()))
                .thenAnswer(call -> (long) matched(call.getArgument(4), call.getArgument(3)).size());
        when(specs.filterPageIds(any(), any(), any(), any(), any(), anyInt(), anyLong()))
                .thenAnswer(call -> {
                    List<Long> ids = matched(call.getArgument(4), call.getArgument(3));
                    int limit = call.getArgument(5);
                    long offset = call.getArgument(6);
                    return ids.subList((int) Math.min(offset, ids.size()),
                            (int) Math.min(offset + limit, ids.size()));
                });
        when(specs.filterPageCandidateIds(any(), any(), any(), any()))
                .thenAnswer(call -> matched(null, call.getArgument(3)));
        when(products.getProductFullPage(any(), any())).thenReturn(voPage());
    }

    private List<Map<String, Object>> states;

    private Map<String, Object> state(Long id, Long preparedById, String preparedByName,
                                      Long finalizedVersionId, Long pendingVersionId) {
        Map<String, Object> row = new HashMap<>();
        row.put("productId", id);
        row.put("preparedById", preparedById);
        row.put("preparedByName", preparedByName);
        row.put("finalizedVersionId", finalizedVersionId);
        row.put("pendingVersionId", pendingVersionId);
        row.put("pendingVersionNo", null);
        return row;
    }

    private List<Long> matched(Object status, Object ownerId) {
        return states.stream().filter(row -> ownerId == null
                        || (row.get("preparedById") instanceof Number number
                            && number.longValue() == ((Number) ownerId).longValue()))
                .filter(row -> status == null || statusMatches(String.valueOf(status), row))
                .map(row -> ((Number) row.get("productId")).longValue()).toList();
    }

    private boolean statusMatches(String status, Map<String, Object> row) {
        Object prepared = row.get("preparedById");
        Object finalized = row.get("finalizedVersionId");
        Object pending = row.get("pendingVersionId");
        return switch (status) {
            case "FINALIZED" -> finalized instanceof Number;
            case "PENDING_REVIEW" -> pending instanceof Number && !(finalized instanceof Number);
            case "PREPARING" -> prepared instanceof Number && !(finalized instanceof Number)
                    && !(pending instanceof Number);
            case "UNPREPARED" -> !(prepared instanceof Number) && !(finalized instanceof Number);
            default -> false;
        };
    }

    private Product product(Long productId) {
        Product product = new Product();
        product.setProductId(productId);
        return product;
    }

    private Page<ProductVo> voPage() {
        Page<ProductVo> page = new Page<>(1, 20);
        List<ProductVo> records = new ArrayList<>();
        for (long id = 1; id <= 3; id++) {
            ProductVo vo = new ProductVo();
            vo.setProductId(id);
            vo.setProductCode("P" + id);
            records.add(vo);
        }
        page.setRecords(records);
        page.setTotal(3);
        return page;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> page(String status, Long ownerId, int pageNum, int pageSize) {
        return service.filterPage(status, ownerId, null, null, null, pageNum, pageSize);
    }

    @SuppressWarnings("unchecked")
    private List<ProductVo> records(Map<String, Object> result) {
        return (List<ProductVo>) result.get("records");
    }

    @Test
    void draftStatesFilterByWorkSpecJson() {
        assertEquals(3, page(null, null, 1, 20).get("total"));
        assertEquals(List.of(1L), records(page("UNPREPARED", null, 1, 20)).stream()
                .map(ProductVo::getProductId).toList());
        assertEquals(List.of(2L), records(page("PREPARING", null, 1, 20)).stream()
                .map(ProductVo::getProductId).toList());
        assertEquals(List.of(3L), records(page("FINALIZED", null, 1, 20)).stream()
                .map(ProductVo::getProductId).toList());
    }

    @Test
    void ownerFilterOnlyReturnsAssignedProducts() {
        assertEquals(2, page(null, 7L, 1, 20).get("total"));
        assertEquals(0, page(null, 8L, 1, 20).get("total"));
    }

    @Test
    void pagingAppliesAfterFiltering() {
        Map<String, Object> result = page("FINALIZED", 7L, 2, 1);
        assertEquals(1, result.get("total"));
        assertEquals(0, records(result).size());
        result = page(null, 7L, 2, 1);
        assertEquals(2, result.get("total"));
        assertEquals(List.of(3L), records(result).stream().map(ProductVo::getProductId).toList());
    }

    @Test
    void basisChangedFilterUsesCurrentInUseVersion() {
        ProductWorkSpecVersion version = new ProductWorkSpecVersion();
        version.setId(10L);
        version.setProductId(3L);
        when(versions.selectLatestPublishedBatch(List.of(1L, 2L, 3L))).thenReturn(List.of(version));
        ProductWorkSpecItem spec = new ProductWorkSpecItem();
        spec.setResourceType("SPEC_JSON");
        spec.setSnapshotJson("{}");
        ProductWorkSpecItem bom = new ProductWorkSpecItem();
        bom.setResourceType("BOM");
        bom.setSnapshotJson("{\"bomId\":5,\"bomVersion\":\"V1.0\"}");
        when(items.selectByVersionIds(List.of(10L))).thenReturn(List.of(spec, bom));
        Product current = product(3L);
        current.setCurrentBomId(6L);
        current.setCurrentBomVersion("V1.1");
        when(products.selectBatchIds(any())).thenReturn(List.of(current));

        Map<String, Object> result = page("BASIS_CHANGED", null, 1, 20);

        assertEquals(1, result.get("total"));
        assertEquals(List.of(3L), records(result).stream().map(ProductVo::getProductId).toList());
    }

    @Test
    void filterPageUsesSqlProjectionAndFilteredPaging() {
        page("FINALIZED", 7L, 1, 20);

        verify(specs).candidateStates(null, null, null);
        verify(specs).countFilterPage(null, null, null, 7L, "FINALIZED");
        verify(specs).filterPageIds(null, null, null, 7L, "FINALIZED", 20, 0L);
        verify(specs, never()).readBatch(any());
        verify(products, never()).selectList(any());
    }

    @Test
    void unknownStatusIsRejected() {
        BusinessException error = assertThrows(BusinessException.class,
                () -> service.filterPage("NOPE", null, null, null, null, 1, 20));
        assertTrue(error.getMessage().contains("不支持的制定状态"));
    }

    @Test
    void responseCarriesOwnerCandidates() {
        Map<String, Object> result = page(null, null, 1, 20);
        Object owners = result.get("owners");
        assertTrue(owners instanceof List<?>);
        assertEquals(1, ((List<?>) owners).size());
        assertEquals(7L, ((Map<?, ?>) ((List<?>) owners).get(0)).get("id"));
    }
}
