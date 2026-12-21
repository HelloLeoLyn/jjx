package com.jjx.production.service.impl;
import com.jjx.engineering.domain.entity.EngineeringBom;
import com.jjx.engineering.domain.entity.EngineeringBomItem;
import com.jjx.inventory.domain.InventoryOutboundOrder;
import com.jjx.inventory.enums.InventoryOrderStatusEnum;
import com.jjx.inventory.mapper.InventoryOutboundOrderMapper;
import com.jjx.production.domain.dto.ProductionStartDTO;
import com.jjx.production.domain.entity.ProductionOrder;
import com.jjx.production.domain.entity.ProductionStartSkip;
import com.jjx.production.enums.ProductionOrderStatusEnum;
import com.jjx.production.enums.ProductionStartSkipStatusEnum;
import com.jjx.production.mapper.ProductionOrderMapper;
import com.jjx.production.service.ProductionBomResolver;
import com.jjx.product.mapper.EngineeringBomItemMapper;
import com.jjx.product.service.WorkSpecBindingService;
import com.jjx.product.mapper.ProductWorkSpecVersionMapper;
import com.jjx.sales.mapper.OrderMapper;
import com.jjx.sales.confirmation.CustomerReceiptQuery;
import com.jjx.production.printing.kit.PrintKitGuard;
import com.jjx.production.query.ProductionStartRecordStore;
import com.jjx.production.service.ProductionStartInkGate;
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
 @Mock InventoryOutboundOrderMapper outbounds; @Mock ProductionBomResolver boms;
 @Mock EngineeringBomItemMapper bomItems; @Mock ProductionStartInkGate inkGate;
 @InjectMocks ProductionOrderStartTransactionService service;
 ProductionOrder order() {
  var o=new ProductionOrder();o.setOrderId(1L);o.setOrderNo("WO1");o.setProductId(3L);
  o.setWorkSpecVersionId(5L);o.setOrderStatus(ProductionOrderStatusEnum.PLANNED.getValue());return o;
 }
 void requireMaterial(){
  var bom=new EngineeringBom();bom.setBomId(20L);
  when(boms.resolve(any(ProductionOrder.class))).thenReturn(bom);
  var item=new EngineeringBomItem();item.setItemId(30L);item.setMaterialId(40L);item.setSourceType("buy");
  when(bomItems.selectList(any())).thenReturn(List.of(item));
 }
 InventoryOutboundOrder pick(Integer status){
  var p=new InventoryOutboundOrder();p.setOutboundId(1L);p.setOrderStatus(status);return p;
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

 @Test void noPickBlocksPreviewAndStartWhenMaterialRequired(){
  var o=order();when(orders.selectById(1L)).thenReturn(o);requireMaterial();
  when(outbounds.selectList(any())).thenReturn(List.of());
  var result=service.preview(1L);
  assertTrue(result.isBlocked());
  var check=result.conditions().stream().filter(c->"PRODUCTION_PICK".equals(c.code())).findFirst().orElseThrow();
  assertFalse(check.passed());assertTrue(check.message().contains("生产领料单"));
  verify(orders,never()).updateById(any(ProductionOrder.class));verifyNoInteractions(records,events);
 }
 @Test void pendingApprovedAndPartialPicksCountAsGenerated(){
  var o=order();o.setMaterialStatus(1);when(orders.selectById(1L)).thenReturn(o);requireMaterial();
  for(var status:List.of(InventoryOrderStatusEnum.PENDING.getValue(),InventoryOrderStatusEnum.APPROVED.getValue())){
   when(outbounds.selectList(any())).thenReturn(List.of(pick(status)));
   var result=service.preview(1L);
   assertFalse(result.isBlocked());
   var check=result.conditions().stream().filter(c->"PRODUCTION_PICK".equals(c.code())).findFirst().orElseThrow();
   assertTrue(check.passed());assertEquals("已生成领料单",check.label());
  }
 }
 @Test void cancelledRejectedOrClosedPicksDoNotCount(){
  var o=order();when(orders.selectById(1L)).thenReturn(o);requireMaterial();
  when(outbounds.selectList(any())).thenReturn(List.of(
   pick(InventoryOrderStatusEnum.CANCELLED.getValue()),
   pick(InventoryOrderStatusEnum.REJECTED.getValue()),
   pick(InventoryOrderStatusEnum.CLOSED.getValue())));
  assertTrue(service.preview(1L).isBlocked());
 }
 @Test void noMaterialRequirementIsNotApplicable(){
  var o=order();when(orders.selectById(1L)).thenReturn(o);
  when(boms.resolve(o)).thenReturn(null);
  var result=service.preview(1L);
  assertFalse(result.isBlocked());
  assertTrue(result.conditions().stream().anyMatch(c->"PRODUCTION_PICK".equals(c.code())&&c.passed()));
  verifyNoInteractions(outbounds);
 }
 @Test void bomWithoutPickableMaterialIsNotApplicable(){
  var o=order();when(orders.selectById(1L)).thenReturn(o);requireMaterial();
  when(bomItems.selectList(any())).thenReturn(List.of());
  assertFalse(service.preview(1L).isBlocked());
  verifyNoInteractions(outbounds);
 }
 @Test void normalStartAndAutoStartSharePickGate(){
  var o=order();when(orders.selectForUpdate(1L)).thenReturn(o);requireMaterial();
  when(outbounds.selectList(any())).thenReturn(List.of());
  assertThrows(BusinessException.class,()->service.startOrder(1L));
  assertThrows(BusinessException.class,()->service.startOrderInCurrentTransaction(1L,ProductionStartDTO.empty()));
  verify(orders,never()).updateById(any(ProductionOrder.class));
  verifyNoInteractions(records,events);
 }
 @Test void ordinaryStartWithGeneratedPickSucceeds(){
  var o=order();o.setMaterialStatus(1);when(orders.selectForUpdate(1L)).thenReturn(o);requireMaterial();
  when(outbounds.selectList(any())).thenReturn(List.of(pick(InventoryOrderStatusEnum.PENDING.getValue())));
  when(orders.updateById(o)).thenReturn(1);
  assertTrue(service.startOrder(1L));
  verify(orders).updateById(o);
 }
 @Test void screenSkipRegressionStillRequiresApprovedSkipAfterPickGate(){
  var o=order();when(orders.selectForUpdate(1L)).thenReturn(o);requireMaterial();
  when(outbounds.selectList(any())).thenReturn(List.of(pick(InventoryOrderStatusEnum.APPROVED.getValue())));
  var guard=mock(PrintKitGuard.class);
  when(kits.getIfAvailable()).thenReturn(guard);
  when(guard.warningsForStart(1L)).thenReturn(List.of());
  when(guard.failedForStart(1L)).thenReturn(List.of(new PrintKitGuard.StartSkipCheck("SCREEN","网版","缺少网版")));
  when(skips.activeForUpdate(1L)).thenReturn(List.of());
  assertThrows(BusinessException.class,()->service.startOrder(1L));
  verify(orders,never()).updateById(any(ProductionOrder.class));
  var approved=new ProductionStartSkip();approved.setCheckCode("SCREEN");
  approved.setStatus(ProductionStartSkipStatusEnum.APPROVED.getValue());
  when(skips.activeForUpdate(1L)).thenReturn(List.of(approved));
  when(orders.updateById(o)).thenReturn(1);
  assertTrue(service.startOrder(1L));
  verify(orders).updateById(o);
 }
 @Test void inkConditionShowsMissingColorAndUncoveredGramsAndBlocksPreview(){
  var o=order();when(orders.selectById(1L)).thenReturn(o);
  doThrow(new BusinessException("油墨需求未有效处理：色号 RAL 3007 需求 100g，有效覆盖 60g，未覆盖 40g（调配 0g、领用 60g、预占 0g）"))
   .when(inkGate).requireEffective(1L);
  var result=service.preview(1L);
  assertTrue(result.isBlocked());
  var check=result.conditions().stream().filter(c->"PRODUCTION_INK".equals(c.code())).findFirst().orElseThrow();
  assertFalse(check.passed());assertEquals("油墨需求有效处理",check.label());
  assertTrue(check.message().contains("RAL 3007"));assertTrue(check.message().contains("未覆盖 40g"));
  verifyNoInteractions(records,events);
 }
 @Test void normalStartAndAutoStartRecheckInkGateAfterPickGate(){
  var o=order();when(orders.selectForUpdate(1L)).thenReturn(o);requireMaterial();
  when(outbounds.selectList(any())).thenReturn(List.of(pick(InventoryOrderStatusEnum.APPROVED.getValue())));
  doThrow(new BusinessException("油墨需求未有效处理：色号 C1 缺少未关闭的生产消耗需求"))
   .when(inkGate).requireEffective(1L);
  assertThrows(BusinessException.class,()->service.startOrder(1L));
  assertThrows(BusinessException.class,()->service.startOrderInCurrentTransaction(1L,ProductionStartDTO.empty()));
  verify(inkGate,times(2)).requireEffective(1L);
  verify(orders,never()).updateById(any(ProductionOrder.class));
  verifyNoInteractions(records,events);
 }
}
