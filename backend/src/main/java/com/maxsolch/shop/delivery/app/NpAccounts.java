package com.maxsolch.shop.delivery.app;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maxsolch.shop.delivery.app.NovaPoshtaSenderService.SenderConfig;
import com.maxsolch.shop.delivery.domain.NovaPoshtaGateway;
import com.maxsolch.shop.delivery.domain.NpAccount;
import com.maxsolch.shop.delivery.domain.NpConnections;
import com.maxsolch.shop.delivery.domain.NpTrackingPush;
import com.maxsolch.shop.delivery.domain.OrderShipment;
import com.maxsolch.shop.delivery.infra.NpAccountRepository;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.seller.app.Sellers;
import lombok.extern.slf4j.Slf4j;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * Whose Nova Poshta key and sender to use — the one place that knows. A new waybill goes through {@link #forOrder}, the
 * checkout price and the street search through {@link #creating()}; everything about an existing waybill through {@link #of}, the cabinet
 * that made it: NP lets nobody else edit, delete or print it. Read on every call, so a switch works at once.
 */
@Slf4j
@Service
public class NpAccounts {

    /**
     * A cabinet ready to work with: its key is already inside {@code api} and {@code push}.
     *
     * @param sender null until loaded from the cabinet
     */
    public record Cabinet(String id, String name, SenderConfig sender, NovaPoshtaGateway api, NpTrackingPush push) {

        byte[] rowId() {
            return UuidUtil.toBytes(id);
        }
    }

    /** Rows of one cabinet, at most as many as NP takes in one request. */
    record Batch<T>(Cabinet cabinet, List<T> rows) {
    }

    private final NpAccountRepository repository;
    private final Sellers sellers;
    private final NpAccountKeys keys;
    private final NpConnections connections;
    private final ObjectMapper json;

    NpAccounts(NpAccountRepository repository, Sellers sellers, NpAccountKeys keys, NpConnections connections, ObjectMapper json) {
        this.repository = repository;
        this.sellers = sellers;
        this.keys = keys;
        this.connections = connections;
        this.json = json;
    }

    /** The cabinet of the main seller: new orders are its own, unless they are split between several. */
    public Cabinet creating() {
        return forOrder(null);
    }

    /** The cabinet a new waybill of the order is made in: its seller's. */
    Cabinet forOrder(@Nullable byte[] sellerId) {
        return byId(UuidUtil.toBytes(sellers.of(sellerId).id()));
    }

    boolean isCreating(NpAccount a) {
        return sellers.main().id().equals(UuidUtil.toString(a.getId()));
    }

    /** The order's seller is the main one: its branches are what the admin picks from. */
    boolean isMain(@Nullable byte[] sellerId) {
        return sellers.of(sellerId).main();
    }

    boolean closed(Cabinet c) {
        return row(c.rowId()).isClosed();
    }

    NpAccount row(byte[] id) {
        return repository.findById(id).orElseThrow(() -> NpErrors.bad("Такого кабинета Новой почты нет"));
    }

    /** Why the cabinet cannot make new waybills; null = it can. */
    @Nullable
    String notReady(byte[] id) {
        return notReady(row(id));
    }

    @Nullable
    String notReady(NpAccount a) {
        if (a.isClosed()) {
            return "он закрыт";
        }
        if (keys.open(a) == null) {
            return "нет рабочего ключа API";
        }
        SenderConfig sender = sender(a);
        return sender == null || !sender.complete() ? "не выбраны отделения отправки" : null;
    }

    /**
     * The cabinet that made this waybill; for a typed-in number or none — the creating one (it can only ask for the status).
     * A waybill made with our key but without a cabinet is from the version before V113: the first one's.
     */
    public Cabinet of(OrderShipment s) {
        if (!ours(s)) {
            return creating();
        }
        return byId(s.getNpAccountId() == null ? NpAccount.firstId() : s.getNpAccountId());
    }

    Cabinet byId(byte[] id) {
        return cabinet(row(id));
    }

    Optional<Cabinet> find(byte[] id) {
        return repository.findById(id).map(this::cabinet);
    }

    /** Working cabinets with a sender: their branches must stay open. */
    List<Cabinet> working() {
        return repository.findAllByOrderByCreatedAtAsc().stream().filter(a -> !a.isClosed()).map(this::cabinet).toList();
    }

    /** False on a stand without any key: nothing to ask NP about. */
    boolean anyKey() {
        return repository.findAll().stream().anyMatch(a -> keys.open(a) != null);
    }

    /** Whose key reads the branch directory: the creating cabinet's, else any that works; null without one. */
    String directoryKey() {
        List<NpAccount> all = new ArrayList<>(repository.findAllByOrderByCreatedAtAsc());
        all.sort(Comparator.comparing(a -> !isCreating(a)));
        return all.stream().map(keys::open).filter(Objects::nonNull).findFirst().orElse(null);
    }

    boolean single() {
        return repository.count() < 2;
    }

    boolean dryRun() {
        return connections.dryRun();
    }

    /** {@code rows} split by the cabinet of their waybill and into requests of {@code size}, the order kept. */
    <T> List<Batch<T>> batches(Collection<T> rows, Function<T, OrderShipment> waybill, int size) {
        Map<String, Cabinet> cabinets = new HashMap<>();
        Map<String, List<T>> byCabinet = new LinkedHashMap<>();
        for (T row : rows) {
            Cabinet c = of(waybill.apply(row), cabinets);
            byCabinet.computeIfAbsent(c.id(), k -> new ArrayList<>()).add(row);
        }
        List<Batch<T>> out = new ArrayList<>();
        byCabinet.forEach((id, mine) -> {
            for (int i = 0; i < mine.size(); i += size) {
                out.add(new Batch<>(cabinets.get(id), mine.subList(i, Math.min(mine.size(), i + size))));
            }
        });
        return out;
    }

    /** {@link #of} that reads each cabinet once for a page of waybills. */
    private Cabinet of(OrderShipment s, Map<String, Cabinet> seen) {
        String key = !ours(s) ? "creating" : s.getNpAccountId() == null ? "" : UuidUtil.toString(s.getNpAccountId());
        Cabinet c = seen.computeIfAbsent(key, k -> of(s));
        seen.put(c.id(), c);
        return c;
    }

    private static boolean ours(OrderShipment s) {
        return s != null && OrderShipment.ORIGIN_API.equals(s.getOrigin());
    }

    /** What to call the cabinet of a waybill on the order screen; empty while there is only one. */
    Function<OrderShipment, String> labels() {
        Map<String, String> names = new HashMap<>();
        repository.findAll().forEach(a -> names.put(UuidUtil.toString(a.getId()), a.getName()));
        if (names.size() < 2) {
            return s -> null;
        }
        return s -> !ours(s) ? null
                : names.get(UuidUtil.toString(s.getNpAccountId() == null ? NpAccount.firstId() : s.getNpAccountId()));
    }

    Cabinet cabinet(NpAccount a) {
        String key = keys.open(a);
        return new Cabinet(UuidUtil.toString(a.getId()), a.getName(), sender(a), connections.api(key),
                connections.push(key));
    }

    SenderConfig sender(NpAccount a) {
        if (a.getSenderJson() == null || a.getSenderJson().isBlank()) {
            return null;
        }
        try {
            return json.readValue(a.getSenderJson(), SenderConfig.class);
        } catch (JsonProcessingException e) {
            log.warn("Unreadable sender of NP cabinet «{}»: {}", a.getName(), e.getOriginalMessage());
            return null;
        }
    }

    void setSender(NpAccount a, SenderConfig sender) {
        try {
            a.setSenderJson(json.writeValueAsString(sender));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
