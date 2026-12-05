package com.jjx.inventory;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.inventory.domain.InventoryWarehouse;
import com.jjx.inventory.dto.save.WarehouseSaveDTO;
import com.jjx.inventory.dto.update.WarehouseUpdateDTO;
import com.jjx.inventory.dto.vo.WarehouseVO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeanUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 仓库保存契约：前端提交 remark 时不再 400，并能保存/回显（任务码 dev-20261205-002）。 */
class WarehouseRemarkContractTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void saveDtoAcceptsRemarkField() throws Exception {
        var dto = json.readValue(
                "{\"warehouseCode\":\"W1\",\"warehouseName\":\"一号仓\",\"remark\":\"靠近门\"}",
                WarehouseSaveDTO.class);
        assertEquals("靠近门", dto.getRemark());
    }

    @Test
    void updateDtoAcceptsRemarkField() throws Exception {
        var dto = json.readValue("{\"warehouseId\":1,\"remark\":\"靠近门\"}", WarehouseUpdateDTO.class);
        assertEquals(1L, dto.getWarehouseId());
        assertEquals("靠近门", dto.getRemark());
    }

    @Test
    void remarkSavedOnEntityAndReturnedByVo() {
        var warehouse = new InventoryWarehouse();
        warehouse.setRemark("靠近门");
        var vo = new WarehouseVO();
        BeanUtils.copyProperties(warehouse, vo);
        assertEquals("靠近门", vo.getRemark());
    }
}
