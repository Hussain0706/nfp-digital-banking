package com.meridian.bank.auth.repository;

import com.meridian.bank.auth.entity.CustomerProfile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface CustomerProfileRepository extends JpaRepository<CustomerProfile, Long> {

    Optional<CustomerProfile> findByUserId(Long userId);

    Optional<CustomerProfile> findByPublicId(String publicId);

    List<CustomerProfile> findByUserIdIn(Collection<Long> userIds);

    @Query(
            value = """
                    SELECT p FROM CustomerProfile p
                    JOIN FETCH p.user u
                    WHERE u.deleted = false
                      AND (:query IS NULL OR :query = ''
                           OR LOWER(p.firstName) LIKE LOWER(CONCAT('%', :query, '%'))
                           OR LOWER(p.lastName) LIKE LOWER(CONCAT('%', :query, '%'))
                           OR LOWER(u.email) LIKE LOWER(CONCAT('%', :query, '%')))
                    ORDER BY p.createdAt DESC
                    """,
            countQuery = """
                    SELECT COUNT(p) FROM CustomerProfile p
                    JOIN p.user u
                    WHERE u.deleted = false
                      AND (:query IS NULL OR :query = ''
                           OR LOWER(p.firstName) LIKE LOWER(CONCAT('%', :query, '%'))
                           OR LOWER(p.lastName) LIKE LOWER(CONCAT('%', :query, '%'))
                           OR LOWER(u.email) LIKE LOWER(CONCAT('%', :query, '%')))
                    """
    )
    Page<CustomerProfile> searchCustomers(@Param("query") String query, Pageable pageable);
}
