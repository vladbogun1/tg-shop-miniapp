package com.maxsolch.shop.order.domain;

import com.maxsolch.shop.order.domain.OrderItemChange.Cause;
import com.maxsolch.shop.order.domain.OrderItemChange.Kind;
import com.maxsolch.shop.order.domain.OrderItemHistory.Entry;
import com.maxsolch.shop.order.domain.OrderItemHistory.Group;
import com.maxsolch.shop.order.domain.OrderItemHistory.View;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The journal folded into what is shown under the lines: what the admin sees and what the customer sees. */
class OrderItemHistoryTest {

    private static final Instant T0 = Instant.parse("2026-12-26T10:00:00Z");

    private final Order order = order();
    private final List<OrderItemChange> log = new ArrayList<>();

    @Test
    void replacedTwice_adminSeesBoth_customerOnlyWhatTheyOrdered() {
        line(3, "C", 1);
        replaced(snap(1, "A", 1), snap(2, "B", 1), true, 0);
        replaced(snap(2, "B", 1), snap(3, "C", 1), true, 60);

        assertThat(admin()).containsExactly("3: REPLACED B, REPLACED A");
        assertThat(customer()).containsExactly("3: REPLACED A");
    }

    @Test
    void replacedAndPutBack_leavesNothing() {
        line(3, "A", 1);
        replaced(snap(1, "A", 1), snap(2, "B", 1), true, 0);
        replaced(snap(2, "B", 1), snap(3, "A", 1), true, 60);

        assertThat(admin()).isEmpty();
        assertThat(customer()).isEmpty();
    }

    @Test
    void removedAndAddedAgain_leavesNothing() {
        line(2, "A", 1);
        removed(snap(1, "A", 1), 0, false);
        added(snap(2, "A", 1), 1, false);

        assertThat(admin()).isEmpty();
        assertThat(customer()).isEmpty();
    }

    @Test
    void quantity_isTheNetDifference() {
        line(1, "A", 4);
        quantity(1, "A", 2, 3, 0);
        quantity(1, "A", 3, 4, 60);

        assertThat(admin()).containsExactly("1: QUANTITY A 2→4");
        assertThat(customer()).containsExactly("1: QUANTITY A 2→4");
    }

    @Test
    void quantityThenUnitsFromAMerge_areTwoDifferentThings() {
        line(1, "A", 5);
        quantity(1, "A", 1, 2, 0);
        log.add(change(Kind.MERGED_IN, 60, false).before(snap(1, "A", 2)).after(snap(1, "A", 5)).build());

        assertThat(admin()).containsExactly("1: QUANTITY A 1→2, MERGED_IN A");
        assertThat(customer()).containsExactly("1: QUANTITY A 1→2, MERGED_IN A");
    }

    @Test
    void quantityCutBelowWhatWasMerged_neverShowsANegativeNumber() {
        line(1, "A", 1);
        quantity(1, "A", 1, 2, 0);
        log.add(change(Kind.MERGED_IN, 60, false).before(snap(1, "A", 2)).after(snap(1, "A", 5)).build());
        quantity(1, "A", 5, 1, 120);

        assertThat(admin()).containsExactly("1: QUANTITY A 4→1, MERGED_IN A");
    }

    @Test
    void removedAndPutBackAtAnotherPrice_staysVisible() {
        line(2, "A", 1);
        removed(snap(1, "A", 1), 0, false);
        added(new ItemSnapshot(2L, product("A"), null, "A", null, 150L, false, 1), 1, false);

        assertThat(admin()).containsExactly("2: ADDED A", "-: REMOVED A");
    }

    @Test
    void quantityThereAndBack_leavesNothing() {
        line(1, "A", 2);
        quantity(1, "A", 2, 3, 0);
        quantity(1, "A", 3, 2, 60);

        assertThat(admin()).isEmpty();
    }

    @Test
    void quantityOfAFreshlyAddedLine_isPartOfAddingIt() {
        line(5, "N", 3);
        added(snap(5, "N", 1), 0, false);
        quantity(5, "N", 1, 3, 1);

        assertThat(admin()).containsExactly("5: ADDED N");
        assertThat(customer()).containsExactly("5: ADDED N");
    }

    @Test
    void addedByMistakeAndRemoved_isASlip() {
        added(snap(5, "N", 1), 0, false);
        removed(snap(5, "N", 1), 2, false);

        assertThat(admin()).isEmpty();
        assertThat(customer()).isEmpty();
    }

    @Test
    void addedWithAMessageAndRemoved_isShownToBoth() {
        added(snap(5, "N", 1), 0, true);
        removed(snap(5, "N", 1), 2, false);

        assertThat(admin()).containsExactly("-: REMOVED N");
        assertThat(customer()).containsExactly("-: REMOVED N");
    }

    @Test
    void addedLongAgoWithoutAMessageAndRemoved_onlyTheAdminSees() {
        added(snap(5, "N", 1), 0, false);
        removed(snap(5, "N", 1), 600, false);

        assertThat(admin()).containsExactly("-: REMOVED N");
        assertThat(customer()).isEmpty();
    }

    @Test
    void theReplacementRemovedLater_theCustomerLosesWhatTheyOrdered() {
        replaced(snap(1, "A", 1), snap(2, "B", 1), true, 0);
        removed(snap(2, "B", 1), 60, false);

        assertThat(admin()).containsExactly("-: REMOVED B, REPLACED A");
        assertThat(customer()).containsExactly("-: REMOVED A");
    }

    @Test
    void replacementJoinsALineAlreadyOrdered() {
        line(2, "B", 2);
        replaced(snap(1, "A", 1), snap(2, "B", 1), false, 0);

        assertThat(customer()).containsExactly("2: REPLACED A");
    }

    @Test
    void theJoinedLineRemovedLater_theCustomerLosesBothThingsTheyOrdered() {
        replaced(snap(1, "A", 1), snap(2, "B", 1), false, 0);
        removed(snap(2, "B", 2), 60, false);

        assertThat(customer()).containsExactly("-: REMOVED B", "-: REMOVED A");
        assertThat(OrderItemHistory.forCustomer(order, log).groups().get(0).entries().get(0).item().getQuantity())
                .as("the second unit of B stood in for A").isEqualTo(1);
    }

    @Test
    void replacedTwiceIntoAnOrderedLineThenRemoved_onlyTheLastUnitsWereStandIns() {
        replaced(snap(1, "A", 1), snap(5, "X", 2), true, 0);
        replaced(snap(5, "X", 2), snap(2, "B", 1), false, 5);
        removed(snap(2, "B", 4), 60, false);

        assertThat(customer()).containsExactly("-: REMOVED B", "-: REMOVED A");
        assertThat(OrderItemHistory.forCustomer(order, log).groups().get(0).entries().get(0).item().getQuantity()).isEqualTo(3);
    }

    @Test
    void lineWithAStandInRemovedPutBackAndRemovedAgain_keepsTheOrderedQuantity() {
        replaced(snap(1, "A", 1), snap(2, "B", 1), false, 0);
        removed(snap(2, "B", 4), 30, false);
        added(snap(9, "B", 4), 60, false);
        removed(snap(9, "B", 4), 90, false);

        assertThat(customer()).containsExactly("-: REMOVED B", "-: REMOVED A");
        assertThat(OrderItemHistory.forCustomer(order, log).groups().get(0).entries().get(0).item().getQuantity()).isEqualTo(3);
    }

    @Test
    void lineWithAStandInReplacedAsAWhole_showsTheOrderedQuantity() {
        line(5, "C", 4);
        replaced(snap(1, "A", 1), snap(2, "B", 1), false, 0);
        replaced(snap(2, "B", 4), snap(5, "C", 4), true, 30);

        assertThat(OrderItemHistory.forCustomer(order, log).groups().get(0).entries())
                .extracting(e -> e.item().getTitle() + e.item().getQuantity()).containsExactly("A1", "B3");
    }

    @Test
    void lineWithAStandInReplacedAndPutBackThenRemoved_keepsTheOrderedQuantity() {
        replaced(snap(1, "A", 1), snap(2, "B", 1), false, 0);
        replaced(snap(2, "B", 4), snap(5, "X", 4), true, 30);
        replaced(snap(5, "X", 4), snap(9, "B", 4), true, 60);
        removed(snap(9, "B", 4), 90, false);

        assertThat(OrderItemHistory.forCustomer(order, log).groups()).flatExtracting(Group::entries)
                .extracting(e -> e.item().getTitle() + e.item().getQuantity()).containsExactly("B3", "A1");
    }

    @Test
    void joinedAnOrderedLineWhichThenBecameTheFirstGoodsAgain_theOrderedLineIsNotForgotten() {
        line(9, "A", 1);
        replaced(snap(1, "A", 1), snap(2, "B", 1), false, 0);
        replaced(snap(2, "B", 4), snap(9, "A", 1), true, 30);

        assertThat(OrderItemHistory.forCustomer(order, log).groups()).flatExtracting(Group::entries)
                .extracting(e -> e.item().getTitle() + e.item().getQuantity()).containsExactly("B3");
        assertThat(admin()).containsExactly("9: REPLACED B");
    }

    @Test
    void theSameThroughOneMoreStep() {
        line(9, "A", 1);
        replaced(snap(1, "A", 1), snap(2, "B", 1), false, 0);
        replaced(snap(2, "B", 4), snap(5, "Y", 2), true, 30);
        replaced(snap(5, "Y", 2), snap(9, "A", 1), true, 60);

        assertThat(OrderItemHistory.forCustomer(order, log).groups()).flatExtracting(Group::entries)
                .extracting(e -> e.item().getTitle() + e.item().getQuantity()).containsExactly("B3");
    }

    @Test
    void quantityChanged_thenReplacedAndPutBack_theQuantityIsStillTold() {
        line(3, "A", 2);
        quantity(1, "A", 3, 2, 0);
        replaced(snap(1, "A", 2), snap(2, "B", 2), true, 30);
        replaced(snap(2, "B", 2), snap(3, "A", 2), true, 60);

        assertThat(admin()).containsExactly("3: QUANTITY A 3→2");
        assertThat(customer()).containsExactly("3: QUANTITY A 3→2");
    }

    @Test
    void quantityChangedBeforeAndAfterTheRoundTrip_isOneChange() {
        line(3, "A", 1);
        quantity(1, "A", 3, 2, 0);
        replaced(snap(1, "A", 2), snap(2, "B", 2), true, 30);
        replaced(snap(2, "B", 2), snap(3, "A", 2), true, 60);
        quantity(3, "A", 2, 1, 90);

        assertThat(customer()).containsExactly("3: QUANTITY A 3→1");
    }

    @Test
    void mergedUnits_thenReplacedAndPutBack_theMergeIsStillTold() {
        line(3, "A", 2);
        log.add(change(Kind.MERGED_IN, 0, false).before(snap(1, "A", 1)).after(snap(1, "A", 2)).build());
        replaced(snap(1, "A", 2), snap(2, "B", 1), true, 30);
        replaced(snap(2, "B", 1), snap(3, "A", 2), true, 60);

        assertThat(customer()).containsExactly("3: MERGED_IN A");
    }

    @Test
    void addedFirst_thenMarkedAsAReplacement() {
        line(2, "B", 1);
        added(snap(2, "B", 1), 0, false);
        replaced(snap(1, "A", 1), snap(2, "B", 1), false, 2);

        assertThat(admin()).containsExactly("2: REPLACED A");
        assertThat(customer()).containsExactly("2: REPLACED A");
    }

    @Test
    void sealedPrize_isNeverToldToTheCustomer() {
        log.add(change(Kind.REMOVED, 0, false).before(snap(9, "Prize", 1)).customerHidden(true).build());

        assertThat(admin()).containsExactly("-: REMOVED Prize");
        assertThat(customer()).isEmpty();
    }

    @Test
    void prizeSwappedByTheCustomer_isShownToBoth() {
        log.add(change(Kind.PRIZE_SWAPPED, 0, false).before(snap(9, "Prize", 1)).build());

        assertThat(admin()).containsExactly("-: PRIZE_SWAPPED Prize");
        assertThat(customer()).containsExactly("-: PRIZE_SWAPPED Prize");
    }

    @Test
    void removalFromBeforeTheJournal_isForTheAdminOnly_andHidesTheFirstTotal() {
        log.add(OrderItemChange.builder().orderId(new byte[16]).kind(Kind.REMOVED).cause(Cause.of("Максим"))
                .before(new ItemSnapshot(7L, null, null, null, null, null, null, null)).createdAt(T0).build());

        assertThat(admin()).containsExactly("-: REMOVED null");
        assertThat(customer()).isEmpty();
        assertThat(OrderItemHistory.forAdmin(order, log).initialTotalMinor()).isNull();
    }

    @Test
    void theOldVersionDeletedALineSilently_itsPastStays() {
        replaced(snap(1, "A", 1), snap(2, "B", 1), true, 0);

        assertThat(admin()).containsExactly("-: REPLACED A");
        assertThat(customer()).isEmpty();
    }

    @Test
    void firstTotal_onlyWhenTheLinesExplainTheWay() {
        line(1, "A", 1);
        set(order, "totalMinor", 700);
        log.add(change(Kind.QUANTITY, 0, false).before(snap(1, "A", 3)).after(snap(1, "A", 2))
                .totalBeforeMinor(1000L).totalAfterMinor(900L).build());
        log.add(change(Kind.QUANTITY, 60, false).before(snap(1, "A", 2)).after(snap(1, "A", 1))
                .totalBeforeMinor(900L).totalAfterMinor(700L).build());
        assertThat(OrderItemHistory.forCustomer(order, log).initialTotalMinor()).isEqualTo(1000);

        set(order, "totalMinor", 650); // a discount came on top
        assertThat(OrderItemHistory.forCustomer(order, log).initialTotalMinor()).isNull();
    }

    @Test
    void justAdded_onlyLinesOfTheLastMinutes() {
        line(5, "N", 1);
        line(6, "M", 1);
        added(snap(5, "N", 1), 0, false);
        added(snap(6, "M", 1), 30, false);

        assertThat(OrderItemHistory.justAdded(order, log, T0.plusSeconds(31 * 60))).containsExactly(6L);
    }

    // ---- fixtures

    private List<String> admin() {
        return text(OrderItemHistory.forAdmin(order, log));
    }

    private List<String> customer() {
        return text(OrderItemHistory.forCustomer(order, log));
    }

    private static List<String> text(View v) {
        List<String> out = new ArrayList<>();
        for (Group g : v.groups()) {
            out.add((g.itemId() == null ? "-" : g.itemId()) + ": " + String.join(", ", g.entries().stream()
                    .map(OrderItemHistoryTest::text).toList()));
        }
        return out;
    }

    private static String text(Entry e) {
        return e.kind() + " " + e.item().getTitle() + (e.kind() == Kind.QUANTITY ? " " + e.from() + "→" + e.to() : "");
    }

    private void replaced(ItemSnapshot a, ItemSnapshot b, boolean newLine, int minute) {
        log.add(change(Kind.REPLACED, minute, false).before(a).after(b).newLine(newLine).build());
    }

    private void removed(ItemSnapshot a, int minute, boolean told) {
        log.add(change(Kind.REMOVED, minute, told).before(a).build());
    }

    private void added(ItemSnapshot a, int minute, boolean told) {
        log.add(change(Kind.ADDED, minute, told).after(a).newLine(true).build());
    }

    private void quantity(long id, String title, int from, int to, int minute) {
        log.add(change(Kind.QUANTITY, minute, false).before(snap(id, title, from)).after(snap(id, title, to)).build());
    }

    private static OrderItemChange.OrderItemChangeBuilder change(Kind kind, int minute, boolean told) {
        return OrderItemChange.builder().orderId(new byte[16]).kind(kind).cause(new Cause("Максим", null, told))
                .totalBeforeMinor(100L).totalAfterMinor(100L).createdAt(T0.plusSeconds(minute * 60L));
    }

    private static ItemSnapshot snap(long id, String title, int qty) {
        return new ItemSnapshot(id, product(title), null, title, null, 100L, false, qty);
    }

    private static byte[] product(String title) {
        byte[] id = new byte[16];
        id[0] = (byte) title.charAt(0);
        return id;
    }

    private void line(long id, String title, int qty) {
        OrderItem i = OrderItem.sold(order, product(title), title, 100, qty);
        set(i, "id", id);
        order.addLine(i);
    }

    private static Order order() {
        return new Order();
    }

    private static void set(Object target, String field, Object value) {
        OrderFixtures.set(target, field, value);
    }
}
