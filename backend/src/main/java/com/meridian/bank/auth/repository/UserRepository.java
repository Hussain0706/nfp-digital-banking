package com.meridian.bank.auth.repository;

import com.meridian.bank.auth.entity.User;
import com.meridian.bank.auth.entity.UserStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long>, JpaSpecificationExecutor<User> {

    @EntityGraph(attributePaths = "roles")
    Optional<User> findByEmailIgnoreCaseAndDeletedFalse(String email);

    @EntityGraph(attributePaths = "roles")
    Optional<User> findByPublicIdAndDeletedFalse(String publicId);

    boolean existsByEmailIgnoreCase(String email);

    long countByDeletedFalse();

    long countByStatusAndDeletedFalse(UserStatus status);

    @Override
    @EntityGraph(attributePaths = "roles")
    Page<User> findAll(Specification<User> spec, Pageable pageable);
}
