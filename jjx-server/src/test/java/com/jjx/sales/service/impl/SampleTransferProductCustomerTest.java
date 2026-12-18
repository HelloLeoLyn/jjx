package com.jjx.sales.service.impl;

import com.jjx.common.exception.BusinessException;
import com.jjx.product.domain.entity.Product;
import com.jjx.product.mapper.ProductMapper;
import com.jjx.product.service.IProductService;
import com.jjx.sales.domain.entity.SalesOrder;
import com.jjx.sales.domain.vo.SalesOrderProductVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

/** 样品转产兜底建档的模拟持久层回归；不代表真实业务库或浏览器验证。 */
class SampleTransferProductCustomerTest {
    private ProductMapper products;
    private IProductService productService;
    private SampleOrderServiceImpl service;

    @BeforeEach
    void setup() {
        products = mock(ProductMapper.class);
        productService = mock(IProductService.class);
        service = mock(SampleOrderServiceImpl.class, CALLS_REAL_METHODS);
        ReflectionTestUtils.setField(service, "productMapper", products);
        ReflectionTestUtils.setField(service, "productService", productService);
        when(products.insert(any(Product.class))).thenAnswer(call -> {
            Product p = call.getArgument(0);
            p.setProductId(5L);
            return 1;
        });
    }

    @Test
    void fallbackProductCarriesCustomerIdAndArchiveName() {
        when(productService.requireCustomerName(17L)).thenReturn("友隆");

        Product product = invoke(sampleOrder(17L), "YL-001-MEOO");

        assertNotNull(product);
        assertEquals(5L, product.getProductId());
        assertEquals("YL-001-MEOO", product.getProductCode());
        assertEquals(17L, product.getCustomerId());
        assertEquals("友隆", product.getCustomerName());
        assertEquals(2, product.getProductStatus());
        verify(products).insert(product);
    }

    @Test
    void fallbackProductRejectsMissingCustomerAndDoesNotWriteEmptyName() {
        BusinessException missing = assertThrows(BusinessException.class,
                () -> invoke(sampleOrder(null), "YL-001-MEOO"));
        assertTrue(missing.getMessage().contains("缺少客户"));
        verify(productService, never()).requireCustomerName(anyLong());

        when(productService.requireCustomerName(17L)).thenReturn(" ");
        BusinessException unnamed = assertThrows(BusinessException.class,
                () -> invoke(sampleOrder(17L), "YL-001-MEOO"));
        assertTrue(unnamed.getMessage().contains("客户档案缺少客户名称"));
        verify(products, never()).insert(any(Product.class));
    }

    private Product invoke(SalesOrder sampleOrder, String code) {
        SalesOrderProductVO row = new SalesOrderProductVO();
        row.setProductCode(code);
        row.setProductName(code);
        row.setUnit("PCS");
        return ReflectionTestUtils.invokeMethod(service, "createTransferProduct", row, sampleOrder);
    }

    private SalesOrder sampleOrder(Long customerId) {
        SalesOrder order = new SalesOrder();
        order.setCustomerId(customerId);
        return order;
    }
}
