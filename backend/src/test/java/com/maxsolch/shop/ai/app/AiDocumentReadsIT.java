package com.maxsolch.shop.ai.app;

import com.maxsolch.shop.ai.app.AiDocumentReads.Look;
import com.maxsolch.shop.ai.app.AiDocumentReads.State;
import com.maxsolch.shop.ai.domain.AiError;
import com.maxsolch.shop.ai.domain.AiFile;
import com.maxsolch.shop.ai.domain.JobStatus;
import com.maxsolch.shop.ai.domain.PicturePart;
import com.maxsolch.shop.ai.infra.AiFileRepository;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.it.AbstractMysqlIT;
import com.maxsolch.shop.settings.app.SettingsService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

/** Two independent looks at the same pictures, each paid once, and never more than two readings of supplies at a time. */
class AiDocumentReadsIT extends AbstractMysqlIT {

    private static final long OWNER = 7L;

    @Autowired
    AiDocumentReads documents;
    @Autowired
    AiJobLifecycle lifecycle;
    @Autowired
    AiFileRepository files;
    @Autowired
    SettingsService settings;
    @MockitoBean
    AiAgent agent;

    private final List<Long> started = new ArrayList<>();

    @BeforeEach
    void setUp() {
        when(agent.configured()).thenReturn(true);
        settings.update(Map.of(AiSettings.ENABLED, true, AiSettings.FEATURE_SUPPLY, true, AiSettings.FEATURE_CARD, true));
        jdbc.update("update ai_jobs set status = 'CANCELED' where status in ('QUEUED', 'RUNNING')");
    }

    @AfterEach
    void tidy() {
        Map<String, Object> reset = new HashMap<>();
        List.of(AiSettings.ENABLED, AiSettings.FEATURE_SUPPLY, AiSettings.FEATURE_CARD).forEach(k -> reset.put(k, null));
        settings.update(reset);
        started.forEach(id -> jdbc.update("update ai_jobs set status = 'CANCELED' where id = ? and status in ('QUEUED', 'RUNNING')", id));
    }

    private AiFile file(long admin) {
        return files.save(AiFile.of(admin, UUID.randomUUID().toString(), "a.png", "it/" + UUID.randomUUID(), "image/png", 3, null, null, Instant.now()));
    }

    private static Look look(String key, AiFile f, boolean thorough) {
        return new Look(key, List.of(new PicturePart(f.getId(), "p" + f.getId(), 0, PicturePart.Area.ALL)), thorough, "Прочитай", "it-1");
    }

    private long start(Look look) {
        long id = documents.start(OWNER, look);
        started.add(id);
        return id;
    }

    @Test
    void theSecondLookReadsTheSameFilesAndARepeatedStartFindsTheTask() {
        AiFile f = file(OWNER);
        String s = "s" + f.getId();
        long a = start(look(s + "-a", f, false));
        long b = start(look(s + "-b", f, true));

        assertThat(b).isNotEqualTo(a);
        assertThat(start(look(s + "-a", f, false))).isEqualTo(a);
        assertThat(files.findById(f.getId()).orElseThrow().getJobId()).isEqualTo(a);
        assertThat(jdbc.queryForObject("select image_manifest->>'$[0].pageId' from ai_jobs where id = ?", String.class, b))
                .isEqualTo("p" + f.getId());

        assertThat(lifecycle.claimNext("it-doc", 5)).extracting(c -> c.job().getId()).contains(a);
        lifecycle.complete(a, "it-doc", JobStatus.DONE, "{}", false);
        assertThat(documents.outcome(a, OWNER)).isEqualTo(new AiDocumentReads.Outcome(State.DONE, "{}", null, null));
        // finished, and still the same task: a look is paid once
        assertThat(start(look(s + "-a", f, false))).isEqualTo(a);
    }

    @Test
    void anotherPersonsPictureIsNotFound() {
        AiFile f = file(8L);
        assertThatThrownBy(() -> start(look("s" + f.getId() + "-a", f, false))).isInstanceOfSatisfying(DomainException.class,
                e -> assertThat(e.errorCode()).isEqualTo(AiError.FILE_NOT_FOUND));
    }

    @Test
    void twoReadingsOfSuppliesRunAtOnceTheThirdWaitsAndLetsOthersThrough() {
        AiFile f = file(OWNER);
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            ids.add(start(look("s" + f.getId() + "-t-" + i, f, true)));
        }
        jdbc.update("insert into ai_jobs (feature, status, admin_id, subject_type, subject_id, effort, created_at) "
                + "values ('CARD', 'QUEUED', 7, 'PRODUCT', ?, 'low', now(6))", UUID.randomUUID().toString());
        long card = jdbc.queryForObject("select max(id) from ai_jobs", Long.class);
        started.add(card);

        assertThat(lifecycle.claimNext("it-doc", 5)).extracting(c -> c.job().getId()).containsExactly(ids.get(0), ids.get(1), card);
        assertThat(lifecycle.claimNext("it-doc", 5)).isEmpty();
    }
}
