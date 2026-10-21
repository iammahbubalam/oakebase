package com.oakebase.accounting.api.command;

import com.oakebase.accounting.api.type.PartyType;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * One receipt or payment, and the bills it is to settle (core plan 43, X3b): a customer's receipt against several of their
 * invoices, a payment to a supplier against several of their bills - in one call, atomically.
 *
 * <p>Documents are named the way their own module knows them - {@code sourceDocType} and {@code sourceDocId}, as
 * {@link com.oakebase.accounting.api.query.LedgerQuery#entriesForDocument} resolves them - never by journal line:
 * {@code sales} and {@code purchasing} hold an invoice's id, not its lines. The engine finds the party's open items on each
 * document and matches them.
 *
 * @param organizationId the organization whose books these are; a document of another organization is not found
 * @param partyType      whose receivable or payable this is
 * @param partyId        the customer or supplier
 * @param settlement     the receipt or payment (or any document whose money for this party is still unmatched)
 * @param applications   what to settle, in the order given; at least one, at most {@value #MAX_APPLICATIONS}. The same bill may
 *                       be named twice - the amounts add up
 */
public record SettlementCommand(UUID organizationId, PartyType partyType, UUID partyId, DocumentRef settlement,
                                List<Application> applications) {

    /** More than this in one call is a mistake or an abuse; a business that really settles more splits the call. */
    public static final int MAX_APPLICATIONS = 500;

    /** A business document, by its type and id. */
    public record DocumentRef(String sourceDocType, UUID sourceDocId) {
        public DocumentRef {
            Objects.requireNonNull(sourceDocType, "sourceDocType");
            Objects.requireNonNull(sourceDocId, "sourceDocId");
        }
    }

    /** An amount of the settlement's money to apply to one bill. */
    public record Application(DocumentRef bill, BigDecimal amount) {
        public Application {
            Objects.requireNonNull(bill, "bill");
            if (amount == null || amount.signum() <= 0) {
                throw new IllegalArgumentException("amount must be positive");
            }
        }
    }

    public SettlementCommand {
        Objects.requireNonNull(organizationId, "organizationId");
        Objects.requireNonNull(partyType, "partyType");
        Objects.requireNonNull(partyId, "partyId");
        Objects.requireNonNull(settlement, "settlement");
        Objects.requireNonNull(applications, "applications");
        if (applications.isEmpty() || applications.size() > MAX_APPLICATIONS) {
            throw new IllegalArgumentException("a settlement has between 1 and " + MAX_APPLICATIONS + " applications, not "
                    + applications.size());
        }
        applications = List.copyOf(applications);
        for (Application application : applications) {
            if (application.bill().equals(settlement)) {
                throw new IllegalArgumentException("a document cannot settle itself");
            }
        }
    }
}
