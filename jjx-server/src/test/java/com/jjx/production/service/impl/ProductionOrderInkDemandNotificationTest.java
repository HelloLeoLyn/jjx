package com.jjx.production.service.impl;

import com.jjx.engineering.printing.ink.InkDemandEvents;
import com.jjx.production.domain.entity.ProductionOrder;
import com.jjx.production.enums.ProductionOrderStatusEnum;
import com.jjx.production.mapper.ProductionOrderMapper;
import com.jjx.product.service.WorkSpecBindingService;
import com.jjx.sales.mapper.OrderMapper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import java.util.List;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(MockitoExtension.class)
class ProductionOrderInkDemandNotificationTest {
    @Mock ProductionOrderMapper productionOrderMapper;
    @Mock ManufacturingRequirementAllocationService manufacturingAllocations;
    @Mock WorkSpecBindingService workSpecBindingService;
    @Mock OrderMapper salesOrderMapper;
    @Mock ApplicationEventPublisher events;
    @Spy @InjectMocks ProductionOrderServiceImpl service;
    ProductionOrder order;
    @BeforeEach void setup(){service.setInkDemandEvents(events);order=new ProductionOrder();order.setOrderId(11L);order.setOrderNo("WO11");order.setOrderType("WORK_ORDER");order.setOrderStatus(ProductionOrderStatusEnum.DRAFT.getValue());}
    @Test void directCancelPublishesRequiredNotification(){doReturn(order).when(service).getById(11L);doReturn(true).when(service).updateById(order);assertTrue(service.cancelOrder(11L));verify(events).publishEvent(new InkDemandEvents.OrderCancelled(11));}
    @Test void salesCancellationPublishesForEachSuccessfullyCancelledWorkOrder(){when(productionOrderMapper.selectList(any())).thenReturn(List.of(order));doReturn(true).when(service).updateById(order);service.cancelBySalesOrderId(2L);verify(events).publishEvent(new InkDemandEvents.OrderCancelled(11));}
    @Test void genericStatusCancelPublishesAndNotificationErrorsPropagate(){when(productionOrderMapper.selectForUpdate(11L)).thenReturn(order);doReturn(true).when(service).updateById(order);doThrow(new IllegalStateException("需求释放失败")).when(events).publishEvent(any(InkDemandEvents.OrderCancelled.class));assertThrows(IllegalStateException.class,()->service.updateOrderStatus(11L,ProductionOrderStatusEnum.CANCELLED.getValue(),"取消"));}
    @Test void failedOrderUpdateDoesNotPublishCancellation(){when(productionOrderMapper.selectForUpdate(11L)).thenReturn(order);doReturn(false).when(service).updateById(order);assertFalse(service.updateOrderStatus(11L,ProductionOrderStatusEnum.CANCELLED.getValue(),"取消"));verifyNoInteractions(events);}
}
