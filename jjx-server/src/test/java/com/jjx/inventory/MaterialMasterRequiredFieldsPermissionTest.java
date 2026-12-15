package com.jjx.inventory;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.annotation.SaMode;
import com.jjx.inventory.master.MaterialMasterController;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/** dev-20261215-009：新增/编辑物料加载必填字段允许物料新增/编辑或分类列表权限。 */
class MaterialMasterRequiredFieldsPermissionTest {
    @Test
    void requiredFieldsAcceptsMaterialAddOrEditOrCategoryList() throws Exception {
        Method method = MaterialMasterController.class.getMethod("requiredFields", Long.class);
        SaCheckPermission permission = method.getAnnotation(SaCheckPermission.class);
        assertNotNull(permission);
        assertArrayEquals(new String[]{
                "inventory:material:add",
                "inventory:material:edit",
                "inventory:category:list"
        }, permission.value());
        assertEquals(SaMode.OR, permission.mode());
    }
}
