package com.maxsolch.shop.platform.tx;

import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a listener of a domain event published through {@link DomainEvents} that writes a row which must be saved
 * together with the change itself, for example into an outbox: a restart right after the commit loses nothing. It runs
 * as the last step of the publishing transaction, or immediately without one.
 *
 * <p>Only our own database here, never an external call: the locks of the publisher are still held. An exception undoes
 * the publisher's change, so the listener contains its own. Everything else is {@link OnCommitted}.
 */
@Target({ElementType.METHOD, ElementType.ANNOTATION_TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Documented
@TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT, fallbackExecution = true)
public @interface BeforeCommit {
}
