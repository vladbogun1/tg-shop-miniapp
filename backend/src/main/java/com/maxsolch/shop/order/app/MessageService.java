package com.maxsolch.shop.order.app;

import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.order.domain.OrderError;
import com.maxsolch.shop.platform.web.TopicMessagePosted;
import com.maxsolch.shop.order.domain.OrderEvents;

import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.order.domain.MessageType;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderMessage;
import com.maxsolch.shop.order.domain.SenderType;
import com.maxsolch.shop.platform.i18n.ChatPreview;
import com.maxsolch.shop.platform.i18n.Messages;
import com.maxsolch.shop.platform.tx.DomainEvents;
import com.maxsolch.shop.media.app.MediaSigner;
import com.maxsolch.shop.order.infra.OrderMessageRepository;
import com.maxsolch.shop.order.infra.OrderRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * Order-chat persistence + realtime broadcast.
 *
 * <p>Both side effects (STOMP fan-out and the Telegram ping) are deferred until the transaction
 * commits, so subscribers never see a message that was rolled back. Customer messages notify the
 * admins' topic; admin messages DM the customer.
 */
@Service
public class MessageService {

    private final OrderMessageRepository messageRepository;
    private final OrderRepository orderRepository;
    private final DomainEvents events;
    private final MediaSigner mediaSigner;
    private final Messages messages;
    private final Clock clock;

    public MessageService(OrderMessageRepository messageRepository,
                          OrderRepository orderRepository,
                          DomainEvents events,
                          MediaSigner mediaSigner,
                          Messages messages,
                          Clock clock) {
        this.messageRepository = messageRepository;
        this.orderRepository = orderRepository;
        this.events = events;
        this.mediaSigner = mediaSigner;
        this.messages = messages;
        this.clock = clock;
    }

    /** Default page size for the chat — roughly two screens of history. */
    public static final int DEFAULT_PAGE = 50;
    private static final int MAX_PAGE = 200;

    /**
     * A page of chat history, oldest-first for rendering.
     *
     * @param beforeId load messages older than this id (for "показать более ранние"); null = newest
     */
    @Transactional(readOnly = true)
    public List<MessageDto> list(byte[] orderId, Long beforeId, Integer limit) {
        int size = Math.min(Math.max(1, limit == null ? DEFAULT_PAGE : limit), MAX_PAGE);
        List<OrderMessage> page =
                messageRepository.findPage(orderId, beforeId, PageRequest.of(0, size));
        List<MessageDto> dtos = new java.util.ArrayList<>(page.size());
        // findPage returns newest-first so the database can stop early; the UI wants oldest-first.
        for (int i = page.size() - 1; i >= 0; i--) {
            dtos.add(toDto(page.get(i)));
        }
        return dtos;
    }

    /** Longest customer chat text, and customer messages per minute (every one pings the seller in Telegram). */
    static final int MAX_TEXT_LENGTH = 2000;
    static final int MAX_PER_MINUTE = 20;

    private void requireWithinLimits(byte[] orderId, Long senderId, SendMessageRequest req) {
        if (req != null && req.text() != null && req.text().length() > MAX_TEXT_LENGTH) {
            throw new DomainException.BadRequest(OrderError.MESSAGE_TOO_LONG, MAX_TEXT_LENGTH);
        }
        Instant since = clock.instant().minusSeconds(60);
        // A guest has no id: the messages of the order are theirs.
        long sent = senderId != null
                ? messageRepository.countBySenderTypeAndSenderIdAndCreatedAtAfter(SenderType.CUSTOMER, senderId, since)
                : messageRepository.countByOrderIdAndSenderTypeAndCreatedAtAfter(orderId, SenderType.CUSTOMER, since);
        if (sent >= MAX_PER_MINUTE) {
            throw new DomainException.BadRequest(OrderError.MESSAGE_RATE_LIMIT, MAX_PER_MINUTE);
        }
    }

    @Transactional
    public MessageDto postCustomerMessage(byte[] orderId, Long senderId, String senderName,
                                          SendMessageRequest req) {
        requireWithinLimits(orderId, senderId, req);
        Order order = order(orderId);
        OrderMessage saved = persist(order, SenderType.CUSTOMER, senderId, senderName, req);
        MessageDto dto = toDto(saved);
        // Both the WebSocket fan-out and the Telegram ping happen after this transaction commits:
        // broadcasting earlier could push a message that a rollback then erases, and the customer
        // is the sender here so only the admins get notified.
        afterCommit(orderId, dto, false, saved);
        return dto;
    }

    @Transactional
    public MessageDto postAdminMessage(byte[] orderId, Long senderId, String senderName,
                                       SendMessageRequest req) {
        Order order = order(orderId);
        OrderMessage saved = persist(order, SenderType.ADMIN, senderId, senderName, req);
        MessageDto dto = toDto(saved);
        afterCommit(orderId, dto, true, saved);
        return dto;
    }

    /**
     * Fans the message out once the transaction has committed: WebSocket subscribers first, then
     * the Telegram side (a DM to the customer for admin messages, a ping in the admins' topic for
     * customer messages) via {@link OrderEvents.ChatMessagePosted}.
     */
    private void afterCommit(byte[] orderId, MessageDto dto, boolean fromAdmin, OrderMessage saved) {
        events.publish(new TopicMessagePosted("/topic/orders/" + UuidUtil.toString(orderId) + "/chat", dto));
        events.publish(posted(orderId, fromAdmin, saved));
    }

    static OrderEvents.ChatMessagePosted posted(byte[] orderId, boolean fromAdmin, OrderMessage m) {
        return new OrderEvents.ChatMessagePosted(orderId, fromAdmin, previewOf(m),
                m.getType().name(), m.getText(), m.getAttachmentUrl(), m.getFileName());
    }

    /** Short preview of a message for notifications. */
    static String previewOf(OrderMessage m) {
        if (m.getText() != null && !m.getText().isBlank()) {
            return m.getText();
        }
        return switch (m.getType()) {
            case PHOTO -> ChatPreview.PHOTO;
            case FILE -> ChatPreview.FILE;
            default -> "";
        };
    }

    /** Mark messages from the opposite side as read. */
    @Transactional
    public void markRead(byte[] orderId, SenderType readSenderType) {
        markRead(orderId, readSenderType, Long.MAX_VALUE);
    }

    /** Only up to the message {@code upTo}: the viewer's page does not show the later ones yet. */
    @Transactional
    public void markRead(byte[] orderId, SenderType readSenderType, long upTo) {
        // readSenderType = the side whose messages are now considered read by the viewer.
        messageRepository.markRead(orderId, readSenderType, upTo, clock.instant());
    }

    /** Total unread ADMIN messages across a customer's orders (customer bell). */
    @Transactional(readOnly = true)
    public long totalUnreadForCustomer(long userId) {
        return messageRepository.countUnreadForUser(userId, SenderType.ADMIN);
    }

    /** Total unread CUSTOMER messages across all orders (admin bell). */
    @Transactional(readOnly = true)
    public long totalUnreadForAdmin() {
        return messageRepository.countUnreadBySenderType(SenderType.CUSTOMER);
    }

    // ----- conversations inbox (notifications modal) -----

    /** A customer's orders with unread ADMIN messages, newest first (customer inbox). */
    @Transactional(readOnly = true)
    public List<ConversationDto> customerConversations(long userId) {
        return messageRepository.orderIdsWithUnreadForUser(userId, SenderType.ADMIN).stream()
                .map(this::buildCustomerConversation)
                .filter(java.util.Objects::nonNull)
                .sorted(java.util.Comparator.comparing(ConversationDto::lastAt,
                        java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder())).reversed())
                .limit(100)
                .toList();
    }

    /** One inbox row; the preview of a photo/file is in the request's language (see ChatPreview). */
    private ConversationDto buildCustomerConversation(byte[] orderId) {
        Order o = orderRepository.findById(orderId).orElse(null);
        if (o == null) {
            return null;
        }
        OrderMessage last = messageRepository.findFirstByOrderIdOrderByCreatedAtDescIdDesc(orderId);
        long unread = messageRepository.countByOrderIdAndSenderTypeAndReadAtIsNull(orderId, SenderType.ADMIN);
        String shortId = UuidUtil.toString(orderId);
        if (shortId != null && shortId.length() >= 8) {
            shortId = shortId.substring(0, 8);
        }
        return new ConversationDto(
                UuidUtil.toString(orderId),
                shortId,
                o.getCustomerName(),
                o.getStatus() == null ? null : o.getStatus().name(),
                last == null ? "" : stripHtml(ChatPreview.current(previewOf(last), messages)),
                last == null ? null : last.getSenderType().name(),
                last == null ? o.getCreatedAt() : last.getCreatedAt(),
                unread);
    }

    /** Mark ALL unread customer messages read (admin "read all"). Returns count marked. */
    @Transactional
    public int markAllReadForAdmin() {
        return messageRepository.markAllRead(SenderType.CUSTOMER, clock.instant());
    }

    /** Strip HTML tags + collapse whitespace for short text previews (SYSTEM cards carry HTML). */
    private static String stripHtml(String s) {
        if (s == null || s.isBlank()) {
            return "";
        }
        return s.replaceAll("<[^>]+>", "").replace("&amp;", "&").replace("&lt;", "<")
                .replace("&gt;", ">").replaceAll("\\s+", " ").trim();
    }

    private OrderMessage persist(Order order, SenderType senderType, Long senderId, String senderName,
                                 SendMessageRequest req) {
        MessageType type = parseType(req.type());
        if ((req.text() == null || req.text().isBlank())
                && (req.attachmentUrl() == null || req.attachmentUrl().isBlank())) {
            throw new DomainException.BadRequest(OrderError.MESSAGE_NEEDS_CONTENT);
        }
        OrderMessage m = new OrderMessage();
        // TIMESTAMP(0) column: whole seconds, so the value sent now equals the one read later.
        m.setCreatedAt(clock.instant().truncatedTo(ChronoUnit.SECONDS));
        m.setOrder(order);
        m.setSenderType(senderType);
        m.setSenderId(senderId);
        m.setSenderName(senderName);
        m.setType(type);
        m.setText(req.text());
        m.setAttachmentUrl(req.attachmentUrl());
        m.setFileName(req.fileName());
        m.setMimeType(req.mimeType());
        m.setReplyToMessageId(req.replyToMessageId());
        return messageRepository.saveAndFlush(m);
    }

    private MessageType parseType(String type) {
        if (type == null || type.isBlank()) {
            return MessageType.TEXT;
        }
        try {
            return MessageType.valueOf(type.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new DomainException.BadRequest(OrderError.UNKNOWN_MESSAGE_TYPE, type);
        }
    }

    private Order order(byte[] orderId) {
        return orderRepository.findById(orderId)
                .orElseThrow(() -> new DomainException.NotFound(OrderError.ORDER_NOT_FOUND));
    }

    private MessageDto toDto(OrderMessage m) {
        return new MessageDto(
                m.getId(),
                UuidUtil.toString(m.getOrder().getId()),
                m.getSenderType().name(),
                m.getSenderName(),
                m.getType().name(),
                m.getText(),
                // Attachments live in a private bucket; the client gets a short-lived signed link
                // rather than a raw object key it could never fetch (and that anyone else could).
                mediaSigner.signedUrl(m.getAttachmentUrl()),
                m.getFileName(),
                m.getMimeType(),
                m.getReplyToMessageId(),
                m.getCreatedAt(),
                m.getReadAt());
    }
}
