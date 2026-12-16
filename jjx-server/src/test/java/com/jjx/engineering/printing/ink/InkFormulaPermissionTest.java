package com.jjx.engineering.printing.ink;

import cn.dev33.satoken.annotation.SaCheckPermission;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

/** dev-20261216-018：配方读写权限分离——仅持有 ink:view 不能进入任何配方写接口。 */
class InkFormulaPermissionTest {
    private static SaCheckPermission permission(String name, Class<?>... types) {
        try {
            Method method = InkFormulaController.class.getDeclaredMethod(name, types);
            return method.getAnnotation(SaCheckPermission.class);
        } catch (NoSuchMethodException error) {
            throw new AssertionError("InkFormulaController 缺少方法 " + name, error);
        }
    }

    @Test
    void readEndpointsOnlyAcceptInkView() {
        String[] names = {"list", "enabled", "lastBatch", "detail"};
        Class<?>[][] types = {
                {String.class, String.class, Integer.class, int.class, int.class},
                {String.class},
                {String.class},
                {long.class},
        };
        for (int i = 0; i < names.length; i++) {
            SaCheckPermission annotation = permission(names[i], types[i]);
            assertNotNull(annotation, names[i]);
            assertArrayEquals(new String[]{"ink:view"}, annotation.value(), names[i]);
        }
    }

    @Test
    void writeEndpointsRequireInkEditAndNotViewOnly() {
        SaCheckPermission create = permission("create", InkFormulaCommands.Save.class);
        SaCheckPermission update = permission("update", long.class, InkFormulaCommands.Save.class);
        SaCheckPermission status = permission("status", long.class, InkFormulaCommands.Status.class);
        SaCheckPermission delete = permission("delete", long.class);
        for (var annotation : new SaCheckPermission[]{create, update, status, delete}) {
            assertNotNull(annotation);
            assertEquals(Arrays.asList("ink:edit"), Arrays.asList(annotation.value()));
            assertFalse(Arrays.asList(annotation.value()).contains("ink:view"));
        }
    }
}
