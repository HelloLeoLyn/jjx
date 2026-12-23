package com.jjx.engineering.printing.ink;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.system.domain.dto.SysDictItemDTO;
import com.jjx.system.service.SysDictService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;
import java.sql.DriverManager;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** MySQL连接内临时表；公共字典服务写入以同表夹具模拟，不调用Redis。 */
@EnabledIfEnvironmentVariable(named="JJX_COLOR_ARCHIVE_MYSQL",matches="1")
class ColorArchiveMysqlTest {
    SingleConnectionDataSource source;JdbcTemplate db;TransactionTemplate tx;
    ColorArchiveService service;InkBatchRepository batches;ObjectMapper json=new ObjectMapper();
    @BeforeEach void setup() throws Exception {
        source=new SingleConnectionDataSource(DriverManager.getConnection("jdbc:mysql://127.0.0.1:3306/jjx_erp_db?useSSL=false&allowPublicKeyRetrieval=true","root","123456"),true);
        db=new JdbcTemplate(source);tx=new TransactionTemplate(new DataSourceTransactionManager(source));
        db.execute("CREATE TEMPORARY TABLE sys_dict(dict_id BIGINT PRIMARY KEY,dict_code VARCHAR(50),deleted INT,tenant_id BIGINT)");
        db.execute("CREATE TEMPORARY TABLE sys_dict_item(item_id BIGINT AUTO_INCREMENT PRIMARY KEY,dict_code VARCHAR(50),item_key VARCHAR(100),item_value VARCHAR(50),label VARCHAR(100),remark VARCHAR(500),ext_data TEXT,sort_order INT,is_active INT,deleted INT DEFAULT 0,tenant_id BIGINT DEFAULT 1)");
        db.execute("CREATE TEMPORARY TABLE ink_batch(batch_id BIGINT AUTO_INCREMENT PRIMARY KEY,tank_no VARCHAR(64),location_id BIGINT,slot_no INT,batch_no VARCHAR(64),color_no VARCHAR(100),product_id BIGINT,source_type VARCHAR(32),source_id BIGINT,source_no VARCHAR(64),source_process VARCHAR(200),status VARCHAR(32),remaining_grams DECIMAL(15,3),revision INT,content_json JSON,create_by VARCHAR(64),update_by VARCHAR(64),create_time DATETIME,update_time DATETIME)");
        db.execute("CREATE TEMPORARY TABLE ink_batch_material(batch_id BIGINT,line_no INT,material_id BIGINT,material_name VARCHAR(100),weight_grams DECIMAL(15,3))");
        InkLocationFixtures.setup(db);
        db.update("INSERT INTO sys_dict VALUES(1,'engineering_color',0,1)");
        var dictionaries=mock(SysDictService.class);
        when(dictionaries.insertDictItem(any())).thenAnswer(call->{
            SysDictItemDTO d=call.getArgument(0);
            return db.update("INSERT INTO sys_dict_item(dict_code,item_key,item_value,label,remark,ext_data,is_active,sort_order) VALUES(?,?,?,?,?,?,?,?)",d.getDictCode(),d.getItemKey(),d.getItemValue(),d.getLabel(),d.getRemark(),d.getExtData(),d.getIsActive(),d.getSortOrder());
        });
        when(dictionaries.updateDictItem(any())).thenAnswer(call->{
            SysDictItemDTO d=call.getArgument(0);
            return db.update("UPDATE sys_dict_item SET item_value=COALESCE(?,item_value),label=COALESCE(?,label),remark=COALESCE(?,remark),ext_data=COALESCE(?,ext_data),is_active=? WHERE item_id=?",d.getItemValue(),d.getLabel(),d.getRemark(),d.getExtData(),d.getIsActive(),d.getItemId());
        });
        service=new ColorArchiveService(new ColorArchiveRepository(db),dictionaries,json);
        batches=new InkBatchRepository(db,json);
    }
    @AfterEach void close() { source.destroy(); }
    void create() { tx.execute(s->{service.save(null,new ColorArchiveService.Input("pantone 032c","红色","红","#ef3340"));return null;}); }
    com.fasterxml.jackson.databind.node.ObjectNode batch(String color) {
        var b=json.createObjectNode().put("tankNo","A1").put("batchNo","INK-TEST").put("colorNo",color).put("status","AVAILABLE").put("remainingGrams",10);b.putArray("materials");return b;
    }
    @SuppressWarnings("unchecked")
    static List<Map<String,Object>> records(Map<String,Object> page) { return (List<Map<String,Object>>)page.get("records"); }
    @Test void archiveIsUppercaseAndSelectableWithHex() {
        create();assertEquals("PANTONE 032C",ColorSampleQuery.requireActive(db,"pantone 032 c"));
        var rows=new ColorSampleQuery(db,json).list("032",100);
        assertEquals("#EF3340",rows.getFirst().get("hex"));
        assertEquals(List.of("红"),rows.getFirst().get("groups"));
        long id=tx.execute(s->batches.create(batch("pantone 032c"),"tester"));
        assertEquals("PANTONE 032C",db.queryForObject("SELECT color_no FROM ink_batch WHERE batch_id=?",String.class,id));
    }
    @Test void archiveReturnsReferenceCodeBookSourceAndFiltersByBookAndActive() {
        tx.execute(s->{
            service.save(null,new ColorArchiveService.Input("PANTONE 186 C","PANTONE 186 C","红","#c8102e","PANTONE C","REFERENCE"));
            service.save(null,new ColorArchiveService.Input("RAL 9011","RAL 9011","灰","#292C2F","RAL Classic","MANUAL"));
            return null;
        });
        var cBook=service.list("",null,"PANTONE C",1,10);
        assertEquals(1,cBook.get("total"));
        @SuppressWarnings("unchecked") var cRows=(List<Map<String,Object>>)cBook.get("records");
        assertEquals("PANTONE 186 C",cRows.getFirst().get("code"));
        assertEquals("PANTONE C",cRows.getFirst().get("book"));
        assertEquals("REFERENCE",cRows.getFirst().get("source"));
        assertEquals("#C8102E",cRows.getFirst().get("hex"));
        assertEquals(List.of("红"),cRows.getFirst().get("groups"));
        var samples=new ColorSampleQuery(db,json).list("186",100);
        assertEquals("PANTONE 186 C",samples.getFirst().get("code"));
        assertEquals("PANTONE C",samples.getFirst().get("book"));
        assertEquals("#C8102E",samples.getFirst().get("hex"));
        assertEquals(List.of("红"),samples.getFirst().get("groups"));
        tx.execute(s->{service.active(1,false);return null;});
        assertEquals(0,service.list("",true,"PANTONE C",1,10).get("total"));
        var disabled=service.list("",false,"PANTONE C",1,10);
        assertEquals(1,disabled.get("total"));
        @SuppressWarnings("unchecked") var disabledRows=(List<Map<String,Object>>)disabled.get("records");
        assertEquals("PANTONE 186 C",disabledRows.getFirst().get("code"));
        assertEquals("PANTONE C",disabledRows.getFirst().get("book"));
        assertEquals("REFERENCE",disabledRows.getFirst().get("source"));
    }
    @Test void arbitraryUnregisteredColorCannotBeSavedThroughRepository() {
        assertThrows(BusinessException.class,()->tx.execute(s->batches.create(batch("ANYTHING"),"tester")));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM ink_batch",Integer.class));
        var before=new InkBatchRepository.Batch(1,1,InkBatchStatus.AVAILABLE,batch("ANYTHING"));
        assertThrows(BusinessException.class,()->tx.execute(s->{batches.update(before,batch("ANYTHING"),"tester");return null;}));
    }
    @Test void disabledArchiveCannotBeSelectedOrSavedAndHistoryStays() {
        create();tx.execute(s->{service.active(1,false);return null;});
        assertTrue(new ColorSampleQuery(db,json).list("",100).isEmpty());
        assertThrows(BusinessException.class,()->tx.execute(s->batches.create(batch("PANTONE 032C"),"tester")));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM sys_dict_item",Integer.class));
        tx.execute(s->{service.active(1,true);return null;});
        assertEquals("PANTONE 032C",ColorSampleQuery.requireActive(db,"pantone 032c"));
    }
    @Test void caseAndReferenceSuffixWhitespaceCannotCreateSecondIdentity() {
        create();assertThrows(BusinessException.class,()->tx.execute(s->{service.save(null,new ColorArchiveService.Input("PANTONE 032 C","duplicate","",null));return null;}));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM sys_dict_item",Integer.class));
    }
    @Test void editPreservesOtherDictionaryMetadataAndIdentityCannotBeRenamed() throws Exception {
        create();db.update("UPDATE sys_dict_item SET ext_data='{\"hex\":\"#FFFFFF\",\"other\":123}' WHERE item_id=1");
        tx.execute(s->{service.save(1L,new ColorArchiveService.Input("pantone 032c","新版名称","组","#123456"));return null;});
        String ext=db.queryForObject("SELECT ext_data FROM sys_dict_item",String.class);
        assertTrue(ext.contains("\"other\":123"));
        assertEquals(List.of("组"),json.convertValue(json.readTree(ext).get("groups"),List.class));
        assertEquals("",db.queryForObject("SELECT remark FROM sys_dict_item",String.class));
        assertThrows(BusinessException.class,()->service.save(1L,new ColorArchiveService.Input("NEW-CODE","新号","",null)));
        assertThrows(BusinessException.class,()->service.save(null,new ColorArchiveService.Input("OTHER","新号","","bad")));
    }
    @Test void groupFilteringIsExactBeforePagingAndOptionsIncludeOtherPagesAndCustomGroups() {
        for(int i=1;i<=25;i++) db.update("INSERT INTO sys_dict_item(dict_code,item_key,item_value,label,remark,ext_data,is_active,sort_order) VALUES('engineering_color',?,?,?,?,'{\"book\":\"RAL Classic\"}',1,?)",
                "K"+i,"RAL "+i,"RAL "+i,i%2==0?"红":"红/粉",i);
        db.update("INSERT INTO sys_dict_item(dict_code,item_key,item_value,remark,ext_data,is_active,sort_order) VALUES"
                + "('engineering_color','CUSTOM','CUSTOM','客户专用','{}',0,30),('engineering_color','EMPTY','EMPTY','','{}',1,31)");
        var first=service.list("",true,"RAL Classic",List.of("红"),false,1,5);
        var second=service.list("",true,"RAL Classic",List.of("红"),false,2,5);
        assertEquals(12,first.get("total"));
        @SuppressWarnings("unchecked") var firstRows=(List<Map<String,Object>>)first.get("records");
        @SuppressWarnings("unchecked") var secondRows=(List<Map<String,Object>>)second.get("records");
        assertEquals(5,firstRows.size());assertEquals(5,secondRows.size());
        assertTrue(firstRows.stream().allMatch(row->List.of("红").equals(row.get("groups"))));
        assertNotEquals(firstRows.getFirst().get("id"),secondRows.getFirst().get("id"));
        assertTrue(((List<?>)first.get("groups")).containsAll(List.of("黄","绿","白","客户专用","红/粉")));
        assertEquals(1,service.list("",true,null,null,true,1,20).get("total"));
        assertEquals(0,service.list("",true,null,List.of("客户专用"),false,1,20).get("total"));
        assertEquals(1,service.list("",false,null,List.of("客户专用"),false,1,20).get("total"));
        assertEquals(1,service.list("RAL 24",true,"RAL Classic",List.of("红"),false,1,20).get("total"));
        assertThrows(BusinessException.class,()->service.list("",null,null,List.of("红"),true,1,20));
    }
    @Test void groupAliasesNormalizeOnSaveWhileCustomGroupsAndOtherMetadataRemain() {
        tx.execute(s->{service.save(null,new ColorArchiveService.Input("TEST-1","test"," 黄色组 ","#AABBCC","客户色卡","MANUAL"));return null;});
        assertEquals("",db.queryForObject("SELECT remark FROM sys_dict_item WHERE item_id=1",String.class));
        assertEquals(List.of("黄"),records(service.list("TEST-1",true,null,null,false,1,20)).getFirst().get("groups"));
        tx.execute(s->{service.save(1L,new ColorArchiveService.Input("TEST-1","test","黄系","#AABBCC","客户色卡","MANUAL"));return null;});
        assertEquals(List.of("黄"),records(service.list("TEST-1",true,null,null,false,1,20)).getFirst().get("groups"));
        tx.execute(s->{service.save(1L,new ColorArchiveService.Input("TEST-1","test","客户专用色组","#AABBCC","客户色卡","MANUAL"));return null;});
        assertEquals("",db.queryForObject("SELECT remark FROM sys_dict_item WHERE item_id=1",String.class));
        assertEquals(List.of("客户专用色组"),records(service.list("TEST-1",true,null,null,false,1,20)).getFirst().get("groups"));
        assertEquals(1,service.list("",true,"客户色卡",List.of("客户专用色组"),false,1,20).get("total"));
        tx.execute(s->{service.save(null,new ColorArchiveService.Input("TEST-2","test",null,List.of(" 黄色组 ","黄","客户专用色组","客户专用色组"),"#AABBCC","客户色卡","MANUAL"));return null;});
        assertEquals(List.of("黄","客户专用色组"),records(service.list("TEST-2",true,null,null,false,1,20)).getFirst().get("groups"));
    }
    @Test void multipleGroupsUseJsonArrayReadAnyFilterAndKeepLegacyRemarkCompatible() throws Exception {
        tx.execute(s->{
            service.save(null,new ColorArchiveService.Input("MULTI-1","多组一",null,List.of("蓝","绿","客户专用色组"),"#112233","PANTONE C","MANUAL"));
            service.save(null,new ColorArchiveService.Input("MULTI-2","多组二",null,List.of("棕","客户专用色组"),"#445566","PANTONE C","MANUAL"));
            service.save(null,new ColorArchiveService.Input("SINGLE","单组","黄","#778899","PANTONE C","MANUAL"));
            return null;
        });
        String multiExt=db.queryForObject("SELECT ext_data FROM sys_dict_item WHERE item_key='MULTI-1'",String.class);
        JsonNode multiGroups=json.readTree(multiExt).get("groups");
        assertTrue(multiGroups.isArray());
        assertEquals(List.of("蓝","绿","客户专用色组"),json.convertValue(multiGroups,List.class));
        assertEquals("",db.queryForObject("SELECT remark FROM sys_dict_item WHERE item_key='MULTI-1'",String.class));
        assertEquals(List.of("蓝","绿","客户专用色组"),records(service.list("MULTI-1",true,"PANTONE C",null,false,1,20)).getFirst().get("groups"));
        assertEquals(2,service.list("",true,"PANTONE C",List.of("绿","棕"),false,1,20).get("total"));
        assertEquals(2,service.list("",true,"PANTONE C",List.of("客户专用色组"),false,1,20).get("total"));
        assertEquals(1,service.list("",true,"PANTONE C",List.of("蓝"),false,1,20).get("total"));
        assertEquals(0,service.list("",true,"PANTONE C",List.of("紫"),false,1,20).get("total"));
        assertEquals(2,service.list("客户专用",true,"PANTONE C",null,false,1,20).get("total"));
        var page=service.list("",true,"PANTONE C",null,false,1,20);
        assertTrue(((List<?>)page.get("groups")).containsAll(List.of("蓝","绿","棕","客户专用色组","黄")));
        // 旧 remark 单值数据无需迁移即可读取和筛选；编辑时落入 groups 并清空 remark。
        db.update("INSERT INTO sys_dict_item(dict_code,item_key,item_value,label,remark,ext_data,is_active,sort_order) VALUES('engineering_color','OLD','OLD','OLD','旧组','{\"book\":\"PANTONE C\"}',1,40)");
        long oldId=db.queryForObject("SELECT item_id FROM sys_dict_item WHERE dict_code='engineering_color' AND item_key='OLD'",Long.class);
        assertEquals(List.of("旧组"),records(service.list("OLD",true,"PANTONE C",null,false,1,20)).getFirst().get("groups"));
        assertEquals(1,service.list("",true,"PANTONE C",List.of("旧组"),false,1,20).get("total"));
        tx.execute(s->{service.save(oldId,new ColorArchiveService.Input("OLD","OLD",null,List.of("旧组","客户专用色组"),"#123456","PANTONE C","MANUAL"));return null;});
        assertEquals("",db.queryForObject("SELECT remark FROM sys_dict_item WHERE item_id=?",String.class,oldId));
        assertEquals(List.of("旧组","客户专用色组"),records(service.list("OLD",true,"PANTONE C",null,false,1,20)).getFirst().get("groups"));
        tx.execute(s->{service.save(oldId,new ColorArchiveService.Input("OLD","OLD",null,List.of(),"#123456","PANTONE C","MANUAL"));return null;});
        assertEquals(List.of(),records(service.list("OLD",true,"PANTONE C",null,false,1,20)).getFirst().get("groups"));
        assertEquals(1,service.list("OLD",true,"PANTONE C",null,true,1,20).get("total"));
    }
}
