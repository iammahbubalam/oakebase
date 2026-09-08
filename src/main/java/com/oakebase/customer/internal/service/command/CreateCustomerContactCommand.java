package com.oakebase.customer.internal.service.command;

public record CreateCustomerContactCommand(
        String name,
        String designation,
        String phone,
        String email,
        boolean primary) {
}
