package com.maxsolch.shop.procurement.infra;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** What the supplies read of {@code app.supply.*}. */
@Getter
@Setter
@Validated
@ConfigurationProperties(prefix = "app.supply")
public class SupplyProperties {

    /** Text recognizer ({@code supply-ocr/}) base URL; blank = off. */
    private String ocrUrl = "";
    /** It read prices and quantities well enough on real documents to be a proof. */
    private boolean ocrNumbers;
    /** The same about the Chinese words that tell one version from another. */
    private boolean ocrChinese;
}
