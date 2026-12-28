package com.maxsolch.shop.seller.app;

import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.seller.domain.Seller;
import com.maxsolch.shop.seller.domain.SellerError;
import com.maxsolch.shop.seller.infra.SellerStore;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * The sellers (ФОПы) and which of them is the main one. Not to be confused with «seller» in the notifications, which
 * is the shop's staff. A seller comes and goes together with its Nova Poshta cabinet: {@code delivery} registers,
 * renames and removes it in the same transaction, under the same id.
 */
@Service
public class Sellers {

    private final SellerStore store;

    public Sellers(SellerStore store) {
        this.store = store;
    }

    public List<Seller> all() {
        return store.all();
    }

    public Seller main() {
        return all().stream().filter(Seller::main).findFirst()
                .orElseThrow(() -> new IllegalStateException("No main seller"));
    }

    /** The seller of an order: {@code null} (written by the version before V117) is the main one. */
    public Seller of(@Nullable byte[] sellerId) {
        return sellerId == null ? main() : require(UuidUtil.toString(sellerId));
    }

    public Seller require(String id) {
        return all().stream().filter(s -> s.id().equals(id)).findFirst()
                .orElseThrow(() -> new DomainException.BadRequest(SellerError.UNKNOWN));
    }

    public void register(byte[] id, String name) {
        store.add(id, name);
    }

    public void rename(byte[] id, String name) {
        store.rename(id, name);
    }

    /** Refused by the database while an order or a cashier is its own. */
    public void remove(byte[] id) {
        try {
            store.remove(id);
        } catch (DataIntegrityViolationException e) {
            throw new DomainException.BadRequest(SellerError.IN_USE);
        }
    }

    /** New orders go to this one. The orders already placed stay where they are. */
    public void makeMain(byte[] id, String name) {
        store.makeMain(id, name);
    }
}
