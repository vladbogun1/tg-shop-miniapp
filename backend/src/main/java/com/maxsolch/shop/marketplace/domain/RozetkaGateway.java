package com.maxsolch.shop.marketplace.domain;

import java.time.LocalDateTime;
import java.util.List;

/**
 * The Rozetka Seller API as the shop uses it (port; the client is {@code marketplace.infra.rozetka}). Read calls only
 * at this stage: no stock, status, message or item is written to Rozetka. Every call fails with
 * {@link MarketplaceException} — {@code HTTP_DISABLED} when real calls are switched off on this server.
 *
 * <p>Rozetka answers HTTP 200 even on errors; the client reads {@code success}/{@code errors}. Times are Kyiv
 * local time without a zone, as Rozetka sends them.
 */
public interface RozetkaGateway {

    /** {@code POST /sites}: a fresh token (old tokens keep working, a second login does not end other sessions). */
    Session login(String username, String password);

    /** {@code GET /items/search}, one page (20 rows). */
    Chunk<Item> items(String token, int page);

    /** {@code GET /orders/search?types=1&changed_from=…&expand=purchases}, one page; no buyer data is returned. */
    Chunk<Order> orders(String token, LocalDateTime changedFrom, int page);

    record Session(String token, long marketId, String marketTitle) {
    }

    record Chunk<T>(List<T> rows, int pageCount) {
    }

    record Item(long id, String name, String article, long priceMinor, int stock, String url, String photo) {
    }

    record Order(long id, int status, Integer statusGroup, long totalMinor, LocalDateTime created,
                 LocalDateTime changed, List<Purchase> purchases) {
    }

    record Purchase(long id, long itemId, String name, int quantity, long priceMinor) {
    }
}
