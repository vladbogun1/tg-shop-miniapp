package com.maxsolch.shop.procurement.infra;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** The key the calculation of a box is signed with: a part of the {@code app.*} tree, like in the other modules. */
@Getter
@Setter
@Validated
@ConfigurationProperties(prefix = "app")
public class ReceiptKeyProperties {

    private Security security = new Security();

    @Getter
    @Setter
    public static class Security {
        private String jwtSecret;
    }
}
