package io.github.vitoralemaorb.bancoorion.transaction;

import java.time.LocalDate;

public class InvalidPeriodException extends RuntimeException {
    public InvalidPeriodException(LocalDate fromDate, LocalDate toDate) {
        super("A data inicial (" + fromDate + ") não pode ser posterior à data final ("  + toDate + ")");
    }
}
