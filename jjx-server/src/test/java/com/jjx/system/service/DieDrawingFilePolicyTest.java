package com.jjx.system.service;

import com.jjx.common.exception.BusinessException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 刀模图纸类型白名单（dev-20261211-024）。 */
class DieDrawingFilePolicyTest {

    @Test
    void allowsWhitelistedDieDrawingExtensions() {
        for (String name : List.of("a.emf", "b.PDF", "c.dwg", "d.png", "e.JPG", "f.jpeg")) {
            assertDoesNotThrow(() -> DieDrawingFilePolicy.check("DIE_DRAWING", null, name), name);
        }
    }

    @Test
    void rejectsOtherExtensions() {
        BusinessException error = assertThrows(BusinessException.class,
                () -> DieDrawingFilePolicy.check("DIE_DRAWING", null, "tool.exe"));
        assertTrue(error.getMessage().contains("EMF"));
    }

    @Test
    void rejectsMissingExtension() {
        assertThrows(BusinessException.class,
                () -> DieDrawingFilePolicy.check("DIE_DRAWING", null, "README"));
    }

    @Test
    void appliesToDieSourceEvenWhenCategoryMissing() {
        assertThrows(BusinessException.class,
                () -> DieDrawingFilePolicy.check(null, "engineering_die", "bundle.zip"));
    }

    @Test
    void leavesOtherAttachmentsUntouched() {
        assertDoesNotThrow(() -> DieDrawingFilePolicy.check("OTHER", "product", "tool.exe"));
        assertDoesNotThrow(() -> DieDrawingFilePolicy.check(null, null, "tool.exe"));
    }

    @Test
    void extensionIsLowerCaseAndKeepsLastSegment() {
        assertEquals("emf", DieDrawingFilePolicy.extension("a.b.EMF"));
        assertEquals("", DieDrawingFilePolicy.extension("a."));
        assertEquals("", DieDrawingFilePolicy.extension(null));
    }
}
