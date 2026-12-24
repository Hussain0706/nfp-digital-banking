package com.meridian.bank.card.repository;

import com.meridian.bank.card.entity.CardStatus;
import com.meridian.bank.card.entity.VirtualCard;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface VirtualCardRepository extends JpaRepository<VirtualCard, Long> {

    @EntityGraph(attributePaths = {"account"})
    List<VirtualCard> findByUserIdOrderByCreatedAtDesc(Long userId);

    @EntityGraph(attributePaths = {"account"})
    Optional<VirtualCard> findByPublicIdAndUserId(String publicId, Long userId);

    long countByUserIdAndStatusNot(Long userId, CardStatus status);
}
