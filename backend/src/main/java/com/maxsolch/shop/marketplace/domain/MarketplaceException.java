package com.maxsolch.shop.marketplace.domain;

import com.maxsolch.shop.platform.error.DomainException;

/** A failed marketplace call, with a reason the admin can act on. Never carries a password or a token. */
public final class MarketplaceException {

    private MarketplaceException() {
    }

    public static DomainException httpDisabled() {
        return new DomainException.Unavailable(MarketplaceError.HTTP_DISABLED);
    }

    public static DomainException rejected(String why) {
        return new DomainException.BadRequest(MarketplaceError.LOGIN_REJECTED, why == null ? "" : why);
    }

    public static DomainException unavailable(String why) {
        return new DomainException.Unavailable(MarketplaceError.UNAVAILABLE, why == null ? "" : why);
    }

    public static DomainException keyMismatch() {
        return new DomainException.Conflict(MarketplaceError.KEY_MISMATCH);
    }

    public static DomainException tokenExpired() {
        // not Unauthorized: a 401 would sign the admin out of the shop
        return new DomainException.Unavailable(MarketplaceError.TOKEN_EXPIRED);
    }

    /** The token was refused: the caller logs in again once. */
    public static boolean tokenExpired(DomainException e) {
        return e.errorCode() == MarketplaceError.TOKEN_EXPIRED;
    }
}
