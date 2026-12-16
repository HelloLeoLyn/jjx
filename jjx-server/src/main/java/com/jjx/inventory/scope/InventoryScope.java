package com.jjx.inventory.scope;

/**
 * 库存接口的访问范围（库存模块默认范围 vs 油墨原料范围）。
 *
 * <p>油墨范围不是新的库存账本：仍复用 inventory_material / inventory_stock /
 * inventory_stock_item / inventory_transaction 等同一套表与库存扣减入口，
 * 只在入口层强制 materialMeta=INK 且仓库=WH-RAW，并按 ink:* 权限判定。
 */
public enum InventoryScope {

    /** 库存管理原入口：不加任何过滤，按 inventory:* 权限判定。 */
    INVENTORY(false, null, null),

    /** 油墨原料入口：强制 materialMeta=INK、仓库 WH-RAW，按 ink:view / ink:issue 判定。 */
    INK(true, "INK", "WH-RAW");

    private final boolean ink;
    private final String materialMeta;
    private final String warehouseCode;

    InventoryScope(boolean ink, String materialMeta, String warehouseCode) {
        this.ink = ink;
        this.materialMeta = materialMeta;
        this.warehouseCode = warehouseCode;
    }

    public boolean isInk() {
        return ink;
    }

    public String materialMeta() {
        return materialMeta;
    }

    public String warehouseCode() {
        return warehouseCode;
    }
}
