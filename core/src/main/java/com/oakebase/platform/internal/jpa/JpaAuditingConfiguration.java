package com.oakebase.platform.internal.jpa;

import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

/**
 * Switches on Spring Data's entity auditing for the application (core plan 33): {@code AuditableEntity} carries
 * the listener and the {@code @CreatedBy} / {@code @LastModifiedBy} markers; {@link ActorAuditorAware} answers who. The
 * timestamps stay Hibernate's own ({@code @CreationTimestamp} / {@code @UpdateTimestamp}).
 */
@Configuration
@EnableJpaAuditing(auditorAwareRef = "actorAuditorAware")
class JpaAuditingConfiguration {
}
