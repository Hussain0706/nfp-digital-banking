package com.meridian.bank.support.service;

import com.meridian.bank.admin.entity.AuditOutcome;
import com.meridian.bank.admin.service.AuditService;
import com.meridian.bank.auth.entity.CustomerProfile;
import com.meridian.bank.auth.entity.RoleName;
import com.meridian.bank.auth.entity.User;
import com.meridian.bank.auth.repository.CustomerProfileRepository;
import com.meridian.bank.auth.repository.UserRepository;
import com.meridian.bank.common.exception.BankException;
import com.meridian.bank.common.exception.ErrorCode;
import com.meridian.bank.common.util.MaskingUtil;
import com.meridian.bank.notification.entity.Notification;
import com.meridian.bank.notification.repository.NotificationRepository;
import com.meridian.bank.support.dto.SupportDtos.AddTicketMessageRequest;
import com.meridian.bank.support.dto.SupportDtos.CreateTicketRequest;
import com.meridian.bank.support.dto.SupportDtos.TicketDetailResponse;
import com.meridian.bank.support.dto.SupportDtos.TicketMessageItem;
import com.meridian.bank.support.dto.SupportDtos.TicketSummaryResponse;
import com.meridian.bank.support.dto.SupportDtos.UpdateTicketRequest;
import com.meridian.bank.support.entity.SupportTicket;
import com.meridian.bank.support.entity.SupportTicketMessage;
import com.meridian.bank.support.entity.TicketPriority;
import com.meridian.bank.support.entity.TicketStatus;
import com.meridian.bank.support.repository.SupportTicketMessageRepository;
import com.meridian.bank.support.repository.SupportTicketRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class SupportTicketService {

    private final SupportTicketRepository ticketRepository;
    private final SupportTicketMessageRepository messageRepository;
    private final UserRepository userRepository;
    private final CustomerProfileRepository profileRepository;
    private final NotificationRepository notificationRepository;
    private final AuditService auditService;

    public SupportTicketService(
            SupportTicketRepository ticketRepository,
            SupportTicketMessageRepository messageRepository,
            UserRepository userRepository,
            CustomerProfileRepository profileRepository,
            NotificationRepository notificationRepository,
            AuditService auditService) {
        this.ticketRepository = ticketRepository;
        this.messageRepository = messageRepository;
        this.userRepository = userRepository;
        this.profileRepository = profileRepository;
        this.notificationRepository = notificationRepository;
        this.auditService = auditService;
    }

    @Transactional
    public TicketDetailResponse createTicket(Long customerId, CreateTicketRequest request, String clientIp) {
        User customer = userRepository.findById(customerId)
                .orElseThrow(() -> new BankException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "User not found."));

        TicketPriority priority = request.priority() != null ? request.priority() : TicketPriority.NORMAL;
        SupportTicket ticket = new SupportTicket(
                customer,
                request.subject().trim(),
                request.description().trim(),
                priority
        );
        ticket = ticketRepository.save(ticket);

        auditService.record(
                customerId,
                "SUPPORT_TICKET_CREATED",
                "SUPPORT_TICKET",
                ticket.getPublicId(),
                clientIp,
                AuditOutcome.SUCCESS,
                ticket.getSubject(),
                null
        );

        return toDetailResponse(ticket, List.of());
    }

    @Transactional(readOnly = true)
    public Page<TicketSummaryResponse> listCustomerTickets(Long customerId, int page, int size) {
        PageRequest pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 50));
        Page<SupportTicket> tickets = ticketRepository.findByCustomerIdOrderByCreatedAtDesc(customerId, pageable);
        Map<Long, String> names = loadNames(tickets.getContent());
        return tickets.map(t -> toSummaryResponse(t, names));
    }

    @Transactional(readOnly = true)
    public Page<TicketSummaryResponse> listStaffTickets(TicketStatus status, int page, int size) {
        PageRequest pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 50));
        Page<SupportTicket> tickets = status != null
                ? ticketRepository.findByStatusOrderByCreatedAtAsc(status, pageable)
                : ticketRepository.findAllByOrderByCreatedAtDesc(pageable);
        Map<Long, String> names = loadNames(tickets.getContent());
        return tickets.map(t -> toSummaryResponse(t, names));
    }

    @Transactional(readOnly = true)
    public TicketDetailResponse getTicketDetail(Long callerId, boolean isStaff, String publicId) {
        SupportTicket ticket = ticketRepository.findByPublicId(publicId)
                .orElseThrow(() -> new BankException(
                        HttpStatus.NOT_FOUND,
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Support ticket not found."
                ));

        if (!isStaff && !ticket.getCustomer().getId().equals(callerId)) {
            throw new BankException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "Support ticket not found.");
        }

        List<SupportTicketMessage> messages = messageRepository.findByTicketIdOrderByCreatedAtAscIdAsc(ticket.getId());
        return toDetailResponse(ticket, messages);
    }

    @Transactional
    public TicketDetailResponse addMessage(
            Long callerId,
            boolean isStaff,
            String publicId,
            AddTicketMessageRequest request,
            String clientIp) {
        SupportTicket ticket = ticketRepository.findByPublicId(publicId)
                .orElseThrow(() -> new BankException(
                        HttpStatus.NOT_FOUND,
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Support ticket not found."
                ));

        if (!isStaff && !ticket.getCustomer().getId().equals(callerId)) {
            throw new BankException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "Support ticket not found.");
        }
        if (ticket.getStatus() == TicketStatus.CLOSED) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.ILLEGAL_ACCOUNT_STATE,
                    "Closed support tickets cannot receive new replies."
            );
        }

        User sender = userRepository.findById(callerId)
                .orElseThrow(() -> new BankException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "User not found."));

        messageRepository.save(new SupportTicketMessage(ticket, sender, request.message().trim()));

        if (isStaff) {
            if (ticket.getAssignedEmployee() == null) {
                ticket.setAssignedEmployee(sender);
            }
            if (ticket.getStatus() == TicketStatus.OPEN) {
                ticket.setStatus(TicketStatus.IN_PROGRESS);
            }
            ticketRepository.save(ticket);

            notificationRepository.save(new Notification(
                    ticket.getCustomer(),
                    "SUPPORT_TICKET_REPLY",
                    "Support ticket updated",
                    "A staff member replied to your ticket: " + ticket.getSubject()
            ));
        }

        auditService.record(
                callerId,
                "SUPPORT_TICKET_MESSAGE",
                "SUPPORT_TICKET",
                ticket.getPublicId(),
                clientIp,
                AuditOutcome.SUCCESS,
                isStaff ? "Staff reply posted" : "Customer reply posted",
                null
        );

        List<SupportTicketMessage> messages = messageRepository.findByTicketIdOrderByCreatedAtAscIdAsc(ticket.getId());
        return toDetailResponse(ticket, messages);
    }

    @Transactional
    public TicketSummaryResponse updateTicketAsStaff(
            Long staffId,
            String publicId,
            UpdateTicketRequest request,
            String clientIp) {
        SupportTicket ticket = ticketRepository.findByPublicId(publicId)
                .orElseThrow(() -> new BankException(
                        HttpStatus.NOT_FOUND,
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Support ticket not found."
                ));
        User staff = userRepository.findById(staffId)
                .orElseThrow(() -> new BankException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "Staff user not found."));

        if (request.assignToMe()) {
            ticket.setAssignedEmployee(staff);
        }
        if (request.priority() != null) {
            ticket.setPriority(request.priority());
        }
        if (request.status() != null && request.status() != ticket.getStatus()) {
            ticket.setStatus(request.status());
            notificationRepository.save(new Notification(
                    ticket.getCustomer(),
                    "SUPPORT_TICKET_STATUS",
                    "Support ticket " + request.status().name().toLowerCase().replace('_', ' '),
                    "Ticket \"" + ticket.getSubject() + "\" is now " + request.status().name()
            ));
        }

        ticket = ticketRepository.save(ticket);
        auditService.record(
                staffId,
                "SUPPORT_TICKET_UPDATED",
                "SUPPORT_TICKET",
                ticket.getPublicId(),
                clientIp,
                AuditOutcome.SUCCESS,
                "Status: " + ticket.getStatus() + ", Priority: " + ticket.getPriority(),
                null
        );

        Map<Long, String> names = loadNames(List.of(ticket));
        return toSummaryResponse(ticket, names);
    }

    private Map<Long, String> loadNames(List<SupportTicket> tickets) {
        Set<Long> userIds = tickets.stream()
                .map(t -> t.getCustomer().getId())
                .collect(Collectors.toSet());
        if (userIds.isEmpty()) {
            return Map.of();
        }
        return profileRepository.findByUserIdIn(userIds).stream()
                .collect(Collectors.toMap(
                        p -> p.getUser().getId(),
                        p -> (p.getFirstName() + " " + p.getLastName()).trim()
                ));
    }

    private TicketSummaryResponse toSummaryResponse(SupportTicket t, Map<Long, String> names) {
        return new TicketSummaryResponse(
                t.getPublicId(),
                t.getSubject(),
                t.getDescription(),
                t.getStatus(),
                t.getPriority(),
                names.getOrDefault(t.getCustomer().getId(), "NFP Customer"),
                MaskingUtil.maskEmail(t.getCustomer().getEmail()),
                t.getAssignedEmployee() != null ? MaskingUtil.maskEmail(t.getAssignedEmployee().getEmail()) : null,
                t.getCreatedAt().toString(),
                t.getUpdatedAt().toString()
        );
    }

    private TicketDetailResponse toDetailResponse(SupportTicket t, List<SupportTicketMessage> messages) {
        String customerName = profileRepository.findByUserId(t.getCustomer().getId())
                .map(p -> (p.getFirstName() + " " + p.getLastName()).trim())
                .orElse("NFP Customer");

        Set<Long> senderIds = messages.stream().map(m -> m.getSender().getId()).collect(Collectors.toSet());
        Map<Long, String> senderNames = senderIds.isEmpty()
                ? Map.of()
                : profileRepository.findByUserIdIn(senderIds).stream()
                        .collect(Collectors.toMap(
                                p -> p.getUser().getId(),
                                p -> (p.getFirstName() + " " + p.getLastName()).trim()
                        ));

        List<TicketMessageItem> items = messages.stream()
                .map(m -> {
                    boolean staffSender = !m.getSender().getId().equals(t.getCustomer().getId());
                    String name = staffSender
                            ? "NFP Support (" + MaskingUtil.maskEmail(m.getSender().getEmail()) + ")"
                            : senderNames.getOrDefault(m.getSender().getId(), customerName);
                    return new TicketMessageItem(
                            m.getPublicId(),
                            name,
                            MaskingUtil.maskEmail(m.getSender().getEmail()),
                            staffSender,
                            m.getMessage(),
                            m.getCreatedAt().toString()
                    );
                })
                .toList();

        return new TicketDetailResponse(
                t.getPublicId(),
                t.getSubject(),
                t.getDescription(),
                t.getStatus(),
                t.getPriority(),
                customerName,
                MaskingUtil.maskEmail(t.getCustomer().getEmail()),
                t.getAssignedEmployee() != null ? MaskingUtil.maskEmail(t.getAssignedEmployee().getEmail()) : null,
                t.getCreatedAt().toString(),
                t.getUpdatedAt().toString(),
                items
        );
    }
}
