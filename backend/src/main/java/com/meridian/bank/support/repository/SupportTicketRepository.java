package com.meridian.bank.support.repository;

import com.meridian.bank.support.entity.SupportTicket;
import com.meridian.bank.support.entity.TicketStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.Optional;

public interface SupportTicketRepository extends JpaRepository<SupportTicket, Long> {

    @EntityGraph(attributePaths = {"customer", "assignedEmployee"})
    Page<SupportTicket> findByCustomerIdOrderByCreatedAtDesc(Long customerId, Pageable pageable);

    @EntityGraph(attributePaths = {"customer", "assignedEmployee"})
    Page<SupportTicket> findByStatusOrderByCreatedAtAsc(TicketStatus status, Pageable pageable);

    @EntityGraph(attributePaths = {"customer", "assignedEmployee"})
    Page<SupportTicket> findAllByOrderByCreatedAtDesc(Pageable pageable);

    @EntityGraph(attributePaths = {"customer", "assignedEmployee"})
    Optional<SupportTicket> findByPublicId(String publicId);

    long countByStatusIn(Collection<TicketStatus> statuses);
}
