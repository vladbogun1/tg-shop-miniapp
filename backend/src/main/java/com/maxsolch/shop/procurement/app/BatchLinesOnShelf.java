package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.inventory.domain.ArrivedBatchLines;
import com.maxsolch.shop.procurement.domain.PreorderBatch;
import com.maxsolch.shop.procurement.domain.PreorderBatchItem;
import com.maxsolch.shop.procurement.infra.PreorderBatchItemRepository;
import com.maxsolch.shop.procurement.infra.PreorderBatchRepository;
import org.springframework.stereotype.Component;

import java.util.Arrays;

/** Inventory's question «may units added by hand hang on this batch line?», answered by the batches. */
@Component
class BatchLinesOnShelf implements ArrivedBatchLines {

    private final PreorderBatchItemRepository items;
    private final PreorderBatchRepository batches;

    BatchLinesOnShelf(PreorderBatchItemRepository items, PreorderBatchRepository batches) {
        this.items = items;
        this.batches = batches;
    }

    @Override
    public boolean isArrivedLine(long batchItemId, byte[] productId, byte[] variantId) {
        PreorderBatchItem line = items.findById(batchItemId).orElse(null);
        if (line == null || !line.takesHandUnits() || !Arrays.equals(line.getProductId(), productId)
                || !Arrays.equals(line.getVariantId(), variantId)) {
            return false;
        }
        return batches.findById(line.getBatchId()).map(b -> b.getStatus() == PreorderBatch.Status.ARRIVED)
                .orElse(false);
    }
}
