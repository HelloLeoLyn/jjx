package com.jjx.engineering.printing.ink;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.framework.common.RedisSequenceService;
import com.jjx.inventory.domain.InventoryItem;
import com.jjx.inventory.domain.InventoryMaterial;
import com.jjx.inventory.domain.InventoryStockItem;
import com.jjx.inventory.enums.InventoryItemTypeEnum;
import com.jjx.inventory.enums.InventoryOrderStatusEnum;
import com.jjx.inventory.mapper.InventoryMaterialMapper;
import com.jjx.inventory.mapper.InventoryOutboundItemMapper;
import com.jjx.inventory.mapper.InventoryOutboundOrderMapper;
import com.jjx.inventory.mapper.InventoryStockItemMapper;
import com.jjx.inventory.mapper.InventoryStockMapper;
import com.jjx.inventory.mapper.InventoryTransactionMapper;
import com.jjx.inventory.service.InventoryItemService;
import com.jjx.inventory.service.InventoryOutboundService;
import com.jjx.inventory.service.impl.InventoryOutboundServiceImpl;
import com.jjx.inventory.service.impl.InventoryStockMutationServiceImpl;
import com.jjx.system.utils.SecurityUtils;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import static com.jjx.engineering.printing.ink.InkDemandCommands.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * dev-20261216-008：调配保存自动扣原料的真实 MySQL 临时表验证。
 * 只连接本机当前连接建临时表（库存表结构复制自真实表并去掉外键），不改正式业务表/库存数据。
 */
@EnabledIfEnvironmentVariable(named="JJX_INK_MYSQL_TEST",matches="1")
class InkRawDeductionMysqlTest {
    InkBatchMysqlTest f;
    JdbcTemplate jdbc;
    TransactionTemplate tx;
    InventoryOutboundService outbound;
    InventoryStockItemMapper stocks;
    InventoryTransactionMapper transactions;
    InventoryOutboundOrderMapper outs;
    InventoryOutboundItemMapper outItems;
    InventoryStockMapper summaries;
    InkRawStockService rawStock;
    InkBatchService batchService;
    AtomicInteger outboundNumbers=new AtomicInteger();
    AtomicInteger batchNumbers=new AtomicInteger();

    @BeforeEach void setup() throws Exception {
        f=new InkBatchMysqlTest();f.setup();jdbc=f.jdbc;
        f.security.when(SecurityUtils::getUserId).thenReturn(1L);
        when(f.sequences.generateBusinessNumberByType(anyString(),anyString(),anyString(),anyInt()))
            .thenAnswer(c->String.format("OUT-261216-%04d",outboundNumbers.incrementAndGet()));
        when(f.sequences.generateBusinessNumberByType(eq("INK_BATCH"),anyString(),anyString(),anyInt(),anyLong()))
            .thenAnswer(c->String.format("INK-2612-%04d",batchNumbers.incrementAndGet()));
        tx=new TransactionTemplate(new DataSourceTransactionManager(f.source));
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        copyTable("inventory_stock_item");
        copyTable("inventory_transaction");
        copyTable("inventory_stock");
        copyTable("inventory_outbound_order");
        copyTable("inventory_outbound_item");
        jdbc.execute("CREATE TEMPORARY TABLE ink_usage(usage_id BIGINT AUTO_INCREMENT PRIMARY KEY,request_id VARCHAR(64),batch_id BIGINT,order_id BIGINT,order_no VARCHAR(50),tank_no VARCHAR(64),color_no VARCHAR(100),grams DECIMAL(15,3),used_by VARCHAR(64),used_at DATETIME(3),remark VARCHAR(300),create_time DATETIME(3))");
        jdbc.execute("CREATE TEMPORARY TABLE inventory_material(material_id BIGINT PRIMARY KEY,material_code VARCHAR(50),material_name VARCHAR(200),unit VARCHAR(20),material_meta VARCHAR(255),status TINYINT)");
        jdbc.execute("CREATE TEMPORARY TABLE inventory_item(inventory_item_id BIGINT PRIMARY KEY,item_type VARCHAR(20),source_id BIGINT,item_code VARCHAR(50),item_name VARCHAR(200),unit VARCHAR(20),status TINYINT)");
        // InkLocationFixtures 已创建临时 inventory_warehouse（3=WH-INK, 4=OTHER）；补 WH-RAW(id=2) 行作范围外对照。
        jdbc.update("INSERT INTO inventory_warehouse VALUES(2,'WH-RAW','1')");
        jdbc.update("INSERT INTO inventory_material VALUES(11,'INK-001','红墨','G','INK',1),(12,'INK-002','白墨','G','INK',1),(13,'AUX-001','辅料','G','AUX',1)");
        jdbc.update("INSERT INTO inventory_item VALUES(31,'MATERIAL',11,'INK-001','红墨','G',1),(32,'MATERIAL',12,'INK-002','白墨','G',1),(33,'MATERIAL',13,'AUX-001','辅料','G',1)");
        seedStock(501L,31L,11L,"INK-001","红墨",3L,"BATCH-A",new BigDecimal("3"),"2026-01-01",LocalDateTime.of(2026,12,1,8,0));
        seedStock(502L,31L,11L,"INK-001","红墨",3L,"BATCH-B",new BigDecimal("10"),"2026-06-01",LocalDateTime.of(2026,12,2,8,0));
        seedStock(503L,32L,12L,"INK-002","白墨",3L,"BATCH-C",new BigDecimal("10"),"2026-01-01",LocalDateTime.of(2026,12,1,8,0));

        var config=new MybatisConfiguration();config.setMapUnderscoreToCamelCase(true);
        for(var mapper:List.of(InventoryStockItemMapper.class,InventoryTransactionMapper.class,InventoryStockMapper.class,
                InventoryOutboundOrderMapper.class,InventoryOutboundItemMapper.class)) config.addMapper(mapper);
        var factory=new MybatisSqlSessionFactoryBean();factory.setConfiguration(config);factory.setDataSource(f.source);
        // create() 的普通明细走 XML batchInsert（RollFixture 的卷料路径用 insert 所以之前未加载 XML）。
        factory.setMapperLocations(new org.springframework.core.io.support.PathMatchingResourcePatternResolver()
            .getResources("classpath*:mapper/inventory/InventoryOutboundItemMapper.xml"));
        var session=new SqlSessionTemplate(factory.getObject());
        stocks=session.getMapper(InventoryStockItemMapper.class);
        transactions=session.getMapper(InventoryTransactionMapper.class);
        summaries=session.getMapper(InventoryStockMapper.class);
        outs=session.getMapper(InventoryOutboundOrderMapper.class);
        outItems=session.getMapper(InventoryOutboundItemMapper.class);
        var mutation=new InventoryStockMutationServiceImpl(stocks,summaries,transactions);
        var target=construct(InventoryOutboundServiceImpl.class);
        ReflectionTestUtils.setField(target,"outboundOrderMapper",outs);
        ReflectionTestUtils.setField(target,"outboundItemMapper",outItems);
        ReflectionTestUtils.setField(target,"stockItemMapper",stocks);
        ReflectionTestUtils.setField(target,"stockMutationService",mutation);
        // 011：撤销调配复用出库红冲，需要真实流水 mapper 回查原出库流水。
        ReflectionTestUtils.setField(target,"transactionMapper",transactions);
        ReflectionTestUtils.setField(target,"redisSequenceService",f.sequences);
        // batchInsert XML 未落 inventory_item_id，确认时按 materialId 反查物料并 ensure 库存物品（与生产一致）。
        var materialMapper=mock(InventoryMaterialMapper.class);
        for(var material:List.of(rawMaterial(11L,"INK-001","红墨"),rawMaterial(12L,"INK-002","白墨")))
            when(materialMapper.selectById(material.getMaterialId())).thenReturn(material);
        var itemService=mock(InventoryItemService.class);
        when(itemService.ensure(any(),anyLong(),anyString(),anyString(),any(),anyString())).thenAnswer(call->{
            long sourceId=call.getArgument(1);
            var item=new InventoryItem();
            item.setInventoryItemId(sourceId==11L?31L:32L);
            item.setItemType(InventoryItemTypeEnum.MATERIAL.getCode());
            item.setSourceId(sourceId);
            item.setItemCode(call.getArgument(2));
            item.setItemName(call.getArgument(3));
            item.setUnit(call.getArgument(5));
            item.setStatus(1);
            return item;
        });
        ReflectionTestUtils.setField(target,"materialMapper",materialMapper);
        ReflectionTestUtils.setField(target,"inventoryItemService",itemService);
        outbound=target;
        rawStock=new InkRawStockService(f.query,outbound);
        batchService=new InkBatchService(new InkBatchRepository(jdbc,f.json),f.query,f.json,f.sequences,f.ledger,rawStock);
    }
    @AfterEach void close(){if(f!=null)f.close();}

    void copyTable(String table) {
        String ddl=jdbc.queryForObject("SHOW CREATE TABLE "+table,(rs,n)->rs.getString(2));
        var kept=new ArrayList<String>();
        for(String line:ddl.split("\n")) if(!line.contains("FOREIGN KEY")) kept.add(line);
        String sql=String.join("\n",kept).replaceFirst("CREATE TABLE","CREATE TEMPORARY TABLE");
        sql=sql.replaceAll(",\\n\\)","\n)");
        jdbc.execute(sql);
    }
    void seedStock(long itemId,long inventoryItemId,long materialId,String code,String name,long warehouseId,
                   String batchNo,BigDecimal quantity,String expiry,LocalDateTime inboundAt) {
        String sql="INSERT INTO inventory_stock_item(item_id,inventory_item_id,material_id,material_code,material_name,warehouse_id,"
            +"location_id,batch_no,quantity,reserved_quantity,unit_cost,status,expiry_date,last_inbound_time) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?)";
        jdbc.update(sql,itemId,inventoryItemId,materialId,code,name,warehouseId,20L,batchNo,quantity,BigDecimal.ZERO,
            new BigDecimal("1"),1,java.sql.Date.valueOf(expiry),inboundAt);
    }
    <T> T run(Supplier<T> work){return tx.execute(status->work.get());}
    void action(Runnable work){run(()->{work.run();return null;});}
    InkBatchCommands.Save save(String tank,InkBatchStatus status,Integer revision,String reason,String... entries) {
        var materials=new ArrayList<InkBatchCommands.Material>();
        for(int i=0;i<entries.length;i+=2)
            materials.add(new InkBatchCommands.Material(Long.parseLong(entries[i]),"原料"+entries[i],new BigDecimal(entries[i+1])));
        return new InkBatchCommands.Save(tank,"C1","#000000","","A",null,null,null,null,null,"溶剂","测试员",
            LocalDate.of(2026,12,2),BigDecimal.ONE,status,revision,reason,materials);
    }
    long count(String sql,Object... args){Integer value=jdbc.queryForObject(sql,Integer.class,args);return value==null?0:value;}
    BigDecimal decimal(String sql,Object... args){return jdbc.queryForObject(sql,BigDecimal.class,args);}
    BigDecimal qty(long itemId){return decimal("SELECT quantity FROM inventory_stock_item WHERE item_id=?",itemId);}
    String key(){return UUID.randomUUID().toString();}
    InventoryMaterial rawMaterial(long id,String code,String name) {
        var material=new InventoryMaterial();material.setMaterialId(id);material.setMaterialCode(code);
        material.setMaterialName(name);material.setUnit("G");return material;
    }
    static <T> T construct(Class<T> type) throws Exception {
        var constructor=type.getConstructors()[0];
        return type.cast(constructor.newInstance(java.util.Arrays.stream(constructor.getParameterTypes()).map(t->mock(t)).toArray()));
    }

    @Test void enoughStockDeductsFifoWritesSourceOutboundAndTraceableTransactions() {
        var created=run(()->batchService.create(save("T1",InkBatchStatus.AVAILABLE,null,"","11","5","12","2")));
        long batchId=created.path("batchId").asLong();
        String batchNo=created.path("batchNo").asText();
        assertEquals("INK-2612-0001",batchNo);
        assertEquals(0,created.path("remainingGrams").decimalValue().compareTo(new BigDecimal("7")));
        assertEquals(1,count("SELECT COUNT(*) FROM ink_ledger WHERE batch_id=? AND transaction_type='IN'",batchId));
        assertEquals(1,count("SELECT COUNT(*) FROM inventory_outbound_order WHERE source_type='ink_batch' AND source_id=? AND source_no=?",batchId,batchNo));
        long outboundId=decimal("SELECT outbound_id FROM inventory_outbound_order WHERE source_type='ink_batch' AND source_id=?",batchId).longValue();
        String outboundNo=jdbc.queryForObject("SELECT outbound_no FROM inventory_outbound_order WHERE outbound_id=?",String.class,outboundId);
        assertEquals("ink_raw",jdbc.queryForObject("SELECT outbound_type FROM inventory_outbound_order WHERE outbound_id=?",String.class,outboundId));
        assertEquals(3L,jdbc.queryForObject("SELECT warehouse_id FROM inventory_outbound_order WHERE outbound_id=?",Long.class,outboundId));
        assertEquals(InventoryOrderStatusEnum.COMPLETED.getValue(),jdbc.queryForObject("SELECT order_status FROM inventory_outbound_order WHERE outbound_id=?",Integer.class,outboundId));
        assertEquals(2,count("SELECT COUNT(*) FROM inventory_outbound_item WHERE outbound_id=?",outboundId));
        assertEquals(0,qty(501L).signum());
        assertEquals(0,qty(502L).compareTo(new BigDecimal("8")));
        assertEquals(0,qty(503L).compareTo(new BigDecimal("8")));
        assertEquals(3,count("SELECT COUNT(*) FROM inventory_transaction WHERE source_type='ink_batch' AND source_id=? AND source_no=? AND warehouse_id=3 AND transaction_type='outbound'",outboundId,outboundNo));
        assertEquals(0,decimal("SELECT before_quantity FROM inventory_transaction WHERE source_type='ink_batch' AND source_id=? AND stock_item_id=501",outboundId).compareTo(new BigDecimal("3")));
        assertEquals(0,decimal("SELECT after_quantity FROM inventory_transaction WHERE source_type='ink_batch' AND source_id=? AND stock_item_id=501",outboundId).signum());
        assertEquals(0,decimal("SELECT quantity FROM inventory_transaction WHERE source_type='ink_batch' AND source_id=? AND stock_item_id=502",outboundId).compareTo(new BigDecimal("-2")));
        assertEquals(0,decimal("SELECT before_quantity FROM inventory_transaction WHERE source_type='ink_batch' AND source_id=? AND stock_item_id=502",outboundId).compareTo(new BigDecimal("10")));
        assertEquals(0,decimal("SELECT after_quantity FROM inventory_transaction WHERE source_type='ink_batch' AND source_id=? AND stock_item_id=502",outboundId).compareTo(new BigDecimal("8")));
        assertEquals(0,decimal("SELECT total_quantity FROM inventory_stock WHERE inventory_item_id=31").compareTo(new BigDecimal("8")));
        assertEquals(0,decimal("SELECT total_quantity FROM inventory_stock WHERE inventory_item_id=32").compareTo(new BigDecimal("8")));
        assertTrue(rawStock.hasDeducted(batchId));
    }

    @Test void shortageFailsWholeBatchWithMaterialAndShortfallAndLeavesNoRows() {
        jdbc.update("UPDATE inventory_stock_item SET quantity=1 WHERE item_id=501");
        jdbc.update("UPDATE inventory_stock_item SET quantity=0 WHERE item_id=502");
        var error=assertThrows(BusinessException.class,()->run(()->batchService.create(save("T1",InkBatchStatus.AVAILABLE,null,"","11","5"))));
        assertTrue(error.getMessage().contains("红墨"));
        assertTrue(error.getMessage().contains("缺 4.000 g"));
        assertEquals(0,count("SELECT COUNT(*) FROM ink_batch"));
        assertEquals(0,count("SELECT COUNT(*) FROM ink_batch_material"));
        assertEquals(0,count("SELECT COUNT(*) FROM ink_ledger"));
        assertEquals(0,count("SELECT COUNT(*) FROM inventory_outbound_order"));
        assertEquals(0,count("SELECT COUNT(*) FROM inventory_outbound_item"));
        assertEquals(0,count("SELECT COUNT(*) FROM inventory_transaction"));
        assertEquals(0,qty(501L).compareTo(BigDecimal.ONE));
        assertEquals(0,qty(502L).signum());
        assertEquals(0,count("SELECT COUNT(*) FROM inventory_stock"));
    }

    @Test void retryDoesNotDeductTwiceAndDuplicateSubmitIsRejectedWithoutStockChange() {
        var created=run(()->batchService.create(save("T1",InkBatchStatus.AVAILABLE,null,"","11","5","12","2")));
        long batchId=created.path("batchId").asLong();
        String batchNo=created.path("batchNo").asText();
        action(()->rawStock.deduct(batchId,batchNo,created.path("materials")));
        assertEquals(1,count("SELECT COUNT(*) FROM inventory_outbound_order WHERE source_type='ink_batch' AND source_id=?",batchId));
        assertEquals(3,count("SELECT COUNT(*) FROM inventory_transaction"));
        BigDecimal balance=decimal("SELECT SUM(quantity) FROM inventory_stock_item");
        assertThrows(BusinessException.class,()->run(()->batchService.create(save("T1",InkBatchStatus.AVAILABLE,null,"","11","5","12","2"))));
        assertEquals(1,count("SELECT COUNT(*) FROM ink_batch"));
        assertEquals(1,count("SELECT COUNT(*) FROM inventory_outbound_order"));
        assertEquals(3,count("SELECT COUNT(*) FROM inventory_transaction"));
        assertEquals(0,decimal("SELECT SUM(quantity) FROM inventory_stock_item").compareTo(balance));
    }

    @Test void voidDoesNotReturnRawAndRecipeChangeAfterDeductionIsRejected() {
        var created=run(()->batchService.create(save("T1",InkBatchStatus.AVAILABLE,null,"","11","5")));
        long batchId=created.path("batchId").asLong();
        int revision=created.path("revision").asInt();
        BigDecimal rawAfterCreate=decimal("SELECT SUM(quantity) FROM inventory_stock_item");
        long txAfterCreate=count("SELECT COUNT(*) FROM inventory_transaction");
        var recipeError=assertThrows(BusinessException.class,()->run(()->batchService.update(batchId,save("T1",InkBatchStatus.AVAILABLE,revision,"改配方","11","6"))));
        assertTrue(recipeError.getMessage().contains("已扣减原料库存"));
        assertEquals(1,count("SELECT COUNT(*) FROM inventory_outbound_order"));
        assertEquals(txAfterCreate,count("SELECT COUNT(*) FROM inventory_transaction"));
        assertEquals(0,decimal("SELECT SUM(quantity) FROM inventory_stock_item").compareTo(rawAfterCreate));
        var voided=run(()->batchService.update(batchId,save("T1",InkBatchStatus.VOID,revision,"作废报废","11","5")));
        assertEquals("VOID",voided.path("status").asText());
        assertEquals(0,voided.path("remainingGrams").decimalValue().signum());
        assertEquals(rawAfterCreate,decimal("SELECT SUM(quantity) FROM inventory_stock_item"));
        assertEquals(txAfterCreate,count("SELECT COUNT(*) FROM inventory_transaction"));
        assertEquals(1,count("SELECT COUNT(*) FROM inventory_outbound_order WHERE source_type='ink_batch' AND source_id=?",batchId));
        assertEquals(InventoryOrderStatusEnum.COMPLETED.getValue(),jdbc.queryForObject("SELECT order_status FROM inventory_outbound_order WHERE source_id=?",Integer.class,batchId));
    }

    @Test void mixCreateDeductsOnceAndRequestReplayDoesNotDeductAgain() throws Exception {
        Path root=Path.of(System.getProperty("user.dir")).toAbsolutePath();while(!Files.isDirectory(root.resolve("jjx-docs")))root=root.getParent();
        Path migrationFile=root.resolve("jjx-docs/sql/migrations/505_ink_demand.sql");
        if(!Files.exists(migrationFile))migrationFile=root.resolve("jjx-docs/sql/migrations/applied/505_ink_demand.sql");
        String migration=Files.readString(migrationFile);
        var blocks=Pattern.compile("CREATE TABLE IF NOT EXISTS ink_demand[^;]+;",Pattern.DOTALL).matcher(migration);
        int tables=0;
        while(blocks.find()){
            String ddl=blocks.group().replace("CREATE TABLE IF NOT EXISTS","CREATE TEMPORARY TABLE")
                .replaceAll("(?m)^\\s*CONSTRAINT fk_[^\\n]*\\n","");
            jdbc.execute(ddl);tables++;
        }
        assertEquals(4,tables);
        var demandQuery=new InkDemandQuery(jdbc,new InkLedgerQuery(jdbc),new InkKitService(f.query,f.json));
        var demandService=new InkDemandService(new InkDemandRepository(jdbc),demandQuery,new InkLedgerQuery(jdbc),new InkLedgerRepository(jdbc),
            batchService,f.sequences,jdbc,f.json);
        String request=key();
        var demand=run(()->demandService.create(new Create(Source.MANUAL,null,"",Nature.CONSUME,request,"",List.of(new Line("C1",new BigDecimal("5"))))));
        long lineId=((Number)InkDemandQuery.lines(demand).getFirst().get("lineId")).longValue();
        String mixKey=key();
        var mixInput=new MixCreate(save("T9",InkBatchStatus.AVAILABLE,null,"","11","4"),new Mix(mixKey,List.of(lineId)));
        var first=run(()->demandService.mixCreate(mixInput));
        long batchId=((Number)first.get("batchId")).longValue();
        assertFalse((Boolean)first.get("replayed"));
        assertEquals(1,count("SELECT COUNT(*) FROM ink_batch"));
        assertEquals(1,count("SELECT COUNT(*) FROM inventory_outbound_order WHERE source_type='ink_batch' AND source_id=?",batchId));
        assertEquals(0,decimal("SELECT SUM(quantity) FROM inventory_stock_item WHERE inventory_item_id=31").compareTo(new BigDecimal("9")));
        long txCount=count("SELECT COUNT(*) FROM inventory_transaction");
        var replay=run(()->demandService.mixCreate(mixInput));
        assertEquals(batchId,((Number)replay.get("batchId")).longValue());
        assertTrue((Boolean)replay.get("replayed"));
        assertEquals(1,count("SELECT COUNT(*) FROM ink_batch"));
        assertEquals(1,count("SELECT COUNT(*) FROM inventory_outbound_order"));
        assertEquals(txCount,count("SELECT COUNT(*) FROM inventory_transaction"));
        assertEquals(0,decimal("SELECT SUM(quantity) FROM inventory_stock_item WHERE inventory_item_id=31").compareTo(new BigDecimal("9")));
    }

    @Test void cancelReturnsRawToOriginalBatchesReversesInkInboundAndKeepsOriginalDocuments() {
        var created=run(()->batchService.create(save("T1",InkBatchStatus.AVAILABLE,null,"","11","5","12","2")));
        long batchId=created.path("batchId").asLong();
        long outboundId=decimal("SELECT outbound_id FROM inventory_outbound_order WHERE source_type='ink_batch' AND source_id=?",batchId).longValue();
        String outboundNo=jdbc.queryForObject("SELECT outbound_no FROM inventory_outbound_order WHERE outbound_id=?",String.class,outboundId);
        long inboundLedgerId=decimal("SELECT ledger_id FROM ink_ledger WHERE batch_id=? AND transaction_type='IN'",batchId).longValue();
        var cancelled=run(()->batchService.cancel(batchId,new InkBatchCommands.Cancel("未领用撤销")));
        assertEquals("CANCELLED",cancelled.path("status").asText());
        assertEquals(0,cancelled.path("remainingGrams").decimalValue().signum());
        assertEquals("CANCELLED",jdbc.queryForObject("SELECT status FROM ink_batch WHERE batch_id=?",String.class,batchId));
        assertEquals(0,decimal("SELECT remaining_grams FROM ink_batch WHERE batch_id=?",batchId).signum());
        // 油墨流水：原 IN 保留 + 一条 REVERSE 引用原 IN，结存归零；原配方明细保留
        assertEquals(1,count("SELECT COUNT(*) FROM ink_ledger WHERE batch_id=? AND transaction_type='IN'",batchId));
        assertEquals(1,count("SELECT COUNT(*) FROM ink_ledger WHERE batch_id=? AND transaction_type='REVERSE' AND reverse_of=?",batchId,inboundLedgerId));
        assertEquals(0,decimal("SELECT COALESCE(SUM(direction*grams),0) FROM ink_ledger WHERE batch_id=?",batchId).signum());
        assertEquals(2,count("SELECT COUNT(*) FROM ink_batch_material WHERE batch_id=?",batchId));
        // 原料退回原批次/库位，汇总同步
        assertEquals(0,qty(501L).compareTo(new BigDecimal("3")));
        assertEquals(0,qty(502L).compareTo(new BigDecimal("10")));
        assertEquals(0,qty(503L).compareTo(new BigDecimal("10")));
        assertEquals(0,decimal("SELECT total_quantity FROM inventory_stock WHERE inventory_item_id=31").compareTo(new BigDecimal("13")));
        assertEquals(0,decimal("SELECT total_quantity FROM inventory_stock WHERE inventory_item_id=32").compareTo(new BigDecimal("10")));
        // 原出库单保留且补红冲备注；红冲单独立存在，明细反向引用原明细
        assertEquals(2,count("SELECT COUNT(*) FROM inventory_outbound_order WHERE outbound_type='ink_raw'"));
        assertEquals(InventoryOrderStatusEnum.COMPLETED.getValue(),jdbc.queryForObject("SELECT order_status FROM inventory_outbound_order WHERE outbound_id=?",Integer.class,outboundId));
        assertTrue(jdbc.queryForObject("SELECT remark FROM inventory_outbound_order WHERE outbound_id=?",String.class,outboundId).contains("已被 "+outboundNo+"-R 红冲"));
        long reverseId=decimal("SELECT outbound_id FROM inventory_outbound_order WHERE source_type='outbound_reversal' AND source_id=?",outboundId).longValue();
        assertEquals(outboundNo+"-R",jdbc.queryForObject("SELECT outbound_no FROM inventory_outbound_order WHERE outbound_id=?",String.class,reverseId));
        assertEquals(-7,decimal("SELECT total_quantity FROM inventory_outbound_order WHERE outbound_id=?",reverseId).intValue());
        assertEquals(2,count("SELECT COUNT(*) FROM inventory_outbound_item WHERE outbound_id=?",reverseId));
        assertEquals(2,count("SELECT COUNT(*) FROM inventory_outbound_item WHERE outbound_id=? AND reversal_of_item_id IS NOT NULL",reverseId));
        // 原流水保留（3 条出库负数），新增 3 条红冲正数流水
        assertEquals(3,count("SELECT COUNT(*) FROM inventory_transaction WHERE source_type='ink_batch' AND source_id=?",outboundId));
        assertEquals(3,count("SELECT COUNT(*) FROM inventory_transaction WHERE source_type='outbound_reversal' AND source_id=? AND quantity>0",reverseId));
        assertEquals(0,decimal("SELECT quantity FROM inventory_transaction WHERE source_type='outbound_reversal' AND stock_item_id=501").compareTo(new BigDecimal("3")));
        // 详情带撤销原因与历史
        assertTrue(cancelled.path("history").get(cancelled.path("history").size()-1).path("reason").asText().contains("未领用撤销"));
        // 撤销后不能再改配方/编辑
        var editError=assertThrows(BusinessException.class,()->run(()->batchService.update(batchId,save("T1",InkBatchStatus.AVAILABLE,cancelled.path("revision").asInt(),"改配方","11","6","12","2"))));
        assertTrue(editError.getMessage().contains("已撤销"));
        // 重复撤销幂等：不新增流水/红冲单，原料不再变化
        long txCount=count("SELECT COUNT(*) FROM inventory_transaction");
        long ledgerCount=count("SELECT COUNT(*) FROM ink_ledger");
        var again=run(()->batchService.cancel(batchId,new InkBatchCommands.Cancel("再次撤销")));
        assertEquals("CANCELLED",again.path("status").asText());
        assertEquals(txCount,count("SELECT COUNT(*) FROM inventory_transaction"));
        assertEquals(ledgerCount,count("SELECT COUNT(*) FROM ink_ledger"));
        assertEquals(2,count("SELECT COUNT(*) FROM inventory_outbound_order"));
        assertEquals(0,qty(501L).compareTo(new BigDecimal("3")));
    }

    @Test void cancelRejectedAfterInkUsedAndVoidStillKeepsRawDeducted() {
        var created=run(()->batchService.create(save("T1",InkBatchStatus.AVAILABLE,null,"","11","5","12","2")));
        long batchId=created.path("batchId").asLong();
        action(()->f.ledger.writeOutbound(batchId,1L,"WO-1","req-1",BigDecimal.ONE,"领用","ink-test"));
        var error=assertThrows(BusinessException.class,()->run(()->batchService.cancel(batchId,new InkBatchCommands.Cancel("想撤销"))));
        assertTrue(error.getMessage().contains("不能撤销"));
        assertTrue(error.getMessage().contains("报废"));
        assertEquals("AVAILABLE",jdbc.queryForObject("SELECT status FROM ink_batch WHERE batch_id=?",String.class,batchId));
        assertEquals(0,decimal("SELECT remaining_grams FROM ink_batch WHERE batch_id=?",batchId).compareTo(new BigDecimal("6")));
        assertEquals(0,count("SELECT COUNT(*) FROM ink_ledger WHERE batch_id=? AND transaction_type='REVERSE'",batchId));
        assertEquals(0,count("SELECT COUNT(*) FROM inventory_outbound_order WHERE source_type='outbound_reversal'"));
        assertEquals(0,qty(501L).signum());
        assertEquals(0,qty(502L).compareTo(new BigDecimal("8")));
        // 只能报废：原料不退，只写 WRITE_OFF
        var latest=f.query.detail(batchId);
        var voided=run(()->batchService.update(batchId,save("T1",InkBatchStatus.VOID,latest.path("revision").asInt(),"领用后只能报废","11","5","12","2")));
        assertEquals("VOID",voided.path("status").asText());
        assertEquals(0,voided.path("remainingGrams").decimalValue().signum());
        assertEquals(1,count("SELECT COUNT(*) FROM ink_ledger WHERE batch_id=? AND transaction_type='WRITE_OFF'",batchId));
        assertEquals(0,count("SELECT COUNT(*) FROM inventory_outbound_order WHERE source_type='outbound_reversal'"));
        assertEquals(0,qty(501L).signum());
        assertEquals(0,qty(502L).compareTo(new BigDecimal("8")));
        assertEquals(3,count("SELECT COUNT(*) FROM inventory_transaction"));
    }

    @Test void cancelRejectedWhenInkUsageRecordExists() {
        var created=run(()->batchService.create(save("T1",InkBatchStatus.AVAILABLE,null,"","11","5","12","2")));
        long batchId=created.path("batchId").asLong();
        jdbc.update("INSERT INTO ink_usage(request_id,batch_id,order_id,order_no,tank_no,color_no,grams,used_by,used_at,remark,create_time) VALUES(?,?,?,?,?,?,?,?,NOW(3),?,NOW(3))","req-usage",batchId,1L,"WO-1","T1","C1",new BigDecimal("0.5"),"ink-test","登记");
        var error=assertThrows(BusinessException.class,()->run(()->batchService.cancel(batchId,new InkBatchCommands.Cancel("领用后退"))));
        assertTrue(error.getMessage().contains("领用记录"));
        assertEquals("AVAILABLE",jdbc.queryForObject("SELECT status FROM ink_batch WHERE batch_id=?",String.class,batchId));
        assertEquals(0,count("SELECT COUNT(*) FROM inventory_outbound_order WHERE source_type='outbound_reversal'"));
    }

    @Test void cancelRollsBackAllWhenRawOutboundReversalFails() {
        var created=run(()->batchService.create(save("T1",InkBatchStatus.AVAILABLE,null,"","11","5","12","2")));
        long batchId=created.path("batchId").asLong();
        jdbc.update("DELETE FROM inventory_stock_item WHERE item_id=501");
        var error=assertThrows(BusinessException.class,()->run(()->batchService.cancel(batchId,new InkBatchCommands.Cancel("失败回滚"))));
        assertTrue(error.getMessage().contains("批次不存在"));
        assertEquals("AVAILABLE",jdbc.queryForObject("SELECT status FROM ink_batch WHERE batch_id=?",String.class,batchId));
        assertEquals(0,decimal("SELECT remaining_grams FROM ink_batch WHERE batch_id=?",batchId).compareTo(new BigDecimal("7")));
        assertEquals(0,count("SELECT COUNT(*) FROM ink_ledger WHERE batch_id=? AND transaction_type='REVERSE'",batchId));
        assertEquals(0,count("SELECT COUNT(*) FROM inventory_outbound_order WHERE source_type='outbound_reversal'"));
        assertEquals(1,count("SELECT COUNT(*) FROM inventory_outbound_order"));
        assertFalse(jdbc.queryForObject("SELECT COALESCE(remark,'') FROM inventory_outbound_order WHERE source_type='ink_batch'",String.class).contains("红冲"));
        assertEquals(0,qty(502L).compareTo(new BigDecimal("8")));
        assertEquals(3,count("SELECT COUNT(*) FROM inventory_transaction"));
        assertFalse(jdbc.queryForObject("SELECT content_json FROM ink_batch WHERE batch_id=?",String.class,batchId).contains("失败回滚"));
    }

    @Test void repeatedVoidIsIdempotentAndVoidedCannotBeCancelled() {
        var created=run(()->batchService.create(save("T1",InkBatchStatus.AVAILABLE,null,"","11","5","12","2")));
        long batchId=created.path("batchId").asLong();
        int revision=created.path("revision").asInt();
        var voided=run(()->batchService.update(batchId,save("T1",InkBatchStatus.VOID,revision,"报废","11","5","12","2")));
        assertEquals("VOID",voided.path("status").asText());
        long writeOffs=count("SELECT COUNT(*) FROM ink_ledger WHERE batch_id=? AND transaction_type='WRITE_OFF'",batchId);
        long ledgerCount=count("SELECT COUNT(*) FROM ink_ledger");
        BigDecimal rawQty=decimal("SELECT SUM(quantity) FROM inventory_stock_item");
        // 重复报废幂等：即使 revision 已过期也返回当前记录，不重复写 WRITE_OFF
        var again=run(()->batchService.update(batchId,save("T1",InkBatchStatus.VOID,revision,"重复报废","11","5","12","2")));
        assertEquals("VOID",again.path("status").asText());
        assertEquals(writeOffs,count("SELECT COUNT(*) FROM ink_ledger WHERE batch_id=? AND transaction_type='WRITE_OFF'",batchId));
        assertEquals(ledgerCount,count("SELECT COUNT(*) FROM ink_ledger"));
        assertEquals(0,rawQty.compareTo(decimal("SELECT SUM(quantity) FROM inventory_stock_item")));
        var cancelError=assertThrows(BusinessException.class,()->run(()->batchService.cancel(batchId,new InkBatchCommands.Cancel("想撤销"))));
        assertTrue(cancelError.getMessage().contains("不能撤销"));
    }

    @Test void rawStockQueryShowsWhinkAvailableAndReportsUnsupportedUnit() {
        jdbc.update("UPDATE inventory_stock_item SET reserved_quantity=1 WHERE item_id=501");
        var rows=f.query.rawStock(List.of(11L,12L,13L));
        assertEquals(3,rows.size());
        var ink=rows.stream().filter(r->r.materialId()==11L).findFirst().orElseThrow();
        assertTrue(ink.supported());
        assertEquals(0,ink.available().compareTo(new BigDecimal("12")));
        var auxiliary=rows.stream().filter(r->r.materialId()==13L).findFirst().orElseThrow();
        assertFalse(auxiliary.supported());
        assertTrue(auxiliary.message().contains("INK"));
        jdbc.update("UPDATE inventory_material SET unit='KG' WHERE material_id=12");
        var kg=f.query.rawStock(List.of(12L)).getFirst();
        assertFalse(kg.supported());
        assertTrue(kg.message().contains("仅支持按克"));
    }

    @Test void stockOutsideWhinkAndNonGramMaterialAreRejectedWithoutSideEffects() {
        seedStock(504L,31L,11L,"INK-001","红墨",2L,"BATCH-OUTSIDE",new BigDecimal("5"),"2026-01-01",LocalDateTime.of(2026,12,1,9,0));
        var outside=assertThrows(BusinessException.class,()->run(()->batchService.create(save("T1",InkBatchStatus.AVAILABLE,null,"","11","2"))));
        assertTrue(outside.getMessage().contains("WH-INK 以外"));
        assertEquals(0,count("SELECT COUNT(*) FROM ink_batch"));
        assertEquals(0,count("SELECT COUNT(*) FROM inventory_transaction"));
        assertEquals(0,qty(504L).compareTo(new BigDecimal("5")));
        jdbc.update("DELETE FROM inventory_stock_item WHERE item_id=504");
        jdbc.update("UPDATE inventory_material SET unit='KG' WHERE material_id=12");
        var unitError=assertThrows(BusinessException.class,()->run(()->batchService.create(save("T2",InkBatchStatus.AVAILABLE,null,"","12","1"))));
        assertTrue(unitError.getMessage().contains("仅支持按克"));
        assertEquals(0,count("SELECT COUNT(*) FROM ink_batch"));
        assertEquals(0,count("SELECT COUNT(*) FROM inventory_transaction"));
    }
}