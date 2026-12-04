package com.jjx.product.service.impl;

import com.jjx.product.domain.entity.Product;
import com.jjx.product.mapper.ProductMapper;
import com.jjx.product.service.ProductCodeGenerator;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.any;

class ProductCodeServiceTest {
    @Test void serialIncludesNewAndLegacyFormatsAndExactCustomer() {
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(
                new org.apache.ibatis.builder.MapperBuilderAssistant(new com.baomidou.mybatisplus.core.MybatisConfiguration(), "test"), Product.class);
        ProductMapper mapper = mock(ProductMapper.class);
        when(mapper.selectList(any())).thenReturn(List.of(product("YL1025PWOO"), product("YL-1026-PWOO"),
                product("YL-009PWOO"), product("YLA-9999-PWOO")));
        assertEquals("1027", new ProductCodeServiceImpl(mapper).nextSerial("YL"));
    }
    @Test void structuredAndLegacyCodesShareIdentity() {
        for (String code : List.of("YL1025PWOO", "YL-1025PWOO", "YL-1025-PWOO")) {
            assertEquals("YL-1025-PWOO", ProductCodeGenerator.normalizeStructuredCode(code));
            assertEquals("YL-1025", ProductCodeGenerator.machineModel(code));
        }
        assertNull(ProductCodeGenerator.normalizeStructuredCode("YL-1025-XXXX"));
        assertNull(ProductCodeGenerator.normalizeStructuredCode("YL1025-PWOO"));
    }
    @Test void downstreamCodesKeepEntireProductCodeAndVersion() {
        ProductCodeGenerator generator = new ProductCodeGenerator(null);
        assertEquals("BOM-YL-1025-PWOO-V1.0", generator.generateBomCode("YL1025PWOO", "V1.0"));
        assertEquals("ROUTE-YL-1025-PWOO-V1.0", generator.generateRouteCode("YL-1025-PWOO", "1.0"));
        assertEquals("INST-YL-1025-PWOO-SO-001-003", generator.generateInstanceCode("YL1025PWOO", "SO-001", 3));
        assertTrue(generator.validateProductCode("YL-1025-PWOO"));
        assertEquals(1025, generator.parseProductCode("YL-1025-PWOO").getSequence());
    }
    private Product product(String code) { Product p = new Product(); p.setProductCode(code); return p; }
}
