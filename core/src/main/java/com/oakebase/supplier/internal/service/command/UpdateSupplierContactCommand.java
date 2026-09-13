package com.oakebase.supplier.internal.service.command;

public record UpdateSupplierContactCommand(
        String name,
        String designation,
        String phone,
        String email,
        boolean primary) {
}
