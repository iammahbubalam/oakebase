package com.oakebase.accounting.api.view;

import com.oakebase.accounting.api.type.AccountType;
import com.oakebase.accounting.api.type.NormalBalance;
import com.oakebase.shared.Code;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * One account's totals in a trial balance. {@code net} is {@code debitTotal − creditTotal}: it is
 * positive for an account sitting on the debit side and negative for one on the credit side. The
 * sum of {@code net} across every row of a valid ledger is exactly zero.
 */
public record TrialBalanceRow(
        UUID accountId,
        Code accountCode,
        String accountName,
        AccountType accountType,
        NormalBalance normalBalance,
        BigDecimal debitTotal,
        BigDecimal creditTotal,
        BigDecimal net) {
}
