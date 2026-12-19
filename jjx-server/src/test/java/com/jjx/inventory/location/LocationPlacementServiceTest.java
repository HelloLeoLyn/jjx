package com.jjx.inventory.location;
import com.jjx.inventory.domain.*;
import com.jjx.inventory.enums.StorageLocationStatusEnum;
import com.jjx.inventory.mapper.*;
import org.junit.jupiter.api.*;
import java.math.BigDecimal;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LocationPlacementServiceTest {
    LocationHierarchyMapper queries; LocationPlacementQuery occupants; LocationHierarchyPolicy policy; LocationPlacementService service;
    Map<Long,InventoryStorageLocation> tree;
    static BigDecimal n(String s){return new BigDecimal(s);}
    InventoryStorageLocation node(long id,Long parent,String name,BigDecimal capacity){var node=new InventoryStorageLocation();node.setLocationId(id);node.setWarehouseId(1L);node.setParentId(parent);node.setLocationCode("RA-"+id);node.setLocationName(name);node.setStatus(StorageLocationStatusEnum.NORMAL.getCode());node.setCapacityEnabled(capacity!=null);node.setCapacity(capacity);node.setCapacityUnit("M");tree.put(id,node);return node;}
    LocationPlacementService.Incoming row(String key,long location,String qty){return new LocationPlacementService.Incoming(key,1L,location,"M1","M",n(qty),null,null);}
    Map<String,Object> balance(long location,String unit,String qty){return new HashMap<>(Map.of("location_id",location,"unit",unit,"quantity",n(qty)));}
    LocationPlacementService.OptionRequest request(List<LocationPlacementService.Incoming> rows,String filter){return new LocationPlacementService.OptionRequest(1L,rows,rows.size()==1?rows.getFirst().key():null,null,filter,0,50,null);}
    @BeforeEach void setup(){
        queries=mock(LocationHierarchyMapper.class);occupants=mock(LocationPlacementQuery.class);tree=new LinkedHashMap<>();
        node(1,null,"A区",null);node(2,1L,"A区-01架",null);node(3,1L,"A区-02架",null);node(4,1L,"A区-03架",null);
        when(queries.locations(1L)).thenAnswer(call->new ArrayList<>(tree.values()));when(queries.balances(1L)).thenReturn(List.of());when(occupants.occupants(1L)).thenReturn(List.of());
        policy=new LocationHierarchyPolicy(queries,mock(InventoryStorageLocationMapper.class),mock(InventoryItemMapper.class));service=new LocationPlacementService(policy,queries,occupants);
    }
    @Test void unknownCapacityDoesNotClaimFreeSpaceAndSameMaterialRanksFirst(){
        when(occupants.occupants(1L)).thenReturn(List.of(Map.of("location_id",3L,"material_code","M1","material_name","胶膜","batch_count",2),Map.of("location_id",4L,"material_code","OTHER","material_name","纸","batch_count",1)));
        var page=service.options(request(List.of(row("r",2,"1")),"all"));
        assertEquals(List.of(3L,2L,4L),page.records().stream().map(LocationPlacementService.Option::locationId).toList());
        assertTrue(page.records().getFirst().sameMaterial());assertFalse(page.records().getFirst().capacityKnown());assertTrue(page.records().getFirst().capacityText().contains("需现场确认"));assertTrue(page.records().getFirst().occupancyText().contains("2批"));
        assertEquals(1,service.options(request(List.of(row("r",2,"1")),"empty")).total());
        assertEquals(1,service.options(request(List.of(row("r",2,"1")),"same")).total());
    }
    @Test void eachRowFitsButCombinedSameLeafAndSharedAncestorAreRejected(){
        tree.get(1L).setCapacityEnabled(true);tree.get(1L).setCapacity(n("5"));
        assertTrue(service.check(List.of(row("a",2,"3"))).valid());
        assertFalse(service.check(List.of(row("a",2,"3"),row("b",2,"3"))).valid());
        var result=service.check(List.of(row("a",2,"3"),row("b",3,"3")));
        assertFalse(result.valid());assertTrue(result.rows().stream().allMatch(item->item.message().contains("A区")));
    }
    @Test void disabledAncestorsAndNonLeafCannotBeAssigned(){
        tree.get(1L).setStatus(StorageLocationStatusEnum.DISABLED.getCode());
        assertEquals(0,service.options(request(List.of(row("a",2,"1")),"recommended")).total());
        assertTrue(service.options(request(List.of(row("a",2,"1")),"all")).records().stream().allMatch(LocationPlacementService.Option::disabled));
        assertFalse(service.check(List.of(row("a",1,"1"))).valid());
    }
    @Test void unitMismatchCannotPretendThatCapacityIsAvailable(){
        tree.get(1L).setCapacityEnabled(true);tree.get(1L).setCapacity(n("100"));
        var pcs=new LocationPlacementService.Incoming("a",1L,2L,"P1","PCS",n("1"),null,null);
        assertFalse(service.check(List.of(pcs)).valid());
        when(queries.balances(1L)).thenReturn(List.of(balance(2,"PCS","1")));
        assertFalse(service.check(List.of(row("a",3,"1"))).valid());
    }
    @Test void movingWithinFullParentAccountsForSourceWithdrawal(){
        tree.get(1L).setCapacityEnabled(true);tree.get(1L).setCapacity(n("10"));
        when(queries.balances(1L)).thenReturn(List.of(balance(2,"M","10")));
        var move=new LocationPlacementService.Incoming("a",1L,3L,"M1","M",n("4"),1L,2L);
        assertTrue(service.check(List.of(move)).valid());
        assertFalse(service.options(request(List.of(move),"all")).records().stream().filter(o->o.locationId()==3L).findFirst().orElseThrow().disabled());
        assertFalse(service.check(List.of(row("a",3,"4"))).valid());
    }
    @Test void selectedBlockedLocationRemainsVisibleForCorrection(){
        tree.get(2L).setStatus(StorageLocationStatusEnum.DISABLED.getCode());
        var request=new LocationPlacementService.OptionRequest(1L,List.of(row("a",2,"1")),"a","not-matching","recommended",0,1,List.of(2L));
        var options=service.options(request).records();assertEquals(1,options.size());assertEquals(2L,options.getFirst().locationId());assertTrue(options.getFirst().disabled());
    }
    @Test void outgoingInventoryStillRejectsUnknownLocation(){
        var stock=new InventoryStockItem();stock.setWarehouseId(1L);stock.setLocationId(999L);stock.setInventoryItemId(1L);
        assertThrows(com.jjx.common.exception.BusinessException.class,()->policy.validateIncoming(stock,n("-1")));
        verify(queries,never()).stockBalancesForUpdate(anyLong());
    }

}
