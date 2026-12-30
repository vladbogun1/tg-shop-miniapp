package com.maxsolch.shop.recap.app;

import com.maxsolch.shop.audit.app.AdminAuditService;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.web.CurrentActor;
import com.maxsolch.shop.recap.domain.RecapFiles;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class YearRecapTest {

    private static final long ANNA = 1;
    private static final long BORYS = 2;

    private final Map<String, String> stored = new HashMap<>();
    private final CurrentActor actor = mock(CurrentActor.class);
    private final AdminAuditService audit = mock(AdminAuditService.class);
    private final YearRecap recap = new YearRecap(new RecapFiles() {
        @Override
        public boolean exists(int year, long adminId) {
            return stored.containsKey(year + "/" + adminId);
        }

        @Override
        public Optional<String> read(int year, long adminId) {
            return Optional.ofNullable(stored.get(year + "/" + adminId));
        }

        @Override
        public void write(int year, long adminId, String html) {
            stored.put(year + "/" + adminId, html);
        }
    }, actor, audit);

    @Test
    void anAdminReadsOnlyTheOwnPage() {
        recap.publish(2026, ANNA, "<p>Anna</p>");

        when(actor.userId()).thenReturn(ANNA);
        assertThat(recap.status(2026).available()).isTrue();
        assertThat(recap.page(2026).html()).isEqualTo("<p>Anna</p>");

        when(actor.userId()).thenReturn(BORYS);
        assertThat(recap.status(2026).available()).isFalse();
        assertThatThrownBy(() -> recap.page(2026)).isInstanceOf(DomainException.NotFound.class);
    }

    @Test
    void anEmptyHugeOrMisdatedPageIsRefused() {
        assertThatThrownBy(() -> recap.publish(2026, ANNA, " ")).isInstanceOf(DomainException.BadRequest.class);
        assertThatThrownBy(() -> recap.publish(2026, ANNA, "x".repeat(YearRecap.MAX_CHARS + 1)))
                .isInstanceOf(DomainException.BadRequest.class);
        assertThatThrownBy(() -> recap.publish(1999, ANNA, "<p></p>")).isInstanceOf(DomainException.BadRequest.class);
        assertThat(stored).isEmpty();
        verify(audit, never()).record(any(), any(), any(), any());
    }

    @Test
    void publishingIsAudited() {
        recap.publish(2026, BORYS, "<p></p>");
        verify(audit).record("YEAR_RECAP_PUBLISH", "YEAR_RECAP", "2026", "админ 2");
    }
}
