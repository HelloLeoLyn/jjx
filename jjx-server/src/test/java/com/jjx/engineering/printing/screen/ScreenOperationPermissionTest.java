package com.jjx.engineering.printing.screen;
import cn.dev33.satoken.annotation.SaCheckPermission;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class ScreenOperationPermissionTest {
    @Test void operationAndPickerPermissionsMatchTheirButtons() throws Exception {
        assertPermission("createPlate","engineering:screen-resource:make",ScreenCommands.class);
        assertPermission("usableCopies","engineering:screen-resource:make",String.class,int.class,int.class);
        assertPermission("products","engineering:screen-resource:view",String.class,int.class,int.class);
        assertPermission("product","engineering:screen-resource:view",long.class);
        assertPermission("releasePlate","engineering:screen-resource:release",long.class,ScreenCommands.class);
        assertPermission("failPlate","engineering:screen-resource:release",long.class,ScreenCommands.class);
        assertPermission("washPlate","engineering:screen-resource:wash",long.class,ScreenCommands.class);
        assertPermission("scrapPlate","engineering:resource:maintain",long.class,ScreenCommands.class);
    }
    private void assertPermission(String method,String permission,Class<?>...types) throws Exception {
        assertArrayEquals(new String[]{permission},ScreenController.class.getMethod(method,types).getAnnotation(SaCheckPermission.class).value());
    }
}
