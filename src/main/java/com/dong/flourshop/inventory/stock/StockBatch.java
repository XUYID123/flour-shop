package com.dong.flourshop.inventory.stock;

/**
 * 首次入库响应快照；重放按初始数量与初始版本构造，不受后续扣减影响。
 */
public record StockBatch(String batchId, String skuId, String warehouseId, String batchNo,
                         String manufacturedOn, String expiresOn, String qualityStatus,
                         long available, long reserved, long committed, long unavailable, long version) {
    public static StockBatch received(long batchId, long skuId, String warehouseId, String batchNo,
                                      String manufacturedOn, String expiresOn, long quantity) {
        return new StockBatch(Long.toString(batchId), Long.toString(skuId), warehouseId, batchNo,
                manufacturedOn, expiresOn, "SELLABLE", quantity, 0, 0, 0, 1);
    }
}
