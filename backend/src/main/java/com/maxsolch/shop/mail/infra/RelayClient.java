package com.maxsolch.shop.mail.infra;

import com.maxsolch.shop.mail.domain.Letter;
import com.maxsolch.shop.mail.domain.Relay;
import com.maxsolch.shop.mail.domain.RelaySender;
import com.maxsolch.shop.mail.domain.RelaySender.Problem;

/** The API of one {@link Relay}. */
public interface RelayClient {

    /** UNSURE = no clear answer: the letter may have been taken, or it is worth asking again a bit later. */
    enum Outcome { TAKEN, REFUSED, UNSURE }

    /**
     * @param problem   null when taken
     * @param usedToday letters the account has used up this day (UTC), null = the service did not say
     */
    record Answer(Outcome outcome, Problem problem, String error, Integer usedToday) {

        public Answer(Outcome outcome, Problem problem, String error) {
            this(outcome, problem, error, null);
        }

        public static Answer taken() {
            return new Answer(Outcome.TAKEN, null, null);
        }
    }

    Relay relay();

    /**
     * @param replyTo    where the customer's answer goes: the sender's address has no inbox
     * @param attachment may be null
     * @param key        64 hex digits, the same letter = the same key: the service does not take it twice
     */
    Answer send(RelaySender from, String replyTo, Letter letter, Letter.Attachment attachment, String key);
}
