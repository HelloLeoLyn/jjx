package com.jjx.sales.controller;

import com.jjx.sales.domain.dto.SalesOrderAddDTO;
import com.jjx.sales.domain.dto.SalesOrderProductDTO;
import com.jjx.sales.service.IOrderService;
import com.jjx.sales.service.OrderPriceHistoryService;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OrderProductNumberResultTest {
    @Test void responseIncludesEveryRowAndKeepsOriginalDisplayEvenWhenOnlyOneNumberChanges() {
        var service = mock(IOrderService.class);
        var controller = new OrderController(service, mock(OrderPriceHistoryService.class));
        var dto = new SalesOrderAddDTO();
        var first = new SalesOrderProductDTO(); first.setProductCode("YL-005-MEOO");
        var second = new SalesOrderProductDTO(); second.setProductCode("YL-002-MEOO");
        var third = new SalesOrderProductDTO(); third.setProductCode("YL-003-MEOO");
        dto.setItems(List.of(first, second, third));
        when(service.insertOrder(dto)).thenAnswer(call -> { third.setProductCode("YL-004-MEOO"); return 9L; });
        var result = controller.addOrder(dto).getData();
        @SuppressWarnings("unchecked") var rows = (List<OrderController.ProductNumberResult>) result.get("productNumbers");
        assertEquals(3, rows.size());
        assertEquals(new OrderController.ProductNumberResult(1, "YL-005-MEOO", "YL-005-MEOO"), rows.getFirst());
        assertEquals(new OrderController.ProductNumberResult(3, "YL-003-MEOO", "YL-004-MEOO"), rows.getLast());
    }
}
