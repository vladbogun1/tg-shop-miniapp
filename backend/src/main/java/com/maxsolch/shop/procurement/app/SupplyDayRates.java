package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.time.ShopZone;
import com.maxsolch.shop.procurement.domain.NbuRates;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.infra.SupplyRepository;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;

/** The official rate of a day for whoever fills in a supply: a hint, a person may type another one. Asked outside of any transaction. */
@Service
public class SupplyDayRates {

    /** @param rate UAH for one unit */
    public record SupplyDayRate(String currency, String rate, LocalDate date) {
    }

    private final SupplyRepository supplies;
    private final SupplyAccess access;
    private final NbuRates bank;
    private final Clock clock;
    private final ShopZone zone;

    public SupplyDayRates(SupplyRepository supplies, SupplyAccess access, NbuRates bank, Clock clock, ShopZone zone) {
        this.supplies = supplies;
        this.access = access;
        this.bank = bank;
        this.clock = clock;
        this.zone = zone;
    }

    /** @param date null — today */
    public SupplyDayRate of(long id, String currency, LocalDate date) {
        Supply s = supplies.findById(id).filter(x -> !x.deleted()).orElseThrow(() -> new DomainException.NotFound(SupplyError.NOT_FOUND));
        access.requireChange(s);
        LocalDate today = zone.today(clock);
        LocalDate day = date == null ? today : date;
        if (!SupplyCostPlan.CURRENCIES.contains(currency) || day.isAfter(today)) {
            throw new DomainException.BadRequest(SupplyError.VALIDATION);
        }
        return new SupplyDayRate(currency, bank.rate(currency, day).stripTrailingZeros().toPlainString(), day);
    }
}
