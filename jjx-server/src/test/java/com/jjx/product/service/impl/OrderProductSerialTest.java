package com.jjx.product.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.jjx.common.exception.BusinessException;
import com.jjx.product.domain.entity.Product;
import com.jjx.product.mapper.ProductMapper;
import com.jjx.sales.domain.entity.SalesCustomer;
import com.jjx.sales.mapper.CustomerMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class OrderProductSerialTest {
    ProductServiceImpl service;
    ProductMapper products;

    @BeforeEach void setup() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "serial"), Product.class);
        products = mock(ProductMapper.class);
        CustomerMapper customers = mock(CustomerMapper.class);
        SalesCustomer customer = new SalesCustomer();
        customer.setCustomerId(7L); customer.setCustomerShortName("YL");
        when(customers.selectById(7L)).thenReturn(customer);
        Product existing = new Product(); existing.setProductCode("YL-001-MEOO");
        when(products.selectList(any())).thenReturn(List.of(existing));
        service = mock(ProductServiceImpl.class, CALLS_REAL_METHODS);
        ReflectionTestUtils.setField(service, "productMapper", products);
        ReflectionTestUtils.setField(service, "salesCustomerMapper", customers);
    }

    @Test void assignsInRowOrderSkippingExistingAndAllLockedSerialsWithoutWriting() {
        assertEquals(List.of("005", "002", "003"), service.previewOrderSerials(7L, Arrays.asList("5", null, "")));
        assertEquals(List.of("002", "003", "005"), service.previewOrderSerials(7L, Arrays.asList(null, "", "005")));
        verify(products, never()).insert(any(Product.class));
    }

    @Test void rejectsExistingMachineEvenWithDifferentStructure() {
        assertTrue(assertThrows(BusinessException.class,
                () -> service.previewOrderSerials(7L, List.of("001"))).getMessage().contains("YL-001"));
    }

    @Test void rejectsSameOrderLockedDuplicatesAfterNormalization() {
        assertTrue(assertThrows(BusinessException.class,
                () -> service.previewOrderSerials(7L, List.of("5", "005"))).getMessage().contains("重复"));
    }

    @Test void recognizesLegacyCodesAndDoesNotConsumeAnotherCustomersSerials() {
        Product legacy = new Product(); legacy.setProductCode("YL002MEOO");
        Product other = new Product(); other.setProductCode("YLA-003-MEOO");
        when(products.selectList(any())).thenReturn(List.of(legacy, other));
        assertEquals(List.of("001", "003"), service.previewOrderSerials(7L, List.of("", "")));
    }

    @Test void rejectsInvalidSerialRatherThanReturningAPreview() {
        assertThrows(BusinessException.class, () -> service.previewOrderSerials(7L, List.of("abc")));
        assertThrows(BusinessException.class, () -> service.previewOrderSerials(7L, List.of("10000")));
    }
}
