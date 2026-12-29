package com.maxsolch.shop.order.api;

import com.maxsolch.shop.media.app.ImageStorageService;
import com.maxsolch.shop.media.app.UploadResponse;
import com.maxsolch.shop.media.app.UploadValidator;
import com.maxsolch.shop.order.app.CustomerOrderActions;
import com.maxsolch.shop.order.app.GuestCheckout;
import com.maxsolch.shop.order.app.GuestContactDto;
import com.maxsolch.shop.order.app.GuestHeldLetters;
import com.maxsolch.shop.order.app.GuestLinks;
import com.maxsolch.shop.order.app.GuestOrders;
import com.maxsolch.shop.order.app.MessageDto;
import com.maxsolch.shop.order.app.MessageService;
import com.maxsolch.shop.order.app.OrderDetailDto;
import com.maxsolch.shop.order.app.OrderQueryService;
import com.maxsolch.shop.order.app.SendMessageRequest;
import com.maxsolch.shop.order.domain.OrderError;
import com.maxsolch.shop.order.domain.SenderType;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.security.WebCookies;
import com.maxsolch.shop.platform.web.ClientIp;
import com.maxsolch.shop.platform.web.UploadedFile;
import com.maxsolch.shop.translation.domain.ContentLocale;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Locale;

/**
 * Orders placed on the site without signing in: the checkout, and the order itself for whoever holds its cookie.
 * The same shapes as {@code /api/me/orders}, so the site shows both with one screen.
 */
@RestController
@RequestMapping("/api/guest/orders")
@Tag(name = "Guest orders", description = "Ordering without signing in: one cookie opens one order")
public class GuestOrderController {

    /** @param locale language of the letters */
    public record CreateRequest(@NotBlank @Size(max = 254) String email, @Size(max = 8) String locale,
                                @NotNull @Valid CreateOrderRequest order) {
    }

    /** @param token what the link of the letter carries after {@code #}; {@code phoneEnd} the last 4 digits */
    public record EnterRequest(@NotBlank @Size(max = 100) String token, @NotBlank @Size(max = 8) String phoneEnd) {
    }

    public record EmailRequest(@NotBlank @Size(max = 254) String email) {
    }

    private final GuestCheckout checkout;
    private final GuestOrders guestOrders;
    private final OrderQueryService orderQueryService;
    private final MessageService messageService;
    private final GuestHeldLetters heldLetters;
    private final CustomerOrderActions orderActions;
    private final ImageStorageService imageStorageService;
    private final UploadValidator uploadValidator;
    private final WebCookies cookies;

    public GuestOrderController(GuestCheckout checkout, GuestOrders guestOrders, OrderQueryService orderQueryService,
                                MessageService messageService, GuestHeldLetters heldLetters, CustomerOrderActions orderActions,
                                ImageStorageService imageStorageService, UploadValidator uploadValidator,
                                WebCookies cookies) {
        this.checkout = checkout;
        this.guestOrders = guestOrders;
        this.orderQueryService = orderQueryService;
        this.messageService = messageService;
        this.heldLetters = heldLetters;
        this.orderActions = orderActions;
        this.imageStorageService = imageStorageService;
        this.uploadValidator = uploadValidator;
        this.cookies = cookies;
    }

    @PostMapping
    @Operation(summary = "Place an order without signing in; the answer sets the cookie that opens it")
    public CreateOrderResponse create(@Valid @RequestBody CreateRequest req,
                                      @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                      HttpServletRequest request, HttpServletResponse response) {
        GuestCheckout.Placed placed = checkout.place(idempotencyKey, new GuestCheckout.Draft(req.email(), req.locale(),
                ClientIp.of(request), req.order().command(null)));
        cookies.setGuestOrder(response, placed.orderId(), placed.session(), GuestLinks.SESSION);
        return new CreateOrderResponse(placed.orderId(), placed.amountDueMinor());
    }

    @PostMapping("/{id}/session")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Open the order in this browser: the link's token and the last 4 digits of the phone")
    public void enter(@PathVariable String id, @Valid @RequestBody EnterRequest req, HttpServletResponse response) {
        cookies.setGuestOrder(response, id, guestOrders.enter(id, req.token(), req.phoneEnd()), GuestLinks.SESSION);
    }

    @GetMapping("/{id}")
    @Operation(summary = "The order; 403 GUEST_SESSION_REQUIRED when this browser has not opened it")
    public OrderDetailDto order(@PathVariable String id, HttpServletRequest request, Locale locale) {
        return orderQueryService.toDetail(open(id, request).order(), ContentLocale.normalize(locale));
    }

    @GetMapping("/{id}/contact")
    @Operation(summary = "Where the letters go and whether the last one was sent")
    public GuestContactDto contact(@PathVariable String id, HttpServletRequest request) {
        return guestOrders.contact(open(id, request));
    }

    @PutMapping("/{id}/email")
    @Operation(summary = "Correct a mistyped address: only in the browser of the checkout, until the order is paid")
    public GuestContactDto correctEmail(@PathVariable String id, @Valid @RequestBody EmailRequest req,
                                        HttpServletRequest request, HttpServletResponse response) {
        String session = guestOrders.correctEmail(open(id, request), req.email());
        cookies.setGuestOrder(response, id, session, GuestLinks.SESSION);
        return guestOrders.contact(guestOrders.open(id, session));
    }

    @PostMapping("/{id}/letter")
    @Operation(summary = "Send the letter with the link again (once a minute)")
    public GuestContactDto sendAgain(@PathVariable String id, HttpServletRequest request) {
        GuestOrders.Opened opened = open(id, request);
        guestOrders.sendLinkAgain(opened);
        return guestOrders.contact(opened);
    }

    @GetMapping("/{id}/messages")
    @Operation(summary = "Chat messages, newest page first (use before= to load older ones)")
    public List<MessageDto> messages(@PathVariable String id, @RequestParam(required = false) Long before,
                                     @RequestParam(required = false) Integer limit, HttpServletRequest request) {
        return messageService.list(open(id, request).order().getId(), before, limit);
    }

    @PostMapping("/{id}/messages")
    @Operation(summary = "Write to the shop")
    public MessageDto sendMessage(@PathVariable String id, @RequestBody SendMessageRequest req,
                                  HttpServletRequest request) {
        GuestOrders.Opened opened = open(id, request);
        String key = req.attachmentUrl();
        if (key != null && !key.isBlank() && !ImageStorageService.isGuestAttachmentKey(key, id)) {
            throw new DomainException.BadRequest(OrderError.BAD_ATTACHMENT);
        }
        return orderActions.sendMessage(opened.order(), id, req);
    }

    @PostMapping("/{id}/messages/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Mark the shop's messages as read, up to the last one the page shows")
    public void markRead(@PathVariable String id, @RequestParam(required = false) Long upTo, HttpServletRequest request) {
        byte[] orderId = open(id, request).order().getId();
        messageService.markRead(orderId, SenderType.ADMIN, upTo == null ? Long.MAX_VALUE : upTo);
        heldLetters.chatRead(orderId);
    }

    @PostMapping("/{id}/uploads")
    @Operation(summary = "Upload a chat attachment")
    public UploadResponse upload(@PathVariable String id, @RequestParam("file") MultipartFile file,
                                 HttpServletRequest request) {
        open(id, request);
        uploadValidator.validateAttachment(UploadedFile.of(file));
        return UploadResponse.ofKey(imageStorageService.uploadGuestChatAttachment(UploadedFile.of(file), id));
    }

    @PostMapping("/{id}/cancel")
    @Operation(summary = "Cancel an unpaid order with an optional reason")
    public OrderDetailDto cancel(@PathVariable String id, @RequestBody(required = false) CancelOrderRequest req,
                                 HttpServletRequest request, Locale locale) {
        return orderQueryService.toDetail(orderActions.cancelUnpaid(open(id, request).order(),
                req == null ? null : req.reason()), ContentLocale.normalize(locale));
    }

    @PostMapping("/{id}/cancel-request")
    @Operation(summary = "Ask to cancel a paid order; the reason is required")
    public OrderDetailDto cancelRequest(@PathVariable String id, @RequestBody(required = false) CancelOrderRequest req,
                                        HttpServletRequest request, Locale locale) {
        return orderQueryService.toDetail(orderActions.requestCancel(open(id, request).order(),
                req == null ? null : req.reason()), ContentLocale.normalize(locale));
    }

    private GuestOrders.Opened open(String id, HttpServletRequest request) {
        return guestOrders.open(id, WebCookies.read(request, WebCookies.GUEST_ORDER));
    }
}
