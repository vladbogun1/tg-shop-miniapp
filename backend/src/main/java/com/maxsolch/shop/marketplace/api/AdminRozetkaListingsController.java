package com.maxsolch.shop.marketplace.api;

import com.maxsolch.shop.marketplace.app.MarketplaceListingWrites;
import com.maxsolch.shop.marketplace.app.MarketplaceListings;
import com.maxsolch.shop.marketplace.app.ShadowOrders;
import com.maxsolch.shop.platform.security.RequiredSuperAdmin;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.lang.Nullable;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Linking Rozetka items to our SKUs, and the shadow journal of Rozetka orders. Main admin only. */
@RestController
@RequestMapping("/api/admin/marketplace/rozetka")
@RequiredSuperAdmin
@Tag(name = "Admin Marketplace", description = "Rozetka store: account, linked items, shadow orders")
@SecurityRequirement(name = "bearer-jwt")
public class AdminRozetkaListingsController {

    public record RozetkaLinkRequest(long externalItemId, @Nullable String externalTitle, String productId,
                              @Nullable String variantId) {
    }

    public record RozetkaPauseRequest(boolean paused) {
    }

    public record RozetkaExtraMarkupRequest(int extraMarkupBp) {
    }

    public record RozetkaListingId(long id) {
    }

    private final MarketplaceListings listings;
    private final MarketplaceListingWrites writes;
    private final ShadowOrders orders;

    public AdminRozetkaListingsController(MarketplaceListings listings, MarketplaceListingWrites writes,
                                          ShadowOrders orders) {
        this.listings = listings;
        this.writes = writes;
        this.orders = orders;
    }

    @GetMapping("/items")
    @Operation(summary = "One page of the store's items as Rozetka shows them now, with their link")
    public MarketplaceListings.RozetkaItemPage remote(@RequestParam(defaultValue = "1") int page) {
        return listings.remote(page);
    }

    @GetMapping("/listings")
    @Operation(summary = "Linked items: our SKU, stock and price next to Rozetka's last known ones")
    public List<MarketplaceListings.ListingRow> linked() {
        return listings.linked();
    }

    @PostMapping("/listings")
    @Operation(summary = "Link a Rozetka item to our product (or its variant); nothing is written to Rozetka")
    public RozetkaListingId link(@RequestBody RozetkaLinkRequest body) {
        return new RozetkaListingId(writes.link(body.externalItemId(), body.externalTitle(), body.productId(),
                body.variantId()).getId());
    }

    @PutMapping("/listings/{id}/pause")
    @Operation(summary = "Pause or resume the sync of one linked item")
    public ResponseEntity<Void> pause(@PathVariable long id, @RequestBody RozetkaPauseRequest body) {
        writes.pause(id, body != null && body.paused());
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/listings/{id}/extra-markup")
    @Operation(summary = "The shop's own extra for one item over the site price, after Rozetka's cut (basis points)")
    public ResponseEntity<Void> extraMarkup(@PathVariable long id, @RequestBody RozetkaExtraMarkupRequest body) {
        writes.extraMarkup(id, body == null ? 0 : body.extraMarkupBp());
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/listings/{id}")
    @Operation(summary = "Remove the link (the item stays at Rozetka as it is)")
    public ResponseEntity<Void> unlink(@PathVariable long id) {
        writes.unlink(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/orders")
    @Operation(summary = "Rozetka orders as the shop read them (shadow journal), newest first")
    public List<ShadowOrders.ShadowOrderRow> orders(@RequestParam(required = false) String state,
                                         @RequestParam(defaultValue = "50") int limit) {
        return orders.list(state, limit);
    }
}
