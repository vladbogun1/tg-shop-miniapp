package com.maxsolch.shop.procurement.domain;

import com.maxsolch.shop.procurement.domain.Supply.Phase;
import com.maxsolch.shop.procurement.domain.SupplyStep.Bill;
import com.maxsolch.shop.procurement.domain.SupplyStep.Goods;
import org.junit.jupiter.api.Test;

import static com.maxsolch.shop.procurement.domain.SupplyStep.ofFixed;
import static org.assertj.core.api.Assertions.assertThat;

class SupplyStepTest {

    private static SupplyStep received(int aside, Bill bill, boolean incomplete, boolean hidden) {
        return ofFixed(new Goods(Phase.RECEIVED, false, aside, bill, incomplete, hidden));
    }

    @Test
    void theOpenBoxIsFinishedBeforeWhatWasPutAsideInTheLastOne() {
        assertThat(ofFixed(new Goods(Phase.PARTIAL, true, 2, Bill.DUE, false, false))).isEqualTo(SupplyStep.RECEIVE);
        assertThat(ofFixed(new Goods(Phase.PARTIAL, false, 2, Bill.DUE, false, false))).isEqualTo(SupplyStep.RESOLVE);
        assertThat(ofFixed(new Goods(Phase.PARTIAL, false, 0, Bill.DUE, false, false))).isEqualTo(SupplyStep.RECEIVE);
    }

    @Test
    void theWorkOnReceivedGoodsHasAnOrder() {
        assertThat(received(1, Bill.DUE, true, true)).isEqualTo(SupplyStep.RESOLVE);
        assertThat(received(0, Bill.DUE, true, true)).isEqualTo(SupplyStep.ENTER_FREIGHT);
        assertThat(received(0, Bill.NONE, true, true)).isEqualTo(SupplyStep.COMPLETE_CARDS);
        assertThat(received(0, Bill.NONE, false, true)).isEqualTo(SupplyStep.PUBLISH);
        assertThat(received(0, Bill.NONE, false, false)).isEqualTo(SupplyStep.NOTHING);
    }

    @Test
    void aBillThatHasNotComeDoesNotHoldTheGoods() {
        assertThat(received(0, Bill.LATER, false, true)).isEqualTo(SupplyStep.PUBLISH);
        assertThat(received(0, Bill.LATER, false, false)).isEqualTo(SupplyStep.ENTER_FREIGHT);
    }

    @Test
    void nothingIsLeftOfACancelledSupply() {
        assertThat(ofFixed(new Goods(Phase.CANCELLED, false, 3, Bill.DUE, false, false))).isEqualTo(SupplyStep.NOTHING);
    }
}
