package com.maxsolch.shop.delivery.app;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

/** Nova Poshta over real HTTP for the tests of several cabinets: records which key every call came with. */
public final class NpStub implements AutoCloseable {

    public record Call(String key, String what, JsonNode props) {
    }

    private static final ObjectMapper JSON = new ObjectMapper();
    private final HttpServer server;
    private final AtomicLong numbers = new AtomicLong(20450000000000L);
    /** «Model.method» → JSON of {@code data}; without one a sensible default. */
    private final Map<String, String> answers = new ConcurrentHashMap<>();
    private final Map<String, Integer> failing = new ConcurrentHashMap<>();
    public final List<Call> calls = new CopyOnWriteArrayList<>();

    public NpStub() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/json/", this::api);
        server.createContext("/orders/", this::print);
        server.start();
    }

    public String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    /** {@code what} may start with a key and a colon: the answer for this cabinet only. */
    public void answer(String what, String data) {
        answers.put(what, data);
    }

    /** HTTP {@code status} for every such call; 0 = fine again. */
    public void fail(String what, int status) {
        failing.put(what, status);
    }

    public List<Call> calls(String what) {
        return calls.stream().filter(c -> c.what().equals(what)).toList();
    }

    public List<String> keys(String what) {
        return calls(what).stream().map(Call::key).toList();
    }

    private void api(HttpExchange x) throws IOException {
        JsonNode in = JSON.readTree(x.getRequestBody());
        String key = in.path("apiKey").asText();
        String what = in.path("modelName").asText() + "." + in.path("calledMethod").asText();
        calls.add(new Call(key, what, in.path("methodProperties")));
        int bad = failing.getOrDefault(key + ":" + what, failing.getOrDefault(what, 0));
        if (bad > 0) {
            send(x, bad, "text/plain", new byte[0]);
            return;
        }
        String data = answers.getOrDefault(key + ":" + what, answers.getOrDefault(what, standard(key, what)));
        send(x, 200, "application/json", ("{\"success\":true,\"data\":" + data + "}").getBytes(StandardCharsets.UTF_8));
    }

    private String standard(String key, String what) {
        return switch (what) {
            case "Counterparty.save" -> "[{\"Ref\":\"rcp\",\"ContactPerson\":{\"data\":[{\"Ref\":\"rcp-contact\"}]}}]";
            case "InternetDocument.save" -> "[{\"Ref\":\"doc-" + key + "\",\"IntDocNumber\":\""
                    + numbers.incrementAndGet() + "\"}]";
            case "InternetDocument.update" -> "[{\"Ref\":\"doc-" + key + "\",\"IntDocNumber\":\"20450000000001\"}]";
            default -> "[]";
        };
    }

    private void print(HttpExchange x) throws IOException {
        String path = x.getRequestURI().getPath();
        calls.add(new Call(path.substring(path.lastIndexOf('/') + 1), "print", JSON.getNodeFactory().textNode(path)));
        try (PDDocument pdf = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            pdf.addPage(new PDPage());
            pdf.save(out);
            send(x, 200, "application/pdf", out.toByteArray());
        }
    }

    private static void send(HttpExchange x, int status, String type, byte[] body) throws IOException {
        x.getResponseHeaders().add("Content-Type", type);
        x.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
        if (body.length > 0) {
            x.getResponseBody().write(body);
        }
        x.close();
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
