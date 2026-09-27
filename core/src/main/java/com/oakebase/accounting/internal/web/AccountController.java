package com.oakebase.accounting.internal.web;

import com.oakebase.accounting.api.view.AccountView;
import com.oakebase.accounting.internal.service.AccountService;
import com.oakebase.accounting.internal.service.command.CreateAccountCommand;
import com.oakebase.accounting.internal.service.command.UpdateAccountCommand;
import com.oakebase.accounting.internal.web.request.CreateAccountRequest;
import com.oakebase.accounting.internal.web.request.UpdateAccountRequest;
import com.oakebase.platform.api.web.CursorPage;
import com.oakebase.platform.api.web.ETag;
import com.oakebase.shared.LifecycleStatus;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.UUID;

/** HTTP for the chart of accounts. Conventions as in {@code WarehouseController}. */
@RestController
@RequestMapping("/api/v1/accounts")
class AccountController {

    private final AccountService accounts;

    AccountController(AccountService accounts) {
        this.accounts = accounts;
    }

    @GetMapping
    CursorPage<AccountView> list(@RequestParam UUID organizationId,
                                 @RequestParam(required = false) LifecycleStatus status,
                                 @RequestParam(required = false) String cursor,
                                 @RequestParam(defaultValue = "50") int limit) {
        return accounts.listFor(organizationId, status, cursor, limit);
    }

    @GetMapping("/{id}")
    ResponseEntity<AccountView> get(@PathVariable UUID id) {
        return withETag(accounts.getById(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<AccountView> create(@RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateAccountRequest request) {
        AccountView created = accounts.create(idempotencyKey, new CreateAccountCommand(
                request.organizationId(), request.code(), request.name(), request.accountType(),
                request.normalBalance(), request.parentId(), request.postableOrDefault(),
                request.role())).body();

        return ResponseEntity
                .created(UriComponentsBuilder.fromPath("/api/v1/accounts/{id}")
                        .buildAndExpand(created.id()).toUri())
                .eTag(ETag.of(created.version()))
                .body(created);
    }

    @PutMapping("/{id}")
    ResponseEntity<AccountView> update(
            @PathVariable UUID id,
            @Parameter(required = true) @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody UpdateAccountRequest request) {

        return withETag(accounts.update(id, ETag.require(ifMatch), new UpdateAccountCommand(
                request.name(), request.parentId(), request.postable(), request.role())));
    }

    @PostMapping("/{id}/archive")
    ResponseEntity<AccountView> archive(@PathVariable UUID id) {
        return withETag(accounts.archive(id));
    }

    @PostMapping("/{id}/activate")
    ResponseEntity<AccountView> activate(@PathVariable UUID id) {
        return withETag(accounts.activate(id));
    }

    private static ResponseEntity<AccountView> withETag(AccountView view) {
        return ResponseEntity.ok().eTag(ETag.of(view.version())).body(view);
    }
}
