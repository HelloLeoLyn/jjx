package com.jjx.engineering.printing.ink;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.inventory.enums.InventoryOrderStatusEnum;
import com.jjx.inventory.service.InventoryOutboundService;
import com.jjx.system.utils.SecurityUtils;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** dev-20261216-008：扣料编排单测（真实 MySQL 扣减/回滚见 InkRawDeductionMysqlTest）。 */
class InkRawStockServiceTest {
    final ObjectMapper json=new ObjectMapper();
    final InkBatchQuery query=mock(InkBatchQuery.class);
    final InventoryOutboundService outbound=mock(InventoryOutboundService.class);
    final InkRawStockService service=new InkRawStockService(query,outbound);
    MockedStatic<SecurityUtils> security;

    @BeforeEach void setup() {
        security=mockStatic(SecurityUtils.class);
        security.when(SecurityUtils::getUserId).thenReturn(1L);
        security.when(SecurityUtils::getUsername).thenReturn("tester");
        when(query.findRawOutbound(anyString(),anyLong())).thenReturn(null);
    }
    @AfterEach void close(){if(security!=null)security.close();}

    JsonNode recipe(String... entries) {
        var array=json.createArrayNode();
        for(int i=0;i<entries.length;i+=2) {
            var row=array.addObject();
            row.put("materialId",Long.parseLong(entries[i]));
            row.put("name","原料"+entries[i]);
            row.put("weight",new BigDecimal(entries[i+1]));
        }
        return array;
    }
    void stock(String available,String unit,InkBatchQuery.RawMaterial... expected) {
        var materials=new java.util.HashMap<Long,InkBatchQuery.RawMaterial>();
        var items=new java.util.HashMap<Long,InkBatchQuery.RawInventoryItem>();
        for(var material:expected) {
            materials.put(material.materialId(),material);
            items.put(material.materialId(),new InkBatchQuery.RawInventoryItem(material.materialId()*10,unit));
        }
        when(query.rawMaterials(anyCollection())).thenReturn(materials);
        when(query.inventoryItemsByMaterial(anyCollection())).thenReturn(items);
        when(query.rawWarehouseId()).thenReturn(3L);
        when(query.availableByInventoryItem(eq(3L),anyCollection()))
            .thenReturn(Map.of(expected[0].materialId()*10,new BigDecimal(available)));
        when(query.availableOutsideWarehouse(eq(3L),anyCollection())).thenReturn(Map.of());
    }
    InkBatchQuery.RawMaterial ink(long id,String code,String name,String unit,String meta) {
        return new InkBatchQuery.RawMaterial(id,code,name,unit,meta,1);
    }
    void outboundCreated() {
        when(outbound.create(anyMap())).thenReturn(100L);
        when(outbound.confirm(eq(100L),eq(1L),eq("tester"))).thenReturn(true);
        when(query.countTransactionsOutsideWarehouse("ink_batch",100L,3L)).thenReturn(0);
    }

    @Test void shortageFailsWholeBatchWithMaterialNameAndShortfall() {
        stock("1.5","G",ink(11,"INK-001","红墨","G","INK"));
        var error=assertThrows(BusinessException.class,()->service.deduct(5L,"INK-2612-0001",recipe("11","2")));
        assertTrue(error.getMessage().contains("红墨"));
        assertTrue(error.getMessage().contains("缺 0.500 g"));
        verifyNoInteractions(outbound);
    }

    @Test void enoughStockCreatesInkSourcedOutboundAndConfirmsThroughExistingService() {
        stock("10","G",ink(11,"INK-001","红墨","G","INK"));
        outboundCreated();
        service.deduct(5L,"INK-2612-0001",recipe("11","3"));
        var captor=ArgumentCaptor.forClass(Map.class);
        verify(outbound).create(captor.capture());
        Map<?,?> params=captor.getValue();
        assertEquals("ink_batch",params.get("sourceType"));
        assertEquals(5L,params.get("sourceId"));
        assertEquals("INK-2612-0001",params.get("sourceNo"));
        assertEquals("ink_raw",params.get("outboundType"));
        assertEquals(3L,params.get("warehouseId"));
        var items=(List<?>)params.get("items");
        assertEquals(1,items.size());
        var item=(Map<?,?>)items.getFirst();
        assertEquals(110L,item.get("inventoryItemId"));
        assertEquals("G",item.get("unit"));
        assertEquals(0,new BigDecimal("3").compareTo((BigDecimal)item.get("quantity")));
        verify(outbound).confirm(100L,1L,"tester");
        verify(query).countTransactionsOutsideWarehouse("ink_batch",100L,3L);
    }

    @Test void completedOutboundIsIdempotentAndNeverDeductsTwice() {
        when(query.findRawOutbound("ink_batch",5L))
            .thenReturn(new InkBatchQuery.RawOutbound(100L,"OUT-1",InventoryOrderStatusEnum.COMPLETED.getValue()));
        service.deduct(5L,"INK-2612-0001",recipe("11","3"));
        verifyNoInteractions(outbound);
    }

    @Test void pendingOutboundIsConfirmedInsteadOfCreatingAnother() {
        when(query.findRawOutbound("ink_batch",5L))
            .thenReturn(new InkBatchQuery.RawOutbound(100L,"OUT-1",InventoryOrderStatusEnum.PENDING.getValue()));
        when(outbound.confirm(eq(100L),eq(1L),eq("tester"))).thenReturn(true);
        when(query.rawWarehouseId()).thenReturn(3L);
        when(query.countTransactionsOutsideWarehouse("ink_batch",100L,3L)).thenReturn(0);
        service.deduct(5L,"INK-2612-0001",recipe("11","3"));
        verify(outbound,never()).create(any());
        verify(outbound).confirm(100L,1L,"tester");
    }

    @Test void onlyGramInkMaterialInRawWarehouseIsAllowed() {
        stock("10","G",ink(11,"INK-001","红墨","KG","INK"));
        var unitError=assertThrows(BusinessException.class,()->service.deduct(5L,"INK-2612-0001",recipe("11","3")));
        assertTrue(unitError.getMessage().contains("仅支持按克"));
        verifyNoInteractions(outbound);

        stock("10","G",ink(11,"INK-001","红墨","G","PLASTIC"));
        var metaError=assertThrows(BusinessException.class,()->service.deduct(5L,"INK-2612-0001",recipe("11","3")));
        assertTrue(metaError.getMessage().contains("materialMeta"));
        verifyNoInteractions(outbound);
    }

    @Test void stockInOtherWarehousesIsRejectedToKeepWhinkOnly() {
        stock("10","G",ink(11,"INK-001","红墨","G","INK"));
        when(query.availableOutsideWarehouse(eq(3L),anyCollection())).thenReturn(Map.of(110L,new BigDecimal("2")));
        var error=assertThrows(BusinessException.class,()->service.deduct(5L,"INK-2612-0001",recipe("11","3")));
        assertTrue(error.getMessage().contains("WH-INK 以外"));
        verifyNoInteractions(outbound);
    }

    @Test void materialIdIsRequiredForAutomaticDeduction() {
        var materials=json.createArrayNode();
        var row=materials.addObject();
        row.put("name","手输原料");
        row.put("weight",1);
        var error=assertThrows(BusinessException.class,()->service.deduct(5L,"INK-2612-0001",materials));
        assertTrue(error.getMessage().contains("materialId"));
        verifyNoInteractions(outbound);
    }
}