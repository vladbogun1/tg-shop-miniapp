package com.maxsolch.shop.it;

import com.maxsolch.shop.mail.app.Mailer;
import com.maxsolch.shop.mail.domain.Letter;
import com.maxsolch.shop.mail.domain.QueuedLetter;
import com.maxsolch.shop.mail.infra.MailOutboxStore;
import com.maxsolch.shop.mail.infra.SmtpClient;
import com.maxsolch.shop.order.app.AdminGuestOrder;
import com.maxsolch.shop.order.app.Checkout;
import com.maxsolch.shop.order.app.GuestHeldLetters;
import com.maxsolch.shop.order.app.MessageService;
import com.maxsolch.shop.order.app.OrderLookup;
import com.maxsolch.shop.order.app.OrderPayments;
import com.maxsolch.shop.order.app.SendMessageRequest;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.SenderType;
import com.maxsolch.shop.platform.util.UuidUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Letters to a guest that wait for each other, on the real queue: one letter where there could be several. */
@TestPropertySource(properties = {"app.mail.host=127.0.0.1", "app.mail.port=1", "app.mail.tls=false",
        "app.mail.username=shop@example.test", "app.mail.password=it-only",
        "app.site.base-url=https://site.example.test"})
class GuestHeldLettersIT extends AbstractMysqlIT {

    private static final byte[] PDF = {1, 2, 3};

    @MockitoBean
    SmtpClient smtp;
    @Autowired
    Checkout checkout;
    @Autowired
    MessageService chat;
    @Autowired
    OrderPayments payments;
    @Autowired
    OrderLookup orders;
    @Autowired
    GuestHeldLetters held;
    @Autowired
    AdminGuestOrder adminGuest;
    @Autowired
    Mailer mailer;
    @Autowired
    MailOutboxStore outbox;

    private byte[] id;
    private String invoice;

    @BeforeEach
    void place() {
        when(smtp.send(any(), any(), any())).thenReturn(new SmtpClient.Result(true, false, null));
        invoice = "inv-" + UUID.randomUUID();
        id = placed();
    }

    private byte[] placed() {
        int n = ThreadLocalRandom.current().nextInt(1_000_000, 9_999_999);
        byte[] order = checkout.createOrder(checkout(7_300_000_000L + n, "+38067" + n, product(10_000, 2), 1)).getId();
        jdbc.update("update orders set tg_user_id = null, user_id = null, guest_locale = 'uk' where id = ?", order);
        jdbc.update("insert into order_guests (order_id, email, phone_key, created_at) values (?, 'buyer@example.test', ?, now())",
                order, "67" + n);
        return order;
    }

    private void answer(String text) {
        chat.postAdminMessage(id, 1L, "Shop", new SendMessageRequest(text, "TEXT", null, null, null, null));
    }

    private List<Map<String, Object>> letters(String kind) {
        return jdbc.queryForList("select id, body_text, status, attempts, dedupe_key, next_attempt_at from mail_outbox "
                + "where ref_id = ? and kind = ? order by id", id, kind);
    }

    private String onlyLetter(String kind) {
        assertThat(letters(kind)).hasSize(1);
        return (String) letters(kind).getFirst().get("body_text");
    }

    private Duration waits(String kind) {
        String key = (String) letters(kind).getLast().get("dedupe_key");
        return Duration.ofSeconds(jdbc.queryForObject(
                "select timestampdiff(second, created_at, next_attempt_at) from mail_outbox where dedupe_key = ?", Long.class, key));
    }

    /** As the mail job does before it sends. */
    private void jobTakes(String kind) {
        assertThat(jdbc.update("update mail_outbox set attempts = 1 where ref_id = ? and kind = ?", id, kind)).isEqualTo(1);
    }

    @Test
    void severalAnswersAreOneLetter() {
        answer("Перша");
        assertThat(waits("CHAT_REPLY")).isBetween(Duration.ofSeconds(175), Duration.ofSeconds(185));
        answer("Друга");
        assertThat(onlyLetter("CHAT_REPLY")).containsSubsequence("Перша", "Друга");
    }

    @Test
    void theFirstAnswerDoesNotWaitForeverForTheNextOnes() {
        answer("Перша");
        jdbc.update("update order_messages set created_at = created_at - interval 9 minute where order_id = ?", id);
        answer("Друга");
        assertThat(waits("CHAT_REPLY")).isBetween(Duration.ofSeconds(50), Duration.ofSeconds(65));
    }

    @Test
    void anAnswerAfterTheLetterWasTakenIsALetterOfItsOwn() {
        answer("Перша");
        jobTakes("CHAT_REPLY");
        answer("Друга");
        assertThat(letters("CHAT_REPLY")).hasSize(2);
        assertThat((String) letters("CHAT_REPLY").getLast().get("body_text")).contains("Друга").doesNotContain("Перша");
    }

    @Test
    void whatTheGuestHasReadOnThePageIsNotSent() {
        answer("Перша");
        assertThat(mailer.latest(id)).as("a letter that waits is not «being sent»").isEmpty();
        held.chatRead(id);
        assertThat(letters("CHAT_REPLY")).as("not read yet").hasSize(1);

        chat.markRead(id, SenderType.ADMIN);
        held.chatRead(id);
        assertThat(letters("CHAT_REPLY")).isEmpty();

        answer("Друга");
        assertThat(onlyLetter("CHAT_REPLY")).contains("Друга").doesNotContain("Перша");
    }

    @Test
    void anAnswerThePageHasNotShownYetIsStillSent() {
        answer("Перша");
        long shown = jdbc.queryForObject("select max(id) from order_messages where order_id = ?", Long.class, (Object) id);
        answer("Друга");
        chat.markRead(id, SenderType.ADMIN, shown);
        held.chatRead(id);
        assertThat(onlyLetter("CHAT_REPLY")).contains("Друга");
    }

    @Test
    void anotherAddressGetsTheAnswerThatWaited() {
        answer("Перша");
        adminGuest.changeEmail(UuidUtil.toString(id), "right@example.test");
        assertThat(onlyLetter("CHAT_REPLY")).contains("Перша");
        assertThat(jdbc.queryForList("select recipient from mail_outbox where ref_id = ? and status = 'PENDING'",
                String.class, (Object) id)).hasSize(2).containsOnly("right@example.test");
    }

    @Test
    void aLetterPutOffAfterTheJobReadItIsNotTaken() {
        paid();
        String key = (String) letters("PAYMENT_RECEIVED").getFirst().get("dedupe_key");
        Instant later = Instant.now().plusSeconds(400);
        QueuedLetter read = outbox.due(later, 1000).stream()
                .filter(l -> Arrays.equals(l.refId(), id)).findFirst().orElseThrow();
        mailer.hold(key, later.plusSeconds(600));
        assertThat(outbox.claim(read, later, Duration.ofMinutes(5))).isFalse();
    }

    @Test
    void aLetterToBeSentNowIsNotTakenForAHeldOne() {
        String key = "now-" + UUID.randomUUID();
        Instant now = Instant.parse("2027-01-05T12:00:00.600Z");
        outbox.add(key, "TEST", id, new Letter("buyer@example.test", "s", "h", "t"), now, now);
        assertThat(outbox.latest(id, now)).get().extracting("status").isEqualTo("PENDING");
        mailer.drop(key);
    }

    @Test
    void theLetterOfOneOrderDoesNotTouchAnother() {
        answer("Перша");
        byte[] first = id;
        id = placed();
        answer("Інше");
        chat.markRead(id, SenderType.ADMIN);
        held.chatRead(id);
        id = first;
        assertThat(onlyLetter("CHAT_REPLY")).contains("Перша");
    }

    private Order paid() {
        tx.executeWithoutResult(t -> payments.recordOnlinePayment(id, 10_000, invoice));
        return orders.find(id).orElseThrow(); // as the receipts job does
    }

    private GuestHeldLetters.Receipt receipt(boolean sale) {
        return new GuestHeldLetters.Receipt(invoice, 10_000, sale, "Чек caption", "check.pdf", PDF);
    }

    private String sentText() {
        ArgumentCaptor<Letter> letter =
                ArgumentCaptor.forClass(Letter.class);
        verify(smtp).send(any(), letter.capture(), any());
        return letter.getValue().text();
    }

    @Test
    void thePaymentAndItsReceiptAreOneLetter() {
        Order order = paid();
        assertThat(onlyLetter("PAYMENT_RECEIVED")).contains("Надійшло 100").doesNotContain("підтвердимо");
        assertThat(waits("PAYMENT_RECEIVED")).isBetween(Duration.ofSeconds(295), Duration.ofSeconds(305));

        assertThat(held.sendReceipt(order, receipt(true)).ok()).isTrue();

        assertThat(sentText()).containsSubsequence("Надійшло 100", "Чек caption");
        assertThat(letters("PAYMENT_RECEIVED")).isEmpty();
    }

    @Test
    void aReceiptThatIsNotSentLetsThePaymentLetterGoAtOnce() {
        Order order = paid();
        when(smtp.send(any(), any(), any())).thenReturn(new SmtpClient.Result(false, false, "busy"));

        assertThat(held.sendReceipt(order, receipt(true)).ok()).isFalse();

        assertThat(onlyLetter("PAYMENT_RECEIVED")).contains("Надійшло 100");
        assertThat(outbox.due(Instant.now().plusSeconds(1), 1000)).extracting("id")
                .contains(((Number) letters("PAYMENT_RECEIVED").getFirst().get("id")).longValue());
    }

    @Test
    void aReceiptAfterThePaymentLetterGoesAlone() {
        Order order = paid();
        jobTakes("PAYMENT_RECEIVED");
        held.sendReceipt(order, receipt(true));
        assertThat(sentText()).contains("Чек caption").doesNotContain("Надійшло");
        assertThat(letters("PAYMENT_RECEIVED")).hasSize(1);
    }

    @Test
    void theReceiptOfARefundDoesNotSwallowThePaymentLetter() {
        Order order = paid();
        held.sendReceipt(order, receipt(false));
        assertThat(sentText()).doesNotContain("Надійшло");
        assertThat(letters("PAYMENT_RECEIVED")).hasSize(1);
    }
}
