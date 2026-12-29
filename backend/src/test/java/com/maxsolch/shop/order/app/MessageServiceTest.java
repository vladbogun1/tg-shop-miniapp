package com.maxsolch.shop.order.app;

import com.maxsolch.shop.order.domain.OrderFixtures;
import com.maxsolch.shop.platform.web.TopicBroadcaster;
import com.maxsolch.shop.platform.web.TopicMessagePosted;
import com.maxsolch.shop.media.app.MediaSigner;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderMessage;
import com.maxsolch.shop.order.infra.OrderMessageRepository;
import com.maxsolch.shop.order.infra.OrderRepository;
import com.maxsolch.shop.platform.i18n.Messages;
import com.maxsolch.shop.platform.tx.DomainEvents;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The order chat: what a posted message carries and what is sent once it is saved. */
class MessageServiceTest {

    private static final Instant NOW = Instant.parse("2026-10-07T12:34:56.789Z");

    private final OrderMessageRepository messageRepository = mock(OrderMessageRepository.class);
    private final OrderRepository orderRepository = mock(OrderRepository.class);
    private final DomainEvents events = mock(DomainEvents.class);
    private final MediaSigner signer = mock(MediaSigner.class);
    private MessageService service;
    private final byte[] orderId = new byte[16];

    @BeforeEach
    void setUp() {
        Order order = new Order();
        OrderFixtures.set(order, "id", orderId);
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(order));
        when(messageRepository.saveAndFlush(any(OrderMessage.class))).thenAnswer(inv -> inv.getArgument(0));
        service = new MessageService(messageRepository, orderRepository, events, signer,
                mock(Messages.class), Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void postedMessageIsStampedWithWholeSecondsOfTheClock() {
        MessageDto dto = service.postAdminMessage(orderId, 7L, "Менеджер",
                new SendMessageRequest("привет", "TEXT", null, null, null, null));

        assertThat(dto.createdAt()).isEqualTo(Instant.parse("2026-10-07T12:34:56Z"));
    }

    @Test
    void postedMessageIsAnnouncedForTheBroadcastAfterCommit() {
        MessageDto dto = service.postCustomerMessage(orderId, 7L, "Покупатель",
                new SendMessageRequest("привет", "TEXT", null, null, null, null));

        ArgumentCaptor<Object> published = ArgumentCaptor.forClass(Object.class);
        verify(events, org.mockito.Mockito.atLeastOnce()).publish(published.capture());
        assertThat(published.getAllValues()).anySatisfy(e -> assertThat(e)
                .isEqualTo(new TopicMessagePosted("/topic/orders/" + com.maxsolch.shop.platform.util.UuidUtil.toString(orderId) + "/chat", dto)));
    }

    @Test
    void broadcasterSendsTheMessageToTheOrderTopic() {
        SimpMessagingTemplate template = mock(SimpMessagingTemplate.class);
        MessageDto dto = service.postCustomerMessage(orderId, 7L, "Покупатель",
                new SendMessageRequest("привет", "TEXT", null, null, null, null));

        new TopicBroadcaster(template).on(new TopicMessagePosted("/topic/orders/x/chat", dto));

        verify(template).convertAndSend(startsWith("/topic/orders/"), eq(dto));
    }

    @Test
    void customerTextOverTheLimitIsRefusedAndNothingSaved() {
        String longText = "x".repeat(MessageService.MAX_TEXT_LENGTH + 1);

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.postCustomerMessage(orderId, 7L, "Покупатель",
                new SendMessageRequest(longText, "TEXT", null, null, null, null)))
                .isInstanceOf(com.maxsolch.shop.platform.error.DomainException.BadRequest.class);

        org.mockito.Mockito.verify(messageRepository, org.mockito.Mockito.never()).saveAndFlush(any(OrderMessage.class));
    }

    @Test
    void customerFloodingTheChatIsStopped() {
        when(messageRepository.countBySenderTypeAndSenderIdAndCreatedAtAfter(
                eq(com.maxsolch.shop.order.domain.SenderType.CUSTOMER), eq(7L), any()))
                .thenReturn((long) MessageService.MAX_PER_MINUTE);

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.postCustomerMessage(orderId, 7L, "Покупатель",
                new SendMessageRequest("привет", "TEXT", null, null, null, null)))
                .isInstanceOf(com.maxsolch.shop.platform.error.DomainException.BadRequest.class);

        org.mockito.Mockito.verify(messageRepository, org.mockito.Mockito.never()).saveAndFlush(any(OrderMessage.class));
    }

    @Test
    void markReadUsesTheClock() {
        service.markRead(orderId, com.maxsolch.shop.order.domain.SenderType.CUSTOMER);

        verify(messageRepository).markRead(eq(orderId), eq(com.maxsolch.shop.order.domain.SenderType.CUSTOMER), eq(Long.MAX_VALUE), eq(NOW));
    }
}
