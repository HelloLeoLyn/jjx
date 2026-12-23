package com.jjx.sales.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.system.domain.entity.SysDictItem;
import com.jjx.system.mapper.SysDictItemMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/** 色组多选后，样品单色号联想仍能按新分组和旧单选备注命中。 */
@ExtendWith(MockitoExtension.class)
class SalesColorSuggestTest {
    @Mock SysDictItemMapper dictItems;
    @Spy ObjectMapper objectMapper = new ObjectMapper();
    @InjectMocks SampleOrderServiceImpl service;

    private static SysDictItem item(String label, String remark, String extData) {
        var item = new SysDictItem();
        item.setItemKey(label);
        item.setItemValue(label);
        item.setLabel(label);
        item.setRemark(remark);
        item.setExtData(extData);
        return item;
    }

    @Test void searchesNewGroupArrayAndLegacyRemark() {
        when(dictItems.selectList(any())).thenReturn(List.of(
                item("PANTONE 186 C", "", "{\"groups\":[\"蓝\",\"客户专用色组\"]}"),
                item("PANTONE 300 C", "绿", "{}")
        ));
        assertEquals(List.of("PANTONE 186 C"), service.suggestColors("客户专用", 10));
        assertEquals(List.of("PANTONE 186 C"), service.suggestColors("蓝", 10));
        assertEquals(List.of("PANTONE 300 C"), service.suggestColors("绿", 10));
    }
}
