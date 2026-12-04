package com.jjx.product.service.impl;

import com.jjx.common.exception.BusinessException;
import com.jjx.product.domain.entity.Product;
import com.jjx.product.mapper.ProductMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.any;

class ProductServiceImplTest {
    private ProductMapper mapper;
    private ProductServiceImpl service;
    @BeforeEach void setup() {
        mapper = mock(ProductMapper.class);
        service = mock(ProductServiceImpl.class, CALLS_REAL_METHODS);
        ReflectionTestUtils.setField(service, "productMapper", mapper);
    }
    @Test void newCodeCanonicalizesAndIgnoresClientMachineModel() {
        Product p = product("YL1025PWOO", "产品甲"); p.setMachineModel("伪造");
        service.prepareIdentity(p);
        assertEquals("YL-1025-PWOO", p.getProductCode()); assertEquals("YL-1025", p.getMachineModel());
    }
    @Test void sameMachineModelWithDifferentStructureIsRejectedWithOccupant() {
        when(mapper.selectOne(any())).thenReturn(product("YL-1025-PWOO", "占用产品"));
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.prepareIdentity(product("YL-1025-MEOO", "新产品")));
        assertTrue(e.getMessage().contains("YL-1025-PWOO")); assertTrue(e.getMessage().contains("占用产品"));
    }
    @Test void invalidNewCodeRejectedAndUnparseableHistoricalCodePreserved() {
        assertThrows(BusinessException.class, () -> service.prepareIdentity(product("UNKNOWN", "新产品")));
        Product p = product("UNKNOWN", "旧产品"); p.setProductId(1L);
        when(mapper.selectById(1L)).thenReturn(p);
        service.prepareIdentity(p); assertNull(p.getMachineModel());
    }
    @Test void backendFillGeneratesHyphenatedCodeForManualSerial() {
        com.jjx.sales.mapper.CustomerMapper customers = mock(com.jjx.sales.mapper.CustomerMapper.class);
        com.jjx.sales.domain.entity.SalesCustomer customer = new com.jjx.sales.domain.entity.SalesCustomer();
        customer.setCustomerShortName("YL");
        when(customers.selectById(7L)).thenReturn(customer);
        ReflectionTestUtils.setField(service, "salesCustomerMapper", customers);
        com.jjx.product.domain.dto.ProductDTO dto = new com.jjx.product.domain.dto.ProductDTO();
        dto.setCustomerId(7L); dto.setSerialNo("1025");
        dto.setPanelType("P"); dto.setPanelFeature("W"); dto.setCircuitType("O"); dto.setCircuitFeature("O");
        ReflectionTestUtils.invokeMethod(service, "fillProductCodeIfAbsent", dto);
        assertEquals("YL-1025-PWOO", dto.getProductCode());
    }
    @Test void editRecomputesMachineModelAndExcludesCurrentProduct() {
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(
                new org.apache.ibatis.builder.MapperBuilderAssistant(new com.baomidou.mybatisplus.core.MybatisConfiguration(), "test"), Product.class);
        Product p = product("YL-1026-PWOO", "产品甲"); p.setProductId(1L); p.setMachineModel("YL-1025");
        service.prepareIdentity(p);
        assertEquals("YL-1026", p.getMachineModel());
        org.mockito.ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.Wrapper<Product>> captor =
                org.mockito.ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.Wrapper.class);
        verify(mapper).selectOne(captor.capture());
        assertTrue(captor.getValue().getSqlSegment().contains("product_id <>"));
    }
    private Product product(String code, String name) { Product p = new Product(); p.setProductCode(code); p.setProductName(name); return p; }
}
