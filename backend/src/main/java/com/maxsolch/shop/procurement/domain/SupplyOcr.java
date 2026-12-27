package com.maxsolch.shop.procurement.domain;

import com.maxsolch.shop.procurement.domain.evidence.OcrPage;

/**
 * The text recognizer on our own server ({@code supply-ocr/}): a witness that shares nothing with the AI. Off by
 * default; then the readings are proved by arithmetic and by people only.
 */
public interface SupplyOcr {

    boolean on();

    /** What it is trusted with after the measurement on real documents. */
    OcrPage.Abilities abilities();

    /** Never fails: a page it could not take comes back without words and proves nothing. */
    OcrPage recognize(String pageId, byte[] image, String mime);
}
