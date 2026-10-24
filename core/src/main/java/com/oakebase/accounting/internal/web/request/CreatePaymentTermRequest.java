package com.oakebase.accounting.internal.web.request;

import com.oakebase.accounting.internal.domain.PaymentTerm;
import com.oakebase.accounting.internal.service.command.CreatePaymentTermCommand;
import com.oakebase.shared.Code;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

/**
 * A payment term: how a document falls due. {@code lines} are the instalments - a percent of the total and the days after the
 * document's date - in due order; the percents add up to exactly 100 and the days strictly increase.
 */
public record CreatePaymentTermRequest(
        @NotNull UUID organizationId,
        @NotNull @Size(min = 1, max = Code.MAX_LENGTH) String code,
        @NotNull @Size(min = 1, max = 100) String name,
        @NotEmpty @Size(max = PaymentTerm.MAX_LINES) List<@Valid PaymentTermLineRequest> lines) {

    public CreatePaymentTermCommand toCommand() {
        return new CreatePaymentTermCommand(organizationId, new Code(code), name,
                lines.stream().map(line -> new PaymentTerm.TermLine(line.percent(), line.days())).toList());
    }
}
