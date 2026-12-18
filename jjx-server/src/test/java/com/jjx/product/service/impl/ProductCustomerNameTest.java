package com.jjx.product.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.jjx.common.exception.BusinessException;
import com.jjx.product.domain.dto.ProductDTO;
import com.jjx.product.domain.entity.Product;
import com.jjx.product.mapper.ProductMapper;
import com.jjx.product.service.ProductDraftFactory;
import com.jjx.sales.domain.entity.SalesCustomer;
import com.jjx.sales.mapper.CustomerMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

/** 模拟持久层的服务层回归；不代表真实业务库或浏览器验证。 */
class ProductCustomerNameTest {
    private ProductMapper products;
    private CustomerMapper customers;
    private ProductServiceImpl service;

    @BeforeEach
    void setup() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "customer-name-product"), Product.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "customer-name-customer"), SalesCustomer.class);
        products = mock(ProductMapper.class);
        customers = mock(CustomerMapper.class);
        service = mock(ProductServiceImpl.class, CALLS_REAL_METHODS);
        ReflectionTestUtils.setField(service, "productMapper", products);
        ReflectionTestUtils.setField(service, "baseMapper", products);
        ReflectionTestUtils.setField(service, "salesCustomerMapper", customers);
        when(products.selectCount(any())).thenReturn(0L);
        when(products.selectList(any())).thenReturn(List.of());
        when(products.updateById(any(Product.class))).thenReturn(1);
        when(products.insert(any(Product.class))).thenAnswer(call -> {
            Product p = call.getArgument(0);
            p.setProductId(5L);
            return 1;
        });
    }

    @Test
    void addProductUsesCustomerArchiveNameInsteadOfStaleInput() {
        when(customers.selectById(17L)).thenReturn(customer(17L, "友隆", "YL"));
        when(products.selectOne(any())).thenReturn(null);
        ProductDTO dto = new ProductDTO();
        dto.setProductCode("YL-001-MEOO");
        dto.setProductName("YL-001-MEOO");
        dto.setCustomerId(17L);
        dto.setCustomerName("某旧名称");

        service.addProduct(dto);

        ArgumentCaptor<Product> captor = ArgumentCaptor.forClass(Product.class);
        verify(products).insert(captor.capture());
        assertEquals(17L, captor.getValue().getCustomerId());
        assertEquals("友隆", captor.getValue().getCustomerName());
        assertEquals("友隆", dto.getCustomerName());
    }

    @Test
    void addProductRejectsMissingCustomerOrMissingCustomerName() {
        ProductDTO dto = new ProductDTO();
        dto.setProductCode("YL-001-MEOO");
        dto.setProductName("YL-001-MEOO");
        dto.setCustomerId(17L);

        when(customers.selectById(17L)).thenReturn(null);
        BusinessException missing = assertThrows(BusinessException.class, () -> service.addProduct(dto));
        assertTrue(missing.getMessage().contains("客户不存在"));
        assertTrue(missing.getMessage().contains("17"));

        when(customers.selectById(17L)).thenReturn(customer(17L, " ", "YL"));
        BusinessException unnamed = assertThrows(BusinessException.class, () -> service.addProduct(dto));
        assertTrue(unnamed.getMessage().contains("客户档案缺少客户名称"));
        verify(products, never()).insert(any(Product.class));
    }

    @Test
    void updateByIdFillsBlankNameAndKeepsExistingCustomerName() {
        when(customers.selectById(17L)).thenReturn(customer(17L, "友隆", "YL"));
        Product blank = new Product();
        blank.setProductId(5L);
        blank.setCustomerId(17L);

        service.updateById(blank);

        ArgumentCaptor<Product> filled = ArgumentCaptor.forClass(Product.class);
        verify(products).updateById(filled.capture());
        assertEquals("友隆", filled.getValue().getCustomerName());

        clearInvocations(products, customers);
        Product named = new Product();
        named.setProductId(5L);
        named.setCustomerId(17L);
        named.setCustomerName("友隆");
        service.updateById(named);
        ArgumentCaptor<Product> kept = ArgumentCaptor.forClass(Product.class);
        verify(products).updateById(kept.capture());
        assertEquals("友隆", kept.getValue().getCustomerName());
        verify(customers, never()).selectById(anyLong());
    }

    @Test
    void ensureDraftProductWritesCustomerIdAndNameForNewProduct() {
        when(customers.selectById(17L)).thenReturn(customer(17L, "友隆", "YL"));
        when(products.selectOne(any())).thenReturn(null);

        Long id = service.ensureDraftProduct("YL-001-MEOO", "YL-001-MEOO", "PCS", "sales_order", 17L,
                "001", "M", "E", "O", "O");

        assertEquals(5L, id);
        ArgumentCaptor<Product> captor = ArgumentCaptor.forClass(Product.class);
        verify(products).insert(captor.capture());
        assertEquals(17L, captor.getValue().getCustomerId());
        assertEquals("友隆", captor.getValue().getCustomerName());
    }

    @Test
    void ensureDraftProductBackfillsBlankNameIdempotently() {
        when(customers.selectById(17L)).thenReturn(customer(17L, "友隆", "YL"));
        Product existing = draftProduct(5L, 17L, null, 1);
        when(products.selectOne(any())).thenReturn(existing);

        Long id = service.ensureDraftProduct("YL-001-MEOO", null, "PCS", "sales_order", 17L);

        assertEquals(5L, id);
        ArgumentCaptor<Product> captor = ArgumentCaptor.forClass(Product.class);
        verify(products).updateById(captor.capture());
        assertEquals(5L, captor.getValue().getProductId());
        assertEquals("友隆", captor.getValue().getCustomerName());
        assertNull(captor.getValue().getCustomerId(), "历史补名不得改动客户归属");
        verify(products, never()).insert(any(Product.class));

        clearInvocations(products);
        existing.setCustomerName("友隆");
        assertEquals(5L, service.ensureDraftProduct("YL-001-MEOO", null, "PCS", "sales_order", 17L));
        verify(products, never()).updateById(any(Product.class));
    }

    @Test
    void ensureDraftProductRejectsOwnershipConflictAndUnassignedNonDraft() {
        when(customers.selectById(17L)).thenReturn(customer(17L, "友隆", "YL"));
        when(products.selectOne(any())).thenReturn(draftProduct(5L, 18L, "其他客户", 1));
        BusinessException conflict = assertThrows(BusinessException.class,
                () -> service.ensureDraftProduct("YL-001-MEOO", null, "PCS", "sales_order", 17L));
        assertTrue(conflict.getMessage().contains("其他客户"));

        when(products.selectOne(any())).thenReturn(draftProduct(5L, null, null, 2));
        BusinessException unassigned = assertThrows(BusinessException.class,
                () -> service.ensureDraftProduct("YL-001-MEOO", null, "PCS", "sales_order", 17L));
        assertTrue(unassigned.getMessage().contains("未归属当前客户"));
        verify(products, never()).updateById(any(Product.class));
    }

    @Test
    void allocateOrderDraftSerialsCarriesCustomerNameBeforeAddProduct() {
        when(customers.selectById(17L)).thenReturn(customer(17L, "友隆", "YL"));
        when(customers.selectOne(any())).thenReturn(customer(17L, "友隆", "YL"));
        when(products.selectOne(any())).thenReturn(null);
        ProductDTO input = new ProductDTO();
        ProductDTO draft = ProductDraftFactory.fromForm(17L, input, "YL-001-MEOO", null, "PCS", null,
                "M", "E", "O", "O");
        List<ProductDTO> drafts = new ArrayList<>(List.of(draft));

        service.allocateOrderDraftSerials(17L, drafts);
        service.addProduct(draft);

        assertEquals("友隆", drafts.getFirst().getCustomerName());
        ArgumentCaptor<Product> captor = ArgumentCaptor.forClass(Product.class);
        verify(products).insert(captor.capture());
        assertEquals(17L, captor.getValue().getCustomerId());
        assertEquals("友隆", captor.getValue().getCustomerName());
    }

    private Product draftProduct(Long id, Long customerId, String customerName, Integer status) {
        Product p = new Product();
        p.setProductId(id);
        p.setProductCode("YL-001-MEOO");
        p.setProductName("YL-001-MEOO");
        p.setCustomerId(customerId);
        p.setCustomerName(customerName);
        p.setProductStatus(status);
        return p;
    }

    private SalesCustomer customer(Long id, String name, String shortName) {
        SalesCustomer c = new SalesCustomer();
        c.setCustomerId(id);
        c.setCustomerName(name);
        c.setCustomerShortName(shortName);
        return c;
    }
}
