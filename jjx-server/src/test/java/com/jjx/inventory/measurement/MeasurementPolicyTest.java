package com.jjx.inventory.measurement;

import com.jjx.common.exception.BusinessException;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import static org.junit.jupiter.api.Assertions.*;

/** dev-20261214-001：计量策略组合校验与 400 业务码。 */
class MeasurementPolicyTest {
    @Test
    void validModesPass() {
        assertDoesNotThrow(() -> new MeasurementPolicy("PCS", "PCS", MeasurementPolicy.Mode.SAME, null).normalized());
        assertDoesNotThrow(() -> new MeasurementPolicy("PCS", "㎡", MeasurementPolicy.Mode.PIECE_AREA, null).normalized());
        assertDoesNotThrow(() -> new MeasurementPolicy("M", "㎡", MeasurementPolicy.Mode.LENGTH_AREA, null).normalized());
        assertDoesNotThrow(() -> new MeasurementPolicy("ROLL", "㎡", MeasurementPolicy.Mode.ROLL_AREA, null).normalized());
        assertDoesNotThrow(() -> new MeasurementPolicy("PCS", "KG", MeasurementPolicy.Mode.PIECE_WEIGHT, new BigDecimal("12.5")).normalized());
        assertDoesNotThrow(() -> new MeasurementPolicy("㎡", "KG", MeasurementPolicy.Mode.AREA_WEIGHT, null).normalized());
        assertDoesNotThrow(() -> new MeasurementPolicy("ROLL", "KG", MeasurementPolicy.Mode.ROLL_WEIGHT, null).normalized());
        assertDoesNotThrow(() -> new MeasurementPolicy("SHEET", "KG", MeasurementPolicy.Mode.PIECE_AREA_WEIGHT, null).normalized());
        assertDoesNotThrow(() -> new MeasurementPolicy("PCS", "KG", MeasurementPolicy.Mode.MEASURED_WEIGHT, null).normalized());
        assertDoesNotThrow(() -> new MeasurementPolicy("G", "KG", MeasurementPolicy.Mode.GRAM_KILOGRAM, null).normalized());
    }

    @Test
    void invalidCombinationIsBusiness400() {
        BusinessException error = assertThrows(BusinessException.class,
                () -> new MeasurementPolicy("PCS", "KG", MeasurementPolicy.Mode.SAME, null).normalized());
        assertEquals(400, error.getCode());
        assertEquals("实物单位、计价单位与换算方式不匹配", error.getMessage());
        assertThrows(BusinessException.class,
                () -> new MeasurementPolicy("G", "G", MeasurementPolicy.Mode.GRAM_KILOGRAM, null).normalized());
        assertThrows(BusinessException.class,
                () -> new MeasurementPolicy("KG", "KG", MeasurementPolicy.Mode.GRAM_KILOGRAM, null).normalized());
    }
}
