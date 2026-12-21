package com.jjx.production.service.impl;
import com.jjx.production.domain.entity.ProductionOrder;
import com.jjx.production.enums.ProductionOrderStatusEnum;
import com.jjx.production.mapper.ProductionOrderMapper;
import com.jjx.product.service.WorkSpecBindingService;
import com.jjx.product.mapper.ProductWorkSpecVersionMapper;
import com.jjx.sales.mapper.OrderMapper;
import com.jjx.sales.confirmation.CustomerReceiptQuery;
import com.jjx.production.printing.kit.PrintKitGuard;
import com.jjx.production.query.ProductionStartRecordStore;
import com.jjx.event.EventPublisher;
import com.jjx.common.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ProductionStartPreviewTest {
 @Mock ProductionOrderMapper orders; @Mock WorkSpecBindingService specs;
 @Mock OrderMapper sales; @Mock CustomerReceiptQuery receipts;
 @Mock ObjectProvider<PrintKitGuard> kits; @Mock EventPublisher events;
 @Mock com.jjx.production.mapper.ProductionStartSkipMapper skips;
 @Mock ProductionStartRecordStore records; @Mock ProductWorkSpecVersionMapper versions;
 @InjectMocks ProductionOrderStartTransactionService service;
 ProductionOrder order() {
  var o=new ProductionOrder();o.setOrderId(1L);o.setOrderNo("WO1");o.setProductId(3L);
  o.setWorkSpecVersionId(5L);o.setOrderStatus(ProductionOrderStatusEnum.PLANNED.getValue());return o;
 }
 @Test void previewWarnsWithoutWritesOrBlockingResourceShortages() {
  var o=order();when(orders.selectById(1L)).thenReturn(o);
  var guard=mock(PrintKitGuard.class);when(kits.getIfAvailable()).thenReturn(guard);
  when(guard.warningsForStart(1L)).thenReturn(List.of("缺网版"));
  var result=service.preview(1L);
  assertFalse(result.isBlocked());assertEquals(List.of("缺网版"),result.warnings());
  verifyNoInteractions(records,events);verify(orders,never()).selectForUpdate(any());
  verify(orders,never()).updateById(any(ProductionOrder.class));
 }
 @Test void failedSpecAndCustomerReceiptShowBothReasons() {
  var o=order();o.setSalesOrderId(7L);when(orders.selectById(1L)).thenReturn(o);
  doThrow(new BusinessException("规范未发布")).when(specs).requirePublished(3L,5L);
  var result=service.preview(1L);assertTrue(result.isBlocked());
  assertEquals(2,result.conditions().stream().filter(c->!c.passed()).count());
  verifyNoInteractions(records,events);
 }
 @Test void blockedFlagIsPresentInJsonResponse() {
  var result = new com.jjx.production.domain.vo.ProductionStartPreviewVO(null, null,
   List.of(new com.jjx.production.domain.vo.ProductionStartPreviewVO.Check("WORK_SPEC", "规范", false, "未发布")), List.of());
  var payload = new com.fasterxml.jackson.databind.ObjectMapper().valueToTree(result);
  assertTrue(payload.path("blocked").isBoolean());
  assertTrue(payload.path("blocked").asBoolean());
 }
 @Test void formalStartRechecksAfterPreviewAndKeepsIdempotentHistory() {
  var o=order();when(orders.selectById(1L)).thenReturn(o);assertFalse(service.preview(1L).isBlocked());
  o.setOrderStatus(ProductionOrderStatusEnum.CANCELLED.getValue());when(orders.selectForUpdate(1L)).thenReturn(o);
  assertThrows(BusinessException.class,()->service.startOrder(1L));
  o.setOrderStatus(ProductionOrderStatusEnum.IN_PROGRESS.getValue());assertFalse(service.startOrder(1L));
  verifyNoInteractions(records);verify(orders,never()).updateById(any(ProductionOrder.class));
 }
}
