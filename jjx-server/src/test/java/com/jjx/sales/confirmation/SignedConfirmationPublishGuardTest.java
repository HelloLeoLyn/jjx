package com.jjx.sales.confirmation;

import com.jjx.common.exception.BusinessException;
import com.jjx.product.domain.entity.ProductWorkSpecVersion;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SignedConfirmationPublishGuardTest {
    @Mock OrderConfirmationImageService images;
    @Mock CustomerReceiptQuery receipts;
    SignedConfirmationPublishGuard guard;

    @BeforeEach void setup() {
        guard = new SignedConfirmationPublishGuard(images, receipts);
    }

    private ProductWorkSpecVersion version() {
        var version = new ProductWorkSpecVersion();
        version.setId(10L);
        version.setProductId(100L);
        return version;
    }

    private OrderConfirmationImageService.FileView published(String sha) {
        return new OrderConfirmationImageService.FileView(501L, "cfm.png", "ENG_CFM", sha, "V2");
    }

    private Map<String, Object> signed(String sha) {
        return Map.of("orderId", 1L, "itemId", 11L, "productId", 100L,
                "confirmationImages", List.of(Map.of("attachmentId", 501L, "fileName", "cfm.png",
                        "documentType", "ENG_CFM", "sha256", sha, "version", "V2")));
    }

    @Test void matchingSignedConfirmationImageAllowsPublish() {
        when(images.imagesOfVersion(10L)).thenReturn(List.of(published("a".repeat(64))));
        when(receipts.signedRowsForProduct(100L)).thenReturn(List.of(signed("a".repeat(64))));
        when(receipts.hasActiveProductionPlan(1L)).thenReturn(false);
        assertDoesNotThrow(() -> guard.requireMatchesSignedImages(version()));
    }

    @Test void productWithoutOpenOrdersDoesNotBlockPublish() {
        when(receipts.unsignedOrdersForProduct(100L)).thenReturn(List.of());
        when(images.imagesOfVersion(10L)).thenReturn(List.of());
        when(receipts.signedRowsForProduct(100L)).thenReturn(List.of());
        assertDoesNotThrow(() -> guard.requireMatchesSignedImages(version()));
    }

    @Test void changedImageHashBlocksPublishInsteadOfSilentReplacement() {
        when(images.imagesOfVersion(10L)).thenReturn(List.of(published("b".repeat(64))));
        when(receipts.signedRowsForProduct(100L)).thenReturn(List.of(signed("a".repeat(64))));
        when(receipts.hasActiveProductionPlan(1L)).thenReturn(false);
        BusinessException error = assertThrows(BusinessException.class,
                () -> guard.requireMatchesSignedImages(version()));
        assertTrue(error.getMessage().contains("不一致"));
        assertTrue(error.getMessage().contains("重新确认"));
    }

    @Test void orderedPlannedVersionNoLongerBlocksNewPublish() {
        when(images.imagesOfVersion(10L)).thenReturn(List.of());
        when(receipts.signedRowsForProduct(100L)).thenReturn(List.of(signed("a".repeat(64))));
        when(receipts.hasActiveProductionPlan(1L)).thenReturn(true);
        assertDoesNotThrow(() -> guard.requireMatchesSignedImages(version()));
    }

    @Test void sentUnsignedConfirmationBookBlocksPublishWithOrderNumber() {
        when(receipts.unsignedOrdersForProduct(100L)).thenReturn(List.of(
                Map.of("orderId", 1L, "orderNo", "SO261217001")));
        when(receipts.hasActiveProductionPlan(1L)).thenReturn(false);
        BusinessException error = assertThrows(BusinessException.class,
                () -> guard.requireMatchesSignedImages(version()));
        assertTrue(error.getMessage().contains("尚未回签"));
        assertTrue(error.getMessage().contains("SO261217001"));
    }

    @Test void neverSentOrderWithoutReceiptBlocksPublishWithOrderNumber() {
        when(receipts.unsignedOrdersForProduct(100L)).thenReturn(List.of(
                Map.of("orderId", 2L, "orderNo", "SO261218002")));
        when(receipts.hasActiveProductionPlan(2L)).thenReturn(false);
        BusinessException error = assertThrows(BusinessException.class,
                () -> guard.requireMatchesSignedImages(version()));
        assertTrue(error.getMessage().contains("尚未回签"));
        assertTrue(error.getMessage().contains("SO261218002"));
    }

    @Test void unsignedOrderWithActiveProductionPlanDoesNotBlockPublish() {
        when(receipts.unsignedOrdersForProduct(100L)).thenReturn(List.of(
                Map.of("orderId", 1L, "orderNo", "SO261217001")));
        when(receipts.hasActiveProductionPlan(1L)).thenReturn(true);
        when(images.imagesOfVersion(10L)).thenReturn(List.of());
        when(receipts.signedRowsForProduct(100L)).thenReturn(List.of());
        assertDoesNotThrow(() -> guard.requireMatchesSignedImages(version()));
    }
}
