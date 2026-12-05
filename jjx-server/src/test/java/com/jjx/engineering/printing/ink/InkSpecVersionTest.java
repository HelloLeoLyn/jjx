package com.jjx.engineering.printing.ink;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.product.domain.entity.ProductWorkSpecItem;
import com.jjx.product.domain.entity.ProductWorkSpecVersion;
import com.jjx.product.domain.entity.Product;
import com.jjx.product.mapper.ProductMapper;
import com.jjx.product.mapper.ProductWorkSpecItemMapper;
import com.jjx.product.mapper.ProductWorkSpecMapper;
import com.jjx.product.mapper.ProductWorkSpecVersionMapper;
import com.jjx.product.service.ProductWorkSpecVersionService;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class InkSpecVersionTest {
    @Test void inkSnapshotChangesAreVisibleButLegacyVersionsDoNotClaimToHaveCapturedInk() {
        var items=mock(ProductWorkSpecItemMapper.class);var specs=mock(ProductWorkSpecMapper.class);var versions=mock(ProductWorkSpecVersionMapper.class);
        var products=mock(ProductMapper.class);
        when(products.selectById(2L)).thenReturn(new Product());
        var service=new ProductWorkSpecVersionService(specs,products,null,versions,items,null,null,new ObjectMapper(),null);
        var version=new ProductWorkSpecVersion();version.setId(1L);version.setProductId(2L);version.setVersionNo("V1.0");
        when(versions.selectById(1L)).thenReturn(version);
        var item=new ProductWorkSpecItem();item.setResourceType("SPEC_JSON");item.setSnapshotJson("{\"inkBatches\":[]}");
        when(items.selectByVersionId(1L)).thenReturn(List.of(item));when(specs.read(2L)).thenReturn("{\"inkBatches\":[{\"batchId\":1,\"tankNo\":\"T1\"}]}");
        var result=service.diff(1L);assertEquals(true,result.get("changed"));assertTrue(result.get("fields").toString().contains("油墨调配记录"));
        assertFalse(((List<?>)result.get("notIncluded")).contains("油墨"));
        // 历史原文继续读取，不因新保存/发布规则改写。
        var detail=service.detail(1L);
        assertNotNull(detail);
        assertEquals("{\"inkBatches\":[]}",item.getSnapshotJson());
        item.setSnapshotJson("{}");assertEquals(false,service.diff(1L).get("changed"));assertTrue(((List<?>)service.diff(1L).get("notIncluded")).contains("油墨"));
    }
}
