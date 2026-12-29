package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.util.Money;
import com.maxsolch.shop.procurement.app.SupplyCorrectionViews.SupplyCorrectionKind;
import com.maxsolch.shop.procurement.domain.BatchCost;
import com.maxsolch.shop.procurement.domain.BatchLimits;
import com.maxsolch.shop.procurement.domain.PreorderBatchItem;
import com.maxsolch.shop.procurement.domain.SupplyDocument;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.infra.SupplyDocumentRepository;
import com.maxsolch.shop.procurement.infra.SupplyLineRepository;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/** «Не та закупка»: every unit of the line — on the way, on the shelf and sold — was bought for this. */
@Component
class PriceCorrection implements CorrectionStep {

    private final SupplyDocumentRepository documents;
    private final SupplyLineRepository lines;
    private final PurchasePrices prices;

    PriceCorrection(SupplyDocumentRepository documents, SupplyLineRepository lines, PurchasePrices prices) {
        this.documents = documents;
        this.lines = lines;
        this.prices = prices;
    }

    @Override
    public SupplyCorrectionKind kind() {
        return SupplyCorrectionKind.PRICE;
    }

    @Override
    public Righted apply(Work w) {
        SupplyLine l = SupplyCorrections.line(w);
        Long unit = BatchLimits.unitPrice(w.asked().unitMinor());
        String currency = w.batch().getCurrency();
        BigDecimal rate = BatchCost.rateOf(currency, w.batch().getFxRate());
        if (unit == null || rate == null || !currency.equals(w.asked().currency())) {
            throw new DomainException.BadRequest(SupplyError.VALIDATION);
        }
        List<PreorderBatchItem> came = prices.of(List.of(l.getId()));
        long sum = Math.multiplyExact(unit, (long) l.getQtyOrdered());
        long net = BatchCost.toUah(sum, rate);
        boolean right = Objects.equals(l.getNetUahMinor(), net) && came.stream()
                .allMatch(i -> i.getReceiptKind() == PreorderBatchItem.Receipt.REPLACEMENT || unit.equals(i.getUnitPriceFx()));
        if (right) {
            return null;
        }
        String was = l.getNetUahMinor() == null ? null : String.valueOf(!came.isEmpty() && !"UAH".equals(currency) ? came.getFirst().getUnitPriceFx()
                : (Long) Money.quotient(l.getNetUahMinor(), l.getQtyOrdered()));
        prices.set(l, came, unit);
        SupplyDocument d = documents.findById(l.getDocumentId()).orElseThrow();
        l.repriced(currency.equals(d.getCurrency()) ? sum : null, net, w.now());
        lines.save(l);
        return new Righted(SupplyCorrections.name(l), l.getId(), was, String.valueOf(unit), List.of());
    }
}
