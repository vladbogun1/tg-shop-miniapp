package com.maxsolch.shop.mail;

import com.maxsolch.shop.mail.domain.Letter;
import com.maxsolch.shop.mail.domain.Mailbox;
import com.maxsolch.shop.mail.infra.MailProperties;
import com.maxsolch.shop.mail.infra.SmtpClient;
import com.maxsolch.shop.platform.config.AppProperties;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** What really goes to the mail server, read by a tiny one. */
class SmtpClientTest {

    @Test
    void introducesItselfAndSignsTheLetterWithTheDomainOfTheSite() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            server.setSoTimeout(10_000);
            CompletableFuture<List<String>> heard = CompletableFuture.supplyAsync(() -> talk(server));
            MailProperties props = new MailProperties();
            props.setHost("127.0.0.1");
            props.setPort(server.getLocalPort());
            props.setTls(false);
            AppProperties app = new AppProperties();
            app.getSite().setBaseUrl("https://shop.test/");

            SmtpClient.Result sent = new SmtpClient(props, app).send(new Mailbox("shop@mail.test", "secret"),
                    new Letter("a@b.com", "Hello", "<b>Hi</b>", "Hi"), null);

            assertThat(sent.ok()).as(sent.error()).isTrue();
            List<String> lines = heard.get(10, TimeUnit.SECONDS);
            assertThat(lines).contains("EHLO shop.test");
            assertThat(lines).filteredOn(l -> l.startsWith("Message-ID:")).singleElement().asString()
                    .matches("Message-ID: <[0-9a-f-]{36}@shop\\.test>");
        }
    }

    private static List<String> talk(ServerSocket server) {
        List<String> heard = new ArrayList<>();
        try (Socket s = server.accept()) {
            s.setSoTimeout(10_000);
            BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
            say(s, "220 test");
            boolean letter = false;
            for (String line = in.readLine(); line != null; line = in.readLine()) {
                heard.add(line);
                if (letter) {
                    if (line.equals(".")) {
                        letter = false;
                        say(s, "250 taken");
                    }
                } else if (line.startsWith("EHLO")) {
                    say(s, "250-test\r\n250 AUTH PLAIN");
                } else if (line.startsWith("AUTH")) {
                    say(s, "235 ok");
                } else if (line.equals("DATA")) {
                    letter = true;
                    say(s, "354 go");
                } else if (line.equals("QUIT")) {
                    say(s, "221 bye");
                    return heard;
                } else {
                    say(s, "250 ok");
                }
            }
        } catch (IOException e) {
            heard.add("broken: " + e.getMessage());
        }
        return heard;
    }

    private static void say(Socket s, String line) throws IOException {
        s.getOutputStream().write((line + "\r\n").getBytes(StandardCharsets.US_ASCII));
        s.getOutputStream().flush();
    }
}
