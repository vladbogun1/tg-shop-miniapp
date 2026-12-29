package com.maxsolch.shop.seller;

import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.seller.app.SellerChoice;
import com.maxsolch.shop.seller.app.Sellers;
import com.maxsolch.shop.seller.domain.Seller;
import com.maxsolch.shop.seller.infra.SellerStore;

import org.mockito.quality.Strictness;

import java.util.List;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

/** The shop with a single legal seller. */
public final class OneSeller {

    public static final String ID = "00000000-0000-0000-0000-000000000001";

    private OneSeller() {
    }

    public static Sellers sellers() {
        return sellers(new Seller(ID, "Основной", 0, true));
    }

    public static Sellers sellers(Seller... all) {
        return new Sellers(new SellerStore(null) {
            @Override
            public List<Seller> all() {
                return List.of(all);
            }
        });
    }

    public static SellerChoice choice() {
        SellerChoice choice = mock(SellerChoice.class, withSettings().strictness(Strictness.LENIENT));
        when(choice.forNewOrder(anyLong())).thenReturn(UuidUtil.toBytes(ID));
        return choice;
    }
}
