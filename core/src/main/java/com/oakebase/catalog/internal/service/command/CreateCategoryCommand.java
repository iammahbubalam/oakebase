package com.oakebase.catalog.internal.service.command;

import com.oakebase.shared.Code;

import java.util.UUID;

public record CreateCategoryCommand(UUID organizationId, Code code, String name, String description) {
}
