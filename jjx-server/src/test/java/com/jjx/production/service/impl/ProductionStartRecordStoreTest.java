package com.jjx.production.service.impl;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.production.domain.dto.ProductionStartDTO;
import com.jjx.production.domain.entity.*;
import com.jjx.production.domain.vo.TraceEventVO;
import com.jjx.production.mapper.*;
import com.jjx.production.query.ProductionStartRecordStore;
import com.jjx.production.enums.ProductionOrderStatusEnum;
import com.jjx.common.exception.BusinessException;
import com.jjx.system.utils.SecurityUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.dao.DataIntegrityViolationException;
import java.sql.DriverManager;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProductionStartRecordStoreTest {
 @Test void noteValidationAndLegacyEvidenceArePreserved() {
  var c=new ProductionStartDTO(" 开工说明 ",null,List.of(7L,7L)).withLegacyAttachments("3,4");
  assertEquals("开工说明",c.remark());assertEquals(List.of(3L,4L),c.attachmentIds());assertEquals(List.of(7L),c.attachmentRefIds());
  assertThrows(BusinessException.class,()->new ProductionStartDTO("x".repeat(501),null,null));
  assertThrows(BusinessException.class,()->c.withLegacyAttachments("bad"));
 }
 @Test void traceEnrichesActualNoteActorAndRefsAndDoesNotInventOldHistory() {
  var mapper=mock(ProductionTraceLogMapper.class);var store=new ProductionStartRecordStore(mapper,new ObjectMapper());
  var order=new ProductionOrder();order.setOrderId(1L);var event=new TraceEventVO();
  store.enrich(order,event);assertNull(event.getDescription());assertNull(event.getActorName());
  var row=new ProductionTraceLog();row.setOperator("张三");row.setDetail("{\"remark\":\"已核对\",\"attachmentRefIds\":[7]}");
  when(mapper.selectOne(any())).thenReturn(row);store.enrich(order,event);
  assertEquals("张三",event.getActorName());assertEquals("已核对",event.getDescription());assertEquals(List.of(7L),event.getAttachmentRefIds());
 }
 @Test @EnabledIfEnvironmentVariable(named="JJX_PRODUCTION_START_MYSQL",matches="1")
 void noteFailureRollsBackStartAndRetryKeepsFirstStartRecord() throws Exception {
  try(var connection=DriverManager.getConnection("jdbc:mysql://127.0.0.1:3306/jjx_erp_db?useSSL=false&allowPublicKeyRetrieval=true",
       System.getenv().getOrDefault("DB_USER","root"),System.getenv().getOrDefault("DB_PASS","123456"));
      var security=mockStatic(SecurityUtils.class)) {
   security.when(SecurityUtils::getDisplayName).thenReturn("开工人");security.when(SecurityUtils::getUsername).thenReturn("starter");
   var source=new SingleConnectionDataSource(connection,true);var db=new JdbcTemplate(source);
   db.execute("CREATE TEMPORARY TABLE start_work_test(id BIGINT PRIMARY KEY,status INT,started DATETIME(6))");
   db.execute("CREATE TEMPORARY TABLE start_note_test(id BIGINT AUTO_INCREMENT PRIMARY KEY,detail JSON,actor VARCHAR(50))");
   db.update("INSERT INTO start_work_test(id,status) VALUES(1,?)",ProductionOrderStatusEnum.PLANNED.getValue());
   var orders=mock(ProductionOrderMapper.class);var logs=mock(ProductionTraceLogMapper.class);var fail=new AtomicBoolean(true);
   when(orders.selectForUpdate(1L)).thenAnswer(inv->{
    var row=db.queryForMap("SELECT status,started FROM start_work_test WHERE id=1 FOR UPDATE");var o=new ProductionOrder();
    o.setOrderId(1L);o.setOrderNo("WO1");o.setOrderStatus(((Number)row.get("status")).intValue());return o;});
   when(orders.updateById(any(ProductionOrder.class))).thenAnswer(inv->{ProductionOrder o=inv.getArgument(0);
    return db.update("UPDATE start_work_test SET status=?,started=? WHERE id=1",o.getOrderStatus(),o.getActualStartTime());});
   when(logs.insert(any(ProductionTraceLog.class))).thenAnswer(inv->{
    if(fail.get())throw new DataIntegrityViolationException("record failure");ProductionTraceLog log=inv.getArgument(0);
    return db.update("INSERT INTO start_note_test(detail,actor) VALUES(?,?)",log.getDetail(),log.getOperator());});
   var store=new ProductionStartRecordStore(logs,new ObjectMapper());
   var service=new ProductionOrderStartTransactionService(orders,mock(com.jjx.product.service.WorkSpecBindingService.class),
    mock(com.jjx.sales.mapper.OrderMapper.class),mock(com.jjx.sales.confirmation.CustomerReceiptQuery.class),
    mock(org.springframework.beans.factory.ObjectProvider.class),mock(com.jjx.event.EventPublisher.class),store,mock(com.jjx.product.mapper.ProductWorkSpecVersionMapper.class),
    mock(com.jjx.production.mapper.ProductionStartSkipMapper.class),
     mock(com.jjx.production.service.ProductionBomResolver.class),
     mock(com.jjx.product.mapper.EngineeringBomItemMapper.class),
     mock(com.jjx.inventory.mapper.InventoryOutboundOrderMapper.class),
     mock(com.jjx.production.service.ProductionStartInkGate.class));
   var tx=new TransactionTemplate(new DataSourceTransactionManager(source));
   var command=new ProductionStartDTO("首开备注",List.of(3L),List.of(7L));
   assertThrows(DataIntegrityViolationException.class,()->tx.execute(status->service.startOrder(1L,command)));
   assertEquals(ProductionOrderStatusEnum.PLANNED.getValue(),db.queryForObject("SELECT status FROM start_work_test WHERE id=1",Integer.class));
   assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM start_note_test",Integer.class));
   fail.set(false);assertEquals(Boolean.TRUE,tx.execute(status->service.startOrder(1L,command)));
   var started=db.queryForObject("SELECT started FROM start_work_test WHERE id=1",LocalDateTime.class);
   assertEquals(Boolean.FALSE,tx.execute(status->service.startOrder(1L,new ProductionStartDTO("重试不得覆盖",null,null))));
   assertEquals(started,db.queryForObject("SELECT started FROM start_work_test WHERE id=1",LocalDateTime.class));
   assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM start_note_test",Integer.class));
   assertEquals("开工人",db.queryForObject("SELECT actor FROM start_note_test",String.class));
   assertEquals("首开备注",new ObjectMapper().readTree(db.queryForObject("SELECT detail FROM start_note_test",String.class)).path("remark").asText());
  }
 }
}
