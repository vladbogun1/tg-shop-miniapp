package com.maxsolch.shop.it;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maxsolch.shop.platform.config.RunningVersion;
import com.maxsolch.shop.platform.security.JwtService;
import com.maxsolch.shop.platform.security.Role;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/** «Что нового» over HTTP: a plain admin publishes, each admin has an own «seen» mark, future versions stay hidden. */
@AutoConfigureMockMvc
class WhatsNewIT extends AbstractMysqlIT {

    private static final long ANNA = 9_200_000_000_001L;
    private static final long BORYS = 9_200_000_000_002L;
    private static final String ROOT = "/api/admin/whats-new";

    @Autowired
    MockMvc mvc;
    @Autowired
    JwtService jwt;
    @Autowired
    ObjectMapper json;
    @MockitoBean
    RunningVersion running;

    @BeforeEach
    void setUp() {
        clean();
        when(running.imageTag()).thenReturn(Optional.of("v3.10.0"));
        for (long id : List.of(ANNA, BORYS)) {
            jdbc.update("INSERT INTO admin_users (telegram_user_id, name, role, active, finance, token_version) "
                    + "VALUES (?, ?, 'ADMIN', 1, 0, 0)", id, "IT admin " + id);
        }
    }

    @AfterEach
    void clean() {
        jdbc.update("DELETE FROM release_notes");
        jdbc.update("DELETE FROM release_note_seen");
        jdbc.update("DELETE FROM admin_audit_log WHERE admin_id = ?", ANNA);
        jdbc.update("DELETE FROM admin_users WHERE telegram_user_id IN (?, ?)", ANNA, BORYS);
    }

    @Test
    void newestVersionComesFirstAndANewerThanRunningOneIsHidden() throws Exception {
        publish("v3.10.0", "десятая");
        publish("v3.9.0", "девятая");
        publish("v3.11.0", "ещё не выкачена");

        assertThat(titles(get(ANNA, ""))).containsExactly("десятая", "девятая");
        assertThat(get(ANNA, "?limit=1").get("hasMore").asBoolean()).isTrue();

        when(running.imageTag()).thenReturn(Optional.empty());
        assertThat(titles(get(ANNA, ""))).as("a local run shows everything").hasSize(3);
    }

    @Test
    void withoutNotesThereIsNothingToTell() throws Exception {
        assertThat(count(ANNA)).isZero();
        assertThat(get(ANNA, "").get("notes")).isEmpty();
    }

    @Test
    void onlyAnAdminPublishesAndItIsAudited() throws Exception {
        MockHttpServletRequestBuilder asCustomer = MockMvcRequestBuilders.put(ROOT + "/v3.8.0")
                .header("Authorization", "Bearer " + jwt.issueToken(ANNA, Role.CUSTOMER, 0))
                .contentType(MediaType.APPLICATION_JSON).content(note("чужая"));
        assertThat(mvc.perform(asCustomer).andReturn().getResponse().getStatus()).isEqualTo(403);
        assertThat(audited()).isZero();

        publish("v3.8.0", "своя");
        assertThat(titles(get(ANNA, ""))).containsExactly("своя");
        assertThat(audited()).isEqualTo(1);
    }

    @Test
    void firstVisitIsToldAboutTheLastReleaseOnly() throws Exception {
        publish("v3.8.0", "старая");
        publish("v3.9.0", "последняя");

        JsonNode unseen = get(ANNA, "/unseen");
        assertThat(unseen.get("count").asInt()).isEqualTo(1);
        assertThat(unseen.get("title").asText()).isEqualTo("последняя");
    }

    @Test
    void seenIsPerAdminAndACorrectionIsNotNewsAgain() throws Exception {
        publish("v3.8.0", "первая");
        see(ANNA, get(ANNA, "").get("lastId").asLong());
        assertThat(count(ANNA)).isZero();
        assertThat(count(BORYS)).isEqualTo(1);

        publish("v3.8.0", "первая, исправленная");
        assertThat(count(ANNA)).isZero();
        assertThat(titles(get(ANNA, ""))).containsExactly("первая, исправленная");

        publish("v3.10.0", "вторая");
        publish("v3.9.0", "опоздавшая");
        assertThat(count(ANNA)).as("a late note of an older release is still news").isEqualTo(2);
        assertThat(get(ANNA, "").get("notes").findValuesAsText("unseen")).containsExactly("true", "true", "false");
    }

    @Test
    void seenNeverMovesBackAndCannotSilenceFutureNotes() throws Exception {
        publish("v3.8.0", "первая");
        see(ANNA, Long.MAX_VALUE);
        see(ANNA, 0);
        assertThat(count(ANNA)).isZero();

        publish("v3.9.0", "вторая");
        assertThat(count(ANNA)).isEqualTo(1);
    }

    @Test
    void aHalfFilledNoteIsRefusedAndNamed() throws Exception {
        MockHttpServletResponse noItems = send(ANNA, MockMvcRequestBuilders.put(ROOT + "/v3.8.0"),
                "{\"releasedOn\":\"2026-12-26\",\"title\":\"t\",\"summary\":\"s\",\"items\":[]}");
        assertThat(noItems.getStatus()).isEqualTo(400);
        assertThat(noItems.getContentAsString()).contains("items");
        assertThat(send(ANNA, MockMvcRequestBuilders.put(ROOT + "/v3.8.0"), note("t").replace("}]", "}],\"before\":\"было\""))
                .getStatus()).as("before without after").isEqualTo(400);
        assertThat(send(ANNA, MockMvcRequestBuilders.put(ROOT + "/latest"), note("t")).getStatus()).isEqualTo(400);
        assertThat(get(ANNA, "").get("notes")).isEmpty();
    }

    private static String note(String title) {
        return "{\"releasedOn\":\"2026-12-26\",\"title\":\"" + title + "\",\"summary\":\"кратко\",\"items\":[{\"kind\":\"NEW\","
                + "\"areas\":[\"SITE\",\"MINI_APP\"],\"title\":\"пункт\",\"text\":\"текст\"}]}";
    }

    private void publish(String version, String title) throws Exception {
        assertThat(send(ANNA, MockMvcRequestBuilders.put(ROOT + "/" + version), note(title)).getStatus()).isEqualTo(204);
    }

    private void see(long admin, long lastId) throws Exception {
        assertThat(send(admin, MockMvcRequestBuilders.post(ROOT + "/seen"), "{\"lastId\":" + lastId + "}").getStatus())
                .isEqualTo(204);
    }

    private int audited() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM admin_audit_log WHERE action = 'RELEASE_NOTE_PUBLISH' "
                + "AND admin_id = ?", Integer.class, ANNA);
    }

    private int count(long admin) throws Exception {
        return get(admin, "/unseen").get("count").asInt();
    }

    private static List<String> titles(JsonNode page) {
        List<String> out = new ArrayList<>();
        page.get("notes").forEach(n -> out.add(n.get("title").asText()));
        return out;
    }

    private JsonNode get(long admin, String path) throws Exception {
        MockHttpServletResponse res = send(admin, MockMvcRequestBuilders.get(ROOT + path), null);
        assertThat(res.getStatus()).isEqualTo(200);
        return json.readTree(res.getContentAsString());
    }

    private MockHttpServletResponse send(long admin, MockHttpServletRequestBuilder rb, String body) throws Exception {
        rb.header("Accept-Language", "ru").header("Authorization", "Bearer " + jwt.issueToken(admin, Role.ADMIN, 0));
        if (body != null) {
            rb.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        MockHttpServletResponse res = mvc.perform(rb).andReturn().getResponse();
        res.setCharacterEncoding("UTF-8");
        return res;
    }
}
