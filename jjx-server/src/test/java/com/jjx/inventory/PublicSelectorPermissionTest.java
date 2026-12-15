package com.jjx.inventory;

import cn.dev33.satoken.annotation.SaCheckLogin;
import cn.dev33.satoken.annotation.SaCheckPermission;
import com.jjx.inventory.controller.InventoryMaterialCategoryController;
import com.jjx.inventory.controller.InventoryStockController;
import com.jjx.inventory.controller.InventoryStorageLocationController;
import com.jjx.inventory.controller.InventoryWarehouseController;
import com.jjx.inventory.dto.vo.StockOptionVO;
import com.jjx.inventory.master.MaterialMasterController;
import com.jjx.purchase.controller.PurchaseSupplierController;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** dev-20261215-014：公共选择器/预览接口权限统一。 */
class PublicSelectorPermissionTest {
    private static Method method(Class<?> type, String name) {
        return Arrays.stream(type.getDeclaredMethods()).filter(m -> m.getName().equals(name))
                .findFirst().orElseThrow();
    }

    private static void assertLogin(Class<?> type, String name) {
        assertNotNull(method(type, name).getAnnotation(SaCheckLogin.class), type.getSimpleName() + "." + name);
    }

    @Test
    void materialPreviewAllowsAddOrEdit() {
        List<String> names = List.of("previewSpecification", "fieldOptions", "renderSpecification",
                "renderNaming", "renderModel", "previewNaming", "renameChanges");
        for (String name : names) {
            SaCheckPermission permission = method(MaterialMasterController.class, name)
                    .getAnnotation(SaCheckPermission.class);
            assertNotNull(permission, name);
            assertTrue(Arrays.asList(permission.value()).contains("inventory:material:add"), name);
            assertTrue(Arrays.asList(permission.value()).contains("inventory:material:edit"), name);
        }
    }

    @Test
    void referenceSelectorsAreLoginReadable() {
        assertLogin(PurchaseSupplierController.class, "list");
        assertLogin(PurchaseSupplierController.class, "getActiveSuppliers");
        assertLogin(InventoryWarehouseController.class, "getAllEnabled");
        assertLogin(InventoryWarehouseController.class, "getOptions");
        assertLogin(InventoryMaterialCategoryController.class, "getTree");
        assertLogin(InventoryStorageLocationController.class, "getOptions");
        assertLogin(InventoryStorageLocationController.class, "getAllEnabled");
        assertLogin(InventoryStockController.class, "selector");
    }

    @Test
    void stockSelectorDoesNotExposeCost() throws Exception {
        assertEquals(9, StockOptionVO.class.getDeclaredFields().length);
        assertThrows(NoSuchFieldException.class, () -> StockOptionVO.class.getDeclaredField("totalCost"));
        assertThrows(NoSuchFieldException.class, () -> StockOptionVO.class.getDeclaredField("avgUnitCost"));
    }
}
