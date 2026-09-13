package com.oakebase.customer.internal.service.command;

public record UpdateCustomerContactCommand(
        String name,
        String designation,
        String phone,
        String email,
        boolean primary) {
}
