package com.oakebase.inventory;

import com.oakebase.inventory.api.type.StockTransferStatus;
import com.oakebase.inventory.internal.domain.StockBalance;
import com.oakebase.inventory.internal.domain.StockTransfer;
import com.oakebase.inventory.internal.domain.StockTransfer.DispatchEntry;
import com.oakebase.inventory.internal.domain.StockTransfer.LineSpec;
import com.oakebase.inventory.internal.domain.StockTransfer.ReceiveEntry;
import com.oakebase.inventory.internal.domain.StockTransfer.Side;
import com.oakebase.inventory.internal.domain.StockTransferLine;
import com.oakebase.platform.api.error.DomainException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The transfer document's state machine with no database (core plan 23): what each state allows, that
 * dispatched is never above requested and received never above dispatched, that every dispatched line is
 * accounted for at receiving, that business time runs forward, and that each step names who did it. The
 * service posts the ledger movements; none of that is here.
 */
@DisplayName("stock transfer document")
class StockTransferRulesTest {

    private static final UUID ORG = UUID.randomUUID();
    private static final UUID FROM = UUID.randomUUID();
    private static final UUID TO = UUID.randomUUID();
    private static final UUID MILK = UUID.randomUUID();
    private static final UUID GHEE = UUID.randomUUID();
    private static final UUID BATCH_A = UUID.randomUUID();
    private static final UUID BATCH_B = UUID.randomUUID();
    private static final UUID SENDER = UUID.randomUUID();
    private static final UUID RECEIVER = UUID.randomUUID();
    private static final Instant ASKED = Instant.parse("2026-10-01T08:00:00Z");
    private static final Instant SENT = Instant.parse("2026-10-01T10:00:00Z");
    private static final Instant ARRIVED = Instant.parse("2026-10-01T12:00:00Z");

    private static StockTransfer request(LineSpec... lines) {
        return StockTransfer.open(ORG, "TRF-000001", FROM, TO, Side.TO, ASKED, null, List.of(lines));
    }

    private static LineSpec line(UUID product, String quantity) {
        return new LineSpec(product, null, new BigDecimal(quantity));
    }

    private static List<StockTransferLine> sendAll(StockTransfer transfer) {
        return transfer.dispatch(transfer.getLines().stream()
                .map(l -> new DispatchEntry(l.getLineNo(), null, l.getRequestedQuantity())).toList(),
                SENT, (product, named) -> named == null ? StockBalance.NIL_BATCH : named, SENDER);
    }

    @Nested
    @DisplayName("asking")
    class Asking {

        @Test
        @DisplayName("a request starts REQUESTED with numbered lines, nothing dispatched or received")
        void startsRequested() {
            StockTransfer transfer = request(line(MILK, "40"), line(GHEE, "5"));

            assertThat(transfer.getStatus()).isEqualTo(StockTransferStatus.REQUESTED);
            assertThat(transfer.getLines()).extracting(StockTransferLine::getLineNo).containsExactly((short) 1, (short) 2);
            assertThat(transfer.getLines()).allSatisfy(l -> {
                assertThat(l.getDispatchedQuantity()).isNull();
                assertThat(l.getReceivedQuantity()).isNull();
                assertThat(l.getBatchId()).isEqualTo(StockBalance.NIL_BATCH);
            });
            assertThat(transfer.getDispatchedBy()).isNull();
            assertThat(transfer.getReceivedBy()).isNull();
        }

        @Test
        @DisplayName("no lines, a non-positive quantity, or the same place at both ends is refused")
        void refusesNonsense() {
            assertThatThrownBy(() -> StockTransfer.open(ORG, "TRF-1", FROM, TO, Side.TO, ASKED, null, List.of()))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> request(line(MILK, "0"))).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> StockTransfer.open(ORG, "TRF-1", FROM, FROM, Side.TO, ASKED, null,
                    List.of(line(MILK, "1"))))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode().code())
                    .isEqualTo("INVENTORY.SAME_LOCATION_TRANSFER");
        }

        @Test
        @DisplayName("a request can be refused by the sender or withdrawn by the asker, once, and only while it is a request")
        void rejectAndCancel() {
            StockTransfer refused = request(line(MILK, "1"));
            refused.reject();
            assertThat(refused.getStatus()).isEqualTo(StockTransferStatus.REJECTED);
            assertThatThrownBy(refused::reject).isInstanceOf(DomainException.class);
            assertThatThrownBy(refused::cancel).isInstanceOf(DomainException.class);

            StockTransfer withdrawn = request(line(MILK, "1"));
            withdrawn.cancel();
            assertThat(withdrawn.getStatus()).isEqualTo(StockTransferStatus.CANCELLED);

            StockTransfer onTheRoad = request(line(MILK, "1"));
            sendAll(onTheRoad);
            assertThatThrownBy(onTheRoad::reject).as("once it is on the road it is no longer a request")
                    .isInstanceOf(DomainException.class);
            assertThatThrownBy(onTheRoad::cancel).isInstanceOf(DomainException.class);
        }
    }

    @Nested
    @DisplayName("sending")
    class Sending {

        @Test
        @DisplayName("dispatching moves it to DISPATCHED, records when and by whom, and returns the lines that carry stock")
        void dispatches() {
            StockTransfer transfer = request(line(MILK, "40"), line(GHEE, "5"));

            List<StockTransferLine> carrying = transfer.dispatch(
                    List.of(new DispatchEntry(1, null, new BigDecimal("30"))), SENT,
                    (product, named) -> StockBalance.NIL_BATCH, SENDER);

            assertThat(transfer.getStatus()).isEqualTo(StockTransferStatus.DISPATCHED);
            assertThat(transfer.getDispatchedAt()).isEqualTo(SENT);
            assertThat(transfer.getDispatchedBy()).isEqualTo(SENDER);
            assertThat(carrying).extracting(StockTransferLine::getLineNo).as("only the line that was sent").containsExactly((short) 1);
            assertThat(transfer.getLines().get(0).getDispatchedQuantity()).isEqualByComparingTo("30");
            assertThat(transfer.getLines().get(1).getDispatchedQuantity()).as("a line with no entry sends nothing")
                    .isEqualByComparingTo("0");
        }

        @Test
        @DisplayName("more than was asked for on a line is refused, summed across the entries for that line")
        void neverAboveRequested() {
            StockTransfer transfer = request(line(MILK, "40"));

            assertThatThrownBy(() -> transfer.dispatch(List.of(
                    new DispatchEntry(1, BATCH_A, new BigDecimal("30")),
                    new DispatchEntry(1, BATCH_B, new BigDecimal("11"))), SENT, (p, n) -> n, SENDER))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode().code())
                    .isEqualTo("INVENTORY.TRANSFER_OVER_DISPATCH");
            assertThat(transfer.getStatus()).as("nothing was applied").isEqualTo(StockTransferStatus.REQUESTED);
        }

        @Test
        @DisplayName("one requested line may leave from two batches: the extra batch becomes a new numbered line")
        void splitsAcrossBatches() {
            StockTransfer transfer = request(line(GHEE, "10"));

            List<StockTransferLine> carrying = transfer.dispatch(List.of(
                    new DispatchEntry(1, BATCH_A, new BigDecimal("6")),
                    new DispatchEntry(1, BATCH_B, new BigDecimal("4"))), SENT, (p, n) -> n, SENDER);

            assertThat(carrying).hasSize(2);
            assertThat(transfer.getLines()).extracting(StockTransferLine::getLineNo).containsExactly((short) 1, (short) 2);
            assertThat(transfer.getLines()).extracting(StockTransferLine::getBatchId).containsExactly(BATCH_A, BATCH_B);
            assertThat(transfer.getLines()).extracting(l -> l.getDispatchedQuantity().intValue()).containsExactly(6, 4);
        }

        @Test
        @DisplayName("an entry for a line that does not exist, or a dispatch of nothing, is refused")
        void refusesUnknownLines() {
            StockTransfer transfer = request(line(MILK, "40"));

            assertThatThrownBy(() -> transfer.dispatch(List.of(new DispatchEntry(9, null, BigDecimal.ONE)), SENT,
                    (p, n) -> StockBalance.NIL_BATCH, SENDER))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode().code())
                    .isEqualTo("INVENTORY.TRANSFER_LINE_NOT_FOUND");
            assertThatThrownBy(() -> transfer.dispatch(List.of(), SENT, (p, n) -> StockBalance.NIL_BATCH, SENDER))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("it cannot be sent twice, nor before it was asked for")
        void onceAndInOrder() {
            StockTransfer transfer = request(line(MILK, "40"));
            assertThatThrownBy(() -> transfer.dispatch(
                    List.of(new DispatchEntry(1, null, BigDecimal.ONE)), ASKED.minusSeconds(1),
                    (p, n) -> StockBalance.NIL_BATCH, SENDER))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode().code())
                    .isEqualTo("INVENTORY.TRANSFER_DATE_ORDER");

            sendAll(transfer);
            assertThatThrownBy(() -> sendAll(transfer)).isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode().code())
                    .isEqualTo("INVENTORY.TRANSFER_NOT_REQUESTED");
        }
    }

    @Nested
    @DisplayName("arriving")
    class Arriving {

        @Test
        @DisplayName("receiving with no entries takes everything in full, and records when and by whom")
        void receivesInFull() {
            StockTransfer transfer = request(line(MILK, "40"));
            sendAll(transfer);

            List<StockTransferLine> carried = transfer.receive(null, ARRIVED, RECEIVER);

            assertThat(transfer.getStatus()).isEqualTo(StockTransferStatus.RECEIVED);
            assertThat(transfer.getReceivedAt()).isEqualTo(ARRIVED);
            assertThat(transfer.getReceivedBy()).isEqualTo(RECEIVER);
            assertThat(carried.getFirst().getReceivedQuantity()).isEqualByComparingTo("40");
            assertThat(carried.getFirst().getShortageQuantity()).isEqualByComparingTo("0");
        }

        @Test
        @DisplayName("counting short leaves a shortage on the line for the service to write off")
        void shortage() {
            StockTransfer transfer = request(line(MILK, "40"));
            sendAll(transfer);

            transfer.receive(List.of(new ReceiveEntry(1, new BigDecimal("38"))), ARRIVED, RECEIVER);

            assertThat(transfer.getLines().getFirst().getShortageQuantity()).isEqualByComparingTo("2");
        }

        @Test
        @DisplayName("more than was sent is refused; so is a receipt that skips a dispatched line or lists one twice")
        void countMustMatchWhatWasSent() {
            StockTransfer transfer = request(line(MILK, "40"), line(GHEE, "5"));
            sendAll(transfer);

            assertThatThrownBy(() -> transfer.receive(List.of(
                    new ReceiveEntry(1, new BigDecimal("41")), new ReceiveEntry(2, new BigDecimal("5"))), ARRIVED, RECEIVER))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode().code())
                    .isEqualTo("INVENTORY.TRANSFER_OVER_RECEIPT");
            assertThatThrownBy(() -> transfer.receive(List.of(new ReceiveEntry(1, new BigDecimal("40"))), ARRIVED, RECEIVER))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode().code())
                    .isEqualTo("INVENTORY.TRANSFER_RECEIPT_MISMATCH");
            assertThatThrownBy(() -> transfer.receive(List.of(
                    new ReceiveEntry(1, BigDecimal.ONE), new ReceiveEntry(1, BigDecimal.ONE),
                    new ReceiveEntry(2, BigDecimal.ONE)), ARRIVED, RECEIVER))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode().code())
                    .isEqualTo("INVENTORY.TRANSFER_RECEIPT_MISMATCH");
            assertThat(transfer.getStatus()).as("every refusal left it on the road").isEqualTo(StockTransferStatus.DISPATCHED);
        }

        @Test
        @DisplayName("a line that sent nothing is not expected back; arrival cannot precede dispatch; it arrives only once")
        void orderAndOnce() {
            StockTransfer transfer = request(line(MILK, "40"), line(GHEE, "5"));
            transfer.dispatch(List.of(new DispatchEntry(1, null, new BigDecimal("40"))), SENT,
                    (p, n) -> StockBalance.NIL_BATCH, SENDER);

            assertThatThrownBy(() -> transfer.receive(null, SENT.minusSeconds(1), RECEIVER))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode().code())
                    .isEqualTo("INVENTORY.TRANSFER_DATE_ORDER");

            List<StockTransferLine> carried = transfer.receive(
                    List.of(new ReceiveEntry(1, new BigDecimal("40"))), ARRIVED, RECEIVER);
            assertThat(carried).hasSize(1);
            assertThatThrownBy(() -> transfer.receive(null, ARRIVED, RECEIVER))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode().code())
                    .isEqualTo("INVENTORY.TRANSFER_NOT_DISPATCHED");
        }

        @Test
        @DisplayName("an instant transfer — asked, sent and received at the same moment — is allowed")
        void instantIsAllowed() {
            StockTransfer transfer = StockTransfer.open(ORG, "TRF-9", FROM, TO, Side.FROM, SENT, null, List.of(line(MILK, "3")));
            transfer.dispatch(List.of(new DispatchEntry(1, null, new BigDecimal("3"))), SENT,
                    (p, n) -> StockBalance.NIL_BATCH, SENDER);
            transfer.receive(null, SENT, SENDER);

            assertThat(transfer.getStatus()).isEqualTo(StockTransferStatus.RECEIVED);
        }
    }
}
