package com.maxsolch.shop.notification.app;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maxsolch.shop.notification.domain.OutboxFilled;
import com.maxsolch.shop.notification.infra.OutboxStore;
import com.maxsolch.shop.platform.tx.DomainEvents;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Messages to customers that must not get lost: the message is a row written in the transaction that made it true, so
 * it exists exactly when the change does, survives a restart and is never created twice ({@code occasion} names the
 * occurrence). {@link OutboxSender} delivers it after the commit.
 */
@Service
public class CustomerOutbox {

    private final OutboxStore store;
    private final CustomerBot customer;
    private final DomainEvents events;
    private final ObjectMapper json;
    private final Clock clock;

    public CustomerOutbox(OutboxStore store, CustomerBot customer, DomainEvents events, ObjectMapper json, Clock clock) {
        this.store = store;
        this.customer = customer;
        this.events = events;
        this.json = json;
        this.clock = clock;
    }

    /**
     * @param occasion what makes this message different from another of the same kind: the same occasion is told once
     * @param facts    what its {@link NoticeWriter} needs to check that the message is still true and to write it
     * @param after    not sent earlier than this: until then what it tells of may still be taken back
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void put(String kind, Long recipientId, String occasion, Object facts, Duration after) {
        if (!customer.canReach(recipientId)) {
            return;
        }
        Instant now = clock.instant();
        if (store.add(key(kind + "|" + recipientId + "|" + occasion), kind, recipientId, text(facts), now, now.plus(after))) {
            events.publish(new OutboxFilled(kind));
        }
    }

    /**
     * What the message was to tell of is taken back in this transaction.
     *
     * @param facts a part of the facts it was put with
     * @return whether nobody has been told: the message was still waiting, or there is nobody to write to
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean withdraw(String kind, Long recipientId, Object facts) {
        return !customer.canReach(recipientId) || store.withdraw(kind, recipientId, text(facts));
    }

    private String text(Object facts) {
        try {
            return json.writeValueAsString(facts);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("facts of an outbox message", e);
        }
    }

    private static byte[] key(String of) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(of.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
