package com.oakebase.accounting.internal.web;

import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.api.type.PostingContext;
import com.oakebase.accounting.api.view.PostingResolutionView;
import com.oakebase.accounting.api.view.PostingRuleView;
import com.oakebase.accounting.internal.service.PostingRuleService;
import com.oakebase.accounting.internal.web.request.CreatePostingRuleRequest;
import com.oakebase.accounting.internal.web.request.UpdatePostingRuleRequest;
import com.oakebase.platform.api.web.CursorPage;
import com.oakebase.platform.api.web.ETag;
import com.oakebase.shared.LifecycleStatus;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.UUID;

/**
 * HTTP for posting rules (core plan 43, X1) - which account an automated posting uses when the situation is not the
 * default one - and for asking where a posting would go. Conventions as in {@code AccountController}.
 */
@RestController
@RequestMapping("/api/v1")
class PostingRuleController {

    private final PostingRuleService service;

    PostingRuleController(PostingRuleService service) {
        this.service = service;
    }

    @GetMapping("/posting-rules")
    CursorPage<PostingRuleView> list(@RequestParam UUID organizationId,
                                     @RequestParam(required = false) AccountRole role,
                                     @RequestParam(required = false) LifecycleStatus status,
                                     @RequestParam(required = false) String cursor,
                                     @RequestParam(defaultValue = "50") int limit) {
        return service.listFor(organizationId, role, status, cursor, limit);
    }

    @GetMapping("/posting-rules/{id}")
    ResponseEntity<PostingRuleView> get(@PathVariable UUID id) {
        return withETag(service.getById(id));
    }

    @PostMapping("/posting-rules")
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<PostingRuleView> create(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreatePostingRuleRequest request) {
        PostingRuleView created = service.create(idempotencyKey, request.toCommand()).body();
        return ResponseEntity
                .created(UriComponentsBuilder.fromPath("/api/v1/posting-rules/{id}").buildAndExpand(created.id()).toUri())
                .eTag(ETag.of(created.version()))
                .body(created);
    }

    @PutMapping("/posting-rules/{id}")
    ResponseEntity<PostingRuleView> changeAccount(
            @PathVariable UUID id,
            @Parameter(required = true) @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody UpdatePostingRuleRequest request) {
        return withETag(service.changeAccount(id, ETag.require(ifMatch), request.accountId()));
    }

    @PostMapping("/posting-rules/{id}/archive")
    ResponseEntity<PostingRuleView> archive(@PathVariable UUID id) {
        return withETag(service.archive(id));
    }

    @PostMapping("/posting-rules/{id}/activate")
    ResponseEntity<PostingRuleView> activate(@PathVariable UUID id) {
        return withETag(service.activate(id));
    }

    /** Where would a posting for this role, in this situation, go - and which rule (if any) says so. */
    @GetMapping("/posting/resolve")
    PostingResolutionView resolve(@RequestParam UUID organizationId, @RequestParam AccountRole role,
                                  @RequestParam(required = false) UUID locationId,
                                  @RequestParam(required = false) UUID orgUnitId,
                                  @RequestParam(required = false) UUID productCategoryId,
                                  @RequestParam(required = false) String paymentMethod,
                                  @RequestParam(required = false) String reasonCode) {
        return service.resolve(organizationId, role,
                new PostingContext(locationId, orgUnitId, productCategoryId, paymentMethod, reasonCode));
    }

    private static ResponseEntity<PostingRuleView> withETag(PostingRuleView view) {
        return ResponseEntity.ok().eTag(ETag.of(view.version())).body(view);
    }
}
