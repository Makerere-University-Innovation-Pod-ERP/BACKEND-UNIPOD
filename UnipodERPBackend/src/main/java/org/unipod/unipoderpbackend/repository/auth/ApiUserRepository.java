package org.unipod.unipoderpbackend.repository.auth;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.unipod.unipoderpbackend.model.auth.ApiUser;
import org.unipod.unipoderpbackend.model.auth.ApiUserRole;

public interface ApiUserRepository extends JpaRepository<ApiUser, UUID> {
    Optional<ApiUser> findByEmailIgnoreCase(String email);

    List<ApiUser> findAllByRoleInAndEnabledTrue(Collection<ApiUserRole> roles);

    Optional<ApiUser> findByPasswordSetupTokenHash(String passwordSetupTokenHash);

    boolean existsByEmailIgnoreCase(String email);

    long countByRoleAndEnabledTrue(ApiUserRole role);

    @Query("""
            select user from ApiUser user
            where (:role is null or user.role = :role)
              and (:enabled is null or user.enabled = :enabled)
              and (:query = '' or lower(user.email) like concat('%', :query, '%'))
            order by user.createdAt desc, user.id
            """)
    Page<ApiUser> search(
            @Param("role") ApiUserRole role,
            @Param("enabled") Boolean enabled,
            @Param("query") String query,
            Pageable pageable
    );

    /** Enabled submitters with their profile, matched on name, email, student number or organisation. */
    @Query("""
            select user, profile from ApiUser user
            left join UserProfile profile on profile.userId = user.id
            where user.role = org.unipod.unipoderpbackend.model.auth.ApiUserRole.SUBMITTER
              and user.enabled = true
              and (:query = ''
                   or lower(user.email) like concat('%', :query, '%')
                   or lower(coalesce(user.fullName, '')) like concat('%', :query, '%')
                   or lower(coalesce(profile.fullName, '')) like concat('%', :query, '%')
                   or lower(coalesce(profile.studentNumber, '')) like concat('%', :query, '%')
                   or lower(coalesce(profile.organisationName, '')) like concat('%', :query, '%'))
            order by coalesce(user.fullName, profile.fullName, user.email), user.id
            """)
    List<Object[]> searchSubmitters(@Param("query") String query, Pageable pageable);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update ApiUser user
            set user.passwordHash = :passwordHash,
                user.mustChangePassword = false,
                user.passwordSetupTokenHash = null,
                user.passwordSetupExpiresAt = null,
                user.updatedAt = :now,
                user.version = user.version + 1
            where user.passwordSetupTokenHash = :tokenHash
              and user.passwordSetupExpiresAt > :now
              and user.enabled = true
              and user.version = :expectedVersion
            """)
    int consumePasswordSetupToken(
            @Param("tokenHash") String tokenHash,
            @Param("passwordHash") String passwordHash,
            @Param("now") Instant now,
            @Param("expectedVersion") long expectedVersion
    );
}
