package com.oakebase.organization.internal.web;

import com.oakebase.organization.api.view.OrganizationView;
import com.oakebase.organization.internal.service.OrganizationService;
import com.oakebase.organization.internal.service.command.CreateOrganizationCommand;
import com.oakebase.organization.internal.service.command.UpdateOrganizationCommand;
import com.oakebase.organization.internal.web.request.CreateOrganizationRequest;
import com.oakebase.organization.internal.web.request.UpdateOrganizationRequest;
import com.oakebase.platform.api.web.ETag;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.List;
import java.util.UUID;

/**
 * HTTP for organizations.
 *
 * <p>Maps request to command, calls the service, maps the result to a response. No business rules,
 * no {@code @Transactional}, no repository — the boundary test enforces all three.
 *
 * <p><strong>Unauthenticated.</strong> Authorization arrives with {@code identity} in plan 02,
 * enforced in the service rather than here, because a controller-level check silently exempts
 * scheduled jobs and event handlers. Do not expose this build to a network.
 */
@RestController
@RequestMapping("/api/v1/organizations")
class OrganizationController {

    private final OrganizationService organizations;

    OrganizationController(OrganizationService organizations) {
        this.organizations = organizations;
    }

    @GetMapping
    List<OrganizationView> list() {
        // Bounded by nature — a deployment has a handful of legal entities, not a stream of them.
        // Ledger endpoints will paginate; this one would be ceremony.
        return organizations.findAll();
    }

    @GetMapping("/{id}")
    ResponseEntity<OrganizationView> get(@PathVariable UUID id) {
        return withETag(organizations.getById(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<OrganizationView> create(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateOrganizationRequest request) {

        OrganizationView created = organizations.create(idempotencyKey, new CreateOrganizationCommand(
                request.code(),
                request.name(),
                request.legalName(),
                request.bin(),
                request.currencyOrDefault(),
                request.fiscalMonthOrDefault(),
                request.timezoneOrDefault())).body();

        return ResponseEntity
                .created(UriComponentsBuilder.fromPath("/api/v1/organizations/{id}")
                        .buildAndExpand(created.id()).toUri())
                .eTag(ETag.of(created.version()))
                .body(created);
    }

    /**
     * {@code If-Match} is required, not optional. Making it optional means the first client that
     * forgets it silently overwrites concurrent edits, and nothing surfaces until two people
     * report losing work.
     */
    @PutMapping("/{id}")
    ResponseEntity<OrganizationView> update(
            @PathVariable UUID id,
            @Parameter(required = true) @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody UpdateOrganizationRequest request) {

        return withETag(organizations.update(id, ETag.require(ifMatch),
                new UpdateOrganizationCommand(
                        request.name(),
                        request.legalName(),
                        request.bin(),
                        request.fiscalMonthOrDefault(),
                        request.timezoneOrDefault())));
    }

    /** A command, not {@code PATCH status} — archiving has rules, it is not a field assignment. */
    @PostMapping("/{id}/archive")
    ResponseEntity<OrganizationView> archive(@PathVariable UUID id) {
        return withETag(organizations.archive(id));
    }

    @PostMapping("/{id}/activate")
    ResponseEntity<OrganizationView> activate(@PathVariable UUID id) {
        return withETag(organizations.activate(id));
    }

    private static ResponseEntity<OrganizationView> withETag(OrganizationView view) {
        return ResponseEntity.ok().eTag(ETag.of(view.version())).body(view);
    }
}
