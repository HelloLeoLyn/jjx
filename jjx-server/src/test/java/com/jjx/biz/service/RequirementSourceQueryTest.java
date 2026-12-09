package com.jjx.biz.service;

import com.jjx.sales.domain.entity.SalesOrderProduct;
import com.jjx.sales.domain.entity.SalesQuotationItem;
import com.jjx.sales.domain.entity.SalesSampleOrder;
import com.jjx.sales.mapper.SalesOrderProductMapper;
import com.jjx.sales.mapper.SalesQuotationItemMapper;
import com.jjx.sales.mapper.SalesSampleOrderMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 来源单 → 产品解析（dev-20261209-004）：只做单表查询，多产品留空。
 */
@ExtendWith(MockitoExtension.class)
class RequirementSourceQueryTest {

    @Mock JdbcTemplate jdbc;
    @Mock SalesSampleOrderMapper sampleOrderMapper;
    @Mock SalesOrderProductMapper orderProductMapper;
    @Mock SalesQuotationItemMapper quotationItemMapper;

    @InjectMocks RequirementSourceQuery query;

    private SalesOrderProduct orderProduct(Long productId) {
        SalesOrderProduct row = new SalesOrderProduct();
        row.setProductId(productId);
        return row;
    }

    private SalesQuotationItem quotationItem(Long productId) {
        SalesQuotationItem row = new SalesQuotationItem();
        row.setProductId(productId);
        return row;
    }

    @Test
    void productSourceRowsCarryTheirOwnProductId() {
        when(jdbc.queryForList(any(String.class), any(Object[].class)))
                .thenReturn(List.of(new java.util.HashMap<>(java.util.Map.of("id", 5L, "no", "P-1"))));
        java.util.List<java.util.Map<String, Object>> rows = query.search("product", "P");
        assertEquals(5L, ((Number) rows.get(0).get("product_id")).longValue());
    }

    @Test
    void productSourceUsesBizIdDirectly() {
        assertEquals(Long.valueOf(77L), query.resolveProductId("product", 77L));
        verifyNoInteractions(sampleOrderMapper, orderProductMapper, quotationItemMapper);
    }

    @Test
    void sampleOrderSourceReadsProductIdByOrderId() {
        SalesSampleOrder sample = new SalesSampleOrder();
        sample.setProductId(31L);
        when(sampleOrderMapper.selectList(any())).thenReturn(List.of(sample));

        assertEquals(Long.valueOf(31L), query.resolveProductId("sample_order", 9L));
    }

    @Test
    void sampleOrderSourceLeavesBlankWhenMultipleProducts() {
        SalesSampleOrder first = new SalesSampleOrder();
        first.setProductId(31L);
        SalesSampleOrder second = new SalesSampleOrder();
        second.setProductId(32L);
        when(sampleOrderMapper.selectList(any())).thenReturn(List.of(first, second));

        assertNull(query.resolveProductId("sample_order", 9L));
    }

    @Test
    void sampleOrderSourceReturnsNullWhenNotFound() {
        when(sampleOrderMapper.selectList(any())).thenReturn(List.of());

        assertNull(query.resolveProductId("sample_order", 9L));
    }

    @Test
    void salesOrderSourceReturnsProductWhenAllLinesShareOne() {
        when(orderProductMapper.selectList(any()))
                .thenReturn(List.of(orderProduct(11L), orderProduct(11L)));

        assertEquals(Long.valueOf(11L), query.resolveProductId("sales_order", 5L));
    }

    @Test
    void salesOrderSourceLeavesBlankWhenMultipleProducts() {
        when(orderProductMapper.selectList(any()))
                .thenReturn(List.of(orderProduct(11L), orderProduct(12L)));

        assertNull(query.resolveProductId("sales_order", 5L));
    }

    @Test
    void quotationSourceReturnsProductWhenAllLinesShareOne() {
        when(quotationItemMapper.selectList(any()))
                .thenReturn(List.of(quotationItem(21L), quotationItem(21L)));

        assertEquals(Long.valueOf(21L), query.resolveProductId("quotation", 6L));
    }

    @Test
    void quotationSourceLeavesBlankWhenMultipleProducts() {
        when(quotationItemMapper.selectList(any()))
                .thenReturn(List.of(quotationItem(21L), quotationItem(22L)));

        assertNull(query.resolveProductId("quotation", 6L));
    }

    @Test
    void nullOrUnknownSourceReturnsNullWithoutQuery() {
        assertNull(query.resolveProductId(null, 1L));
        assertNull(query.resolveProductId("product", null));
        assertNull(query.resolveProductId("unknown", 1L));
        verifyNoInteractions(sampleOrderMapper, orderProductMapper, quotationItemMapper);
    }
}
