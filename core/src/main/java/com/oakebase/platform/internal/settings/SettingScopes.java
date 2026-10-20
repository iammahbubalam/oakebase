package com.oakebase.platform.internal.settings;

import com.oakebase.platform.api.security.ScopeHierarchy;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.platform.api.security.ScopeType;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Which organization a place belongs to, and what contains it (core plan 42), answered through the
 * {@link ScopeHierarchy} contracts so {@code platform} never learns what a location is.
 *
 * <p>A setting row always names its organization. This is where that name is <em>verified</em>: a place that does not
 * exist, or exists in another organization, resolves to nothing - and the caller answers 404, never "forbidden", so an
 * id from another organization cannot be told apart from one that was never issued (rule 16).
 */
@Component
public class SettingScopes {

    private final Map<ScopeType, ScopeHierarchy> hierarchies = new EnumMap<>(ScopeType.class);

    SettingScopes(List<ScopeHierarchy> providers) {
        for (ScopeHierarchy provider : providers) {
            for (ScopeType type : provider.handles()) {
                hierarchies.put(type, provider);
            }
        }
    }

    /**
     * A place and everything above it, nearest first, ending with its organization.
     *
     * @param organizationId the organization every place in the chain belongs to
     * @param scopes         the place itself, then its containers
     */
    public record Chain(UUID organizationId, List<ScopeRef> scopes) {

        public ScopeRef place() {
            return scopes.getFirst();
        }

        /** The place directly above, or the place itself at organization level. */
        public ScopeRef container() {
            return scopes.size() > 1 ? scopes.get(1) : scopes.getFirst();
        }
    }

    /**
     * For reading: no existence check. An unknown place resolves to nothing, and the reader falls back to the
     * default - the narrowing direction, like every other unhappy path here.
     */
    public Optional<Chain> chainOf(ScopeRef scope) {
        if (scope == null || !hierarchies.containsKey(scope.type())) {
            return Optional.empty();
        }
        if (scope.type() == ScopeType.ORGANIZATION) {
            return Optional.of(new Chain(scope.id(), List.of(scope)));
        }
        List<ScopeRef> ancestors = hierarchies.get(scope.type()).ancestorsOf(scope);
        Optional<ScopeRef> organization = ancestors.stream()
                .filter(ancestor -> ancestor.type() == ScopeType.ORGANIZATION)
                .reduce((first, last) -> last);
        if (organization.isEmpty()) {
            return Optional.empty();
        }
        List<ScopeRef> chain = new ArrayList<>(ancestors.size() + 1);
        chain.add(scope);
        chain.addAll(ancestors);
        return Optional.of(new Chain(organization.get().id(), chain));
    }

    /**
     * For writing: the place must exist <em>and</em> belong to {@code organizationId}.
     */
    public Optional<Chain> verifiedChain(UUID organizationId, ScopeRef scope) {
        if (scope == null || !hierarchies.containsKey(scope.type()) || !hierarchies.get(scope.type()).exists(scope)) {
            return Optional.empty();
        }
        return chainOf(scope).filter(chain -> chain.organizationId().equals(organizationId));
    }
}
