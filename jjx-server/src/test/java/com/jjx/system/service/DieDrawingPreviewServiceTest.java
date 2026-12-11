package com.jjx.system.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 刀模 EMF 预览的编号与判定口径（dev-20261211-024）。 */
class DieDrawingPreviewServiceTest {

    @Test
    void drawingNoUsesDieIdAndShaPrefix() {
        assertEquals("DIE-15-abcdef012345",
                DieDrawingPreviewService.drawingNo(15L, "abcdef0123456789abcdef"));
    }

    @Test
    void drawingNoStillGroupsWhenShaMissing() {
        String no = DieDrawingPreviewService.drawingNo(7L, null);
        assertTrue(no.startsWith("DIE-7-"));
        assertEquals(18, no.length());
    }

    @Test
    void emfDetectionIsCaseInsensitive() {
        assertTrue(DieDrawingPreviewService.isEmf("刀模图.EMF"));
        assertFalse(DieDrawingPreviewService.isEmf("刀模图.pdf"));
        assertFalse(DieDrawingPreviewService.isEmf(null));
    }
}
