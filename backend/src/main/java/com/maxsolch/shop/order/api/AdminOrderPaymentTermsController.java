package com.maxsolch.shop.order.api;

import com.maxsolch.shop.order.app.OrderDetailDto;
import com.maxsolch.shop.order.app.OrderPaymentTerms;
import com.maxsolch.shop.order.app.OrderQueryService;
import com.maxsolch.shop.order.domain.PaymentTerms;
import com.maxsolch.shop.platform.security.RequiredAdmin;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** How a placed order is paid from now on. */
@RestController
@RequestMapping("/api/admin/orders/{id}/payment-terms")
@RequiredAdmin
@Tag(name = "Admin Order Payment Terms", description = "Change how a placed order is paid")
@SecurityRequirement(name = "bearer-jwt")
public class AdminOrderPaymentTermsController {

    private final OrderPaymentTerms terms;
    private final OrderQueryService orderQueryService;

    public AdminOrderPaymentTermsController(OrderPaymentTerms terms, OrderQueryService orderQueryService) {
        this.terms = terms;
        this.orderQueryService = orderQueryService;
    }

    /**
     * @param amountMinor   the sum to pay online now, for CUSTOM
     * @param optional      not paid online — the parcel still goes, with наложка for the rest
     * @param receivedMinor what the admin saw as received; 409 when money has arrived since
     */
    public record PaymentTermsRequest(@NotNull PaymentTerms.Mode mode, Long amountMinor, boolean optional,
                                      @NotNull Long receivedMinor) {
    }

    @PostMapping
    @Operation(summary = "FULL — the rest online; CUSTOM — amountMinor online, the rest on delivery; "
            + "REST_ON_DELIVERY — nothing more online")
    public OrderDetailDto choose(@PathVariable String id, @Valid @RequestBody PaymentTermsRequest req) {
        PaymentTerms.Choice choice = new PaymentTerms.Choice(req.mode(),
                req.amountMinor() == null ? 0 : req.amountMinor(), req.optional());
        return orderQueryService.toDetail(terms.choose(id, choice, req.receivedMinor()));
    }
}
