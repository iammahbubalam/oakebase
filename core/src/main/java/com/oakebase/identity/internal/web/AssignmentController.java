package com.oakebase.identity.internal.web;

import com.oakebase.identity.internal.service.RoleAssignmentService;
import com.oakebase.identity.internal.service.command.AssignRoleCommand;
import com.oakebase.identity.internal.web.request.AssignRoleRequest;
import com.oakebase.identity.internal.web.view.AssignmentView;
import com.oakebase.platform.api.security.ScopeRef;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Granting and withdrawing roles.
 *
 * <p>Behind {@code ROLE_ASSIGN}, and the permission is checked <strong>at the scope being
 * granted</strong> rather than globally: authority over one branch staffs that branch and no other.
 * The escalation rules of plan 02 §8 are enforced in the service, not here — a controller is one
 * entry point among several, and a rule placed here would be absent from every other.
 */
@RestController
@RequestMapping("/api/v1/users/{accountId}/roles")
class AssignmentController {

    private final RoleAssignmentService assignments;

    AssignmentController(RoleAssignmentService assignments) {
        this.assignments = assignments;
    }

    @GetMapping
    List<AssignmentView> list(@PathVariable UUID accountId, @RequestParam UUID organizationId) {
        return assignments.describe(assignments.forAccount(accountId, organizationId)).stream()
                .map(AssignmentView::of).toList();
    }

    @PostMapping
    ResponseEntity<AssignmentView> assign(@RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                          @PathVariable UUID accountId,
                                          @Valid @RequestBody AssignRoleRequest request) {

        // The saved aggregate is returned directly rather than read back: a read-back would go
        // through a USER_READ check at a scope this caller was never asked about, so an assigner
        // without that permission would succeed and then be refused their own result.
        AssignmentView assigned = assignments.assign(idempotencyKey, new AssignRoleCommand(accountId, request.roleId(),
                new ScopeRef(request.scopeType(), request.scopeId())), AssignmentView.class, AssignmentView::of).body();
        return ResponseEntity.status(201).body(assigned);
    }

    @DeleteMapping("/{assignmentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    ResponseEntity<Void> revoke(@PathVariable UUID accountId, @PathVariable UUID assignmentId) {
        assignments.revoke(accountId, assignmentId);
        return ResponseEntity.noContent().build();
    }
}
