package com.maxsolch.shop.procurement.domain.reading;

import com.maxsolch.shop.procurement.domain.evidence.OcrPage;
import com.maxsolch.shop.procurement.domain.evidence.Reading;
import com.maxsolch.shop.procurement.domain.evidence.Reading.Block;
import com.maxsolch.shop.procurement.domain.evidence.Reading.Box;
import com.maxsolch.shop.procurement.domain.evidence.Reading.ReadPage;
import com.maxsolch.shop.procurement.domain.evidence.ReviewInput.Overlap;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.CloserLook;
import com.maxsolch.shop.procurement.domain.reading.PageStrips.Strip;
import com.maxsolch.shop.procurement.domain.reading.ReadingRound.End;
import com.maxsolch.shop.procurement.domain.reading.ReadingRound.Kind;
import com.maxsolch.shop.procurement.domain.reading.ReadingRound.Pass;
import com.maxsolch.shop.procurement.domain.reading.ReadingRound.State;
import com.maxsolch.shop.procurement.domain.reading.SupplyPages.Picture;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;

class ReadingRoundTest {

    private static final Instant T0 = Instant.parse("2027-01-10T10:00:00Z");

    private static SupplyPages phone(int n) {
        return SupplyPages.of(LongStream.rangeClosed(1, n).mapToObj(i -> new Picture(i, "s" + i, null, 1170, 2532, 0)).toList());
    }

    private static Block item(String title, int top) {
        return new Block(Reading.Kind.ITEM, title, new Box(0, top, 1000, top + 100), title, null, null, null, null, "1", null, "10", null, null, null,
                null, null, false, false);
    }

    private static Reading read(Pass p, Block... blocks) {
        return new Reading(p.strips().stream().map(s -> new ReadPage(s.pageId(), blocks.length, List.of(blocks), List.of())).toList());
    }

    private static Pass first(ReadingRound r, Kind k) {
        return r.open().stream().filter(p -> p.kind() == k).findFirst().orElseThrow();
    }

    private static ReadingRound bothRead(ReadingRound r) {
        r = r.answered(first(r, Kind.A), read(first(r, Kind.A), item("X1", 100)));
        return r.answered(first(r, Kind.B), read(first(r, Kind.B), item("X7", 100)));
    }

    @Test
    void aPhoneScreenshotIsShownWholeALongOneInStripsThatShareAFifth() {
        assertThat(PageStrips.of(phone(1))).containsExactly(new Strip("p1", 1, 0, 0, 10_000));

        SupplyPages tall = SupplyPages.of(List.of(new Picture(5, "long", null, 1000, 5200, 0)));
        assertThat(PageStrips.of(tall)).extracting(Strip::pageId).containsExactly("p5s1", "p5s2", "p5s3");
        assertThat(PageStrips.of(tall).getFirst().top()).isZero();
        assertThat(PageStrips.of(tall).getLast().bottom()).isEqualTo(10_000);
        assertThat(PageStrips.overlaps(tall)).hasSize(2).allSatisfy(o -> {
            assertThat(o.from()).isBetween(780, 801);
            assertThat(o.to()).isBetween(199, 220);
        });
        assertThat(PageStrips.overlaps(tall).getFirst()).extracting(Overlap::above, Overlap::below).containsExactly("p5s1", "p5s2");
        // lying on its side: turned upright first
        assertThat(PageStrips.of(SupplyPages.of(List.of(new Picture(6, "side", null, 5200, 1000, 1))))).hasSize(3);
    }

    @Test
    void moreThanTenPicturesAreSeveralTasksOfEachReader() {
        ReadingRound r = ReadingRound.start(3, phone(12), T0);
        assertThat(r.passes()).extracting(p -> p.key(48, 7, 3)).containsExactly("s48-d7-r3-a-1", "s48-d7-r3-a-2", "s48-d7-r3-b-1", "s48-d7-r3-b-2");
        assertThat(r.passes().get(1).strips()).extracting(Strip::pageId).containsExactly("p11", "p12");
    }

    @Test
    void aFailedLookIsTriedOnceMoreUnderAnotherKeyAndThenLeftToAPerson() {
        ReadingRound r = ReadingRound.start(1, phone(1), T0);
        r = r.failed(first(r, Kind.A), "MODEL_FAILED", true);
        assertThat(first(r, Kind.A).key(48, 7, 1)).isEqualTo("s48-d7-r1-a-1x2");
        r = r.failed(first(r, Kind.A), "MODEL_FAILED", true);
        r = r.answered(first(r, Kind.B), read(first(r, Kind.B), item("X1", 100)));
        assertThat(r.readersDone()).isTrue();
        r = r.look(List.of()).finishIfDone();
        assertThat(r.end()).isEqualTo(End.PARTLY);
        assertThat(r.pages().getFirst().a()).isNull();
        assertThat(r.pages().getFirst().b()).isNotNull();
    }

    @Test
    void aStoppedOneIsNotTriedAgain() {
        ReadingRound r = ReadingRound.start(1, phone(1), T0);
        r = r.failed(first(r, Kind.A), "CANCELED", false);
        assertThat(r.passes().getFirst().state()).isEqualTo(State.FAILED);
    }

    @Test
    void theCloserLookTakesTheRowAndNotItsNeighbour() {
        ReadingRound r = bothRead(ReadingRound.start(1, phone(1), T0)).look(List.of(new CloserLook("p1", "p1-a0", true, new Box(0, 500, 1000, 600))));
        Pass t = first(r, Kind.T);
        assertThat(t.strips()).containsExactly(new Strip("p1t1", 1, 0, 4_600, 6_400));
        assertThat(t.row().at()).isBetween(490, 510);
        assertThat(r.finishIfDone().ended()).isFalse();

        r = r.answered(t, read(t, item("neighbour", 0), item("X1", 450), item("below", 900))).finishIfDone();
        assertThat(r.closer().get("p1-a0").title()).isEqualTo("X1");
        assertThat(r.end()).isEqualTo(End.FULL);
    }

    @Test
    void atMostEightCloserLooks() {
        List<CloserLook> many = java.util.stream.IntStream.range(0, 20).mapToObj(i -> new CloserLook("p1", "p1-a" + i, true, new Box(0, i * 40, 1000, i * 40 + 40))).toList();
        assertThat(bothRead(ReadingRound.start(1, phone(1), T0)).look(many).open()).hasSize(8);
    }

    @Test
    void theDeadlineKeepsWhatWasRead() {
        ReadingRound r = ReadingRound.start(1, phone(1), T0);
        r = r.answered(first(r, Kind.A), read(first(r, Kind.A), item("X1", 100)));
        assertThat(r.late(T0.plusSeconds(12 * 60))).isFalse();
        assertThat(r.late(T0.plusSeconds(12 * 60 + 1))).isTrue();
        r = r.giveUp(End.PARTLY, "DEADLINE");
        assertThat(r.open()).isEmpty();
        assertThat(r.pages().getFirst().a().blocks()).hasSize(1);
        assertThat(r.late(T0.plusSeconds(9999))).isFalse();
    }

    @Test
    void theTimeInTheQueueIsNotTheTimeOfTheReading() {
        ReadingRound r = ReadingRound.start(1, phone(1), T0).queued(T0.plusSeconds(600));
        assertThat(r.late(T0.plusSeconds(600 + 12 * 60))).isFalse();
        assertThat(r.late(T0.plusSeconds(600 + 12 * 60 + 1))).isTrue();
        assertThat(r.queued(T0.plusSeconds(630))).isSameAs(r);
        assertThat(r.queued(T0.plusSeconds(3590)).late(T0.plusSeconds(3601))).isTrue();
    }

    @Test
    void theRecognizerSeesEachPageOnce() {
        ReadingRound r = ReadingRound.start(1, phone(2), T0).recognized(new OcrPage("p1", List.of()));
        assertThat(r.toRecognize()).extracting(Strip::pageId).containsExactly("p2");
    }

    @Test
    void aRepeatedReadingWaitsAndTheReviewStandsOnTheOldOne() {
        ReadingRound one = ReadingRound.start(1, phone(1), T0);
        ReadingRound two = ReadingRound.start(2, phone(1), T0);
        Readings r = Readings.NONE.with(one).with(two);
        assertThat(r.current().rev()).isEqualTo(1);
        assertThat(r.latest().rev()).isEqualTo(2);
        assertThat(r.accepted().current().rev()).isEqualTo(2);
        assertThat(r.refused().latest().rev()).isEqualTo(1);
    }
}
