package com.jjx.product.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.jjx.product.domain.entity.Product;
import com.jjx.product.domain.query.ProductQuery;
import com.jjx.product.service.impl.ProductServiceImpl;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 产品菲林工作台搜索：机种号/产品编码/产品名称任一包含。 */
class ProductKeywordSearchTest {
    @BeforeEach
    void initMybatisLambdaCache() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), Product.class);
    }

    @Test
    void keywordMatchesMachineModelCodeOrName() throws Exception {
        Method build = ProductServiceImpl.class.getDeclaredMethod("buildWrapper", ProductQuery.class);
        build.setAccessible(true);
        ProductQuery query = new ProductQuery();
        query.setKeyword("GF-001");

        @SuppressWarnings("unchecked")
        LambdaQueryWrapper<Product> wrapper = (LambdaQueryWrapper<Product>) build.invoke(null, query);

        String sql = wrapper.getSqlSegment();
        assertTrue(sql.contains("machine_model"));
        assertTrue(sql.contains("product_code"));
        assertTrue(sql.contains("product_name"));
        assertTrue(sql.toUpperCase().contains("OR"));
        assertEquals(3L, wrapper.getParamNameValuePairs().values().stream()
                .filter(value -> "%GF-001%".equals(value)).count());
    }

    @Test
    void blankKeywordDoesNotAddCondition() throws Exception {
        Method build = ProductServiceImpl.class.getDeclaredMethod("buildWrapper", ProductQuery.class);
        build.setAccessible(true);
        ProductQuery query = new ProductQuery();
        query.setKeyword("   ");

        @SuppressWarnings("unchecked")
        LambdaQueryWrapper<Product> wrapper = (LambdaQueryWrapper<Product>) build.invoke(null, query);

        assertTrue(wrapper.getSqlSegment() == null || wrapper.getSqlSegment().isBlank());
    }
}
