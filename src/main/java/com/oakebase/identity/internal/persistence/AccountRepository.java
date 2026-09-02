package com.oakebase.identity.internal.persistence;

import com.oakebase.identity.internal.domain.Account;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

/** Module-private. No other module reaches accounts; they ask {@code AuthorizationService}. */
public interface AccountRepository extends JpaRepository<Account, UUID> {

    Optional<Account> findByUsername(String username);

    boolean existsByUsername(String username);
}
