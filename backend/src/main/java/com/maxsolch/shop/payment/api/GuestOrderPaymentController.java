package com.maxsolch.shop.payment.api;

import com.maxsolch.shop.order.app.GuestOrders;
import com.maxsolch.shop.order.app.OrderDetailDto;
import com.maxsolch.shop.order.app.OrderLookup;
import com.maxsolch.shop.order.app.OrderQueryService;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.payment.app.CustomerPaymentRefresh;
import com.maxsolch.shop.payment.app.CustomerPaymentStart;
import com.maxsolch.shop.payment.app.OnlinePaymentService;
import com.maxsolch.shop.payment.app.PaymentStartResponse;
import com.maxsolch.shop.payment.app.ReceiptDto;
import com.maxsolch.shop.payment.app.ReceiptService;
import com.maxsolch.shop.payment.app.StartPaymentRequest;
import com.maxsolch.shop.platform.security.WebCookies;
import com.maxsolch.shop.translation.domain.ContentLocale;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Locale;

/** The money of an order placed without signing in: the same as {@link MeOrderPaymentController} by the order's cookie. */
@RestController
@RequestMapping("/api/guest/orders/{id}")
@Tag(name = "Guest orders", description = "Ordering without signing in: one cookie opens one order")
public class GuestOrderPaymentController {

    private final GuestOrders guestOrders;
    private final OrderQueryService orderQueryService;
    private final OrderLookup orderLookup;
    private final CustomerPaymentStart paymentStart;
    private final CustomerPaymentRefresh paymentRefresh;
    private final ReceiptService receipts;

    public GuestOrderPaymentController(GuestOrders guestOrders, OrderQueryService orderQueryService,
                                       OrderLookup orderLookup, CustomerPaymentStart paymentStart,
                                       CustomerPaymentRefresh paymentRefresh, ReceiptService receipts) {
        this.guestOrders = guestOrders;
        this.orderQueryService = orderQueryService;
        this.orderLookup = orderLookup;
        this.paymentStart = paymentStart;
        this.paymentRefresh = paymentRefresh;
        this.receipts = receipts;
    }

    @GetMapping("/receipts")
    @Operation(summary = "Payment receipts of the order with short-lived signed download links")
    public List<ReceiptDto> receipts(@PathVariable String id, HttpServletRequest request) {
        return receipts.forOrder(opened(id, request).getId());
    }

    @PostMapping("/payment")
    @Operation(summary = "A monobank payment page for what is due; it always returns to the site")
    public PaymentStartResponse startPayment(@PathVariable String id,
                                             @RequestBody(required = false) StartPaymentRequest req,
                                             HttpServletRequest request, Locale locale) {
        OnlinePaymentService.StartedPayment p = paymentStart.start(opened(id, request),
                OnlinePaymentService.ReturnTo.SITE, StartPaymentRequest.lang(req, locale),
                StartPaymentRequest.embedded(req));
        return new PaymentStartResponse(p.invoiceId(), p.pageUrl(), p.amountMinor(), p.expiresAt());
    }

    @PostMapping("/payment/refresh")
    @Operation(summary = "Ask monobank for the latest payment status now and return the order")
    public OrderDetailDto refreshPayment(@PathVariable String id, HttpServletRequest request, Locale locale) {
        Order order = opened(id, request);
        paymentRefresh.refreshIfDue(id, order.getId());
        return orderQueryService.toDetail(orderLookup.get(order.getId()), ContentLocale.normalize(locale));
    }

    private Order opened(String id, HttpServletRequest request) {
        return guestOrders.open(id, WebCookies.read(request, WebCookies.GUEST_ORDER)).order();
    }
}
