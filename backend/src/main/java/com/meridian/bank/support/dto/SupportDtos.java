package com.meridian.bank.support.dto;

import com.meridian.bank.support.entity.TicketPriority;
import com.meridian.bank.support.entity.TicketStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

public final class SupportDtos {

    private SupportDtos() {
    }

    public record CreateTicketRequest(
            @NotBlank(message = "Subject is required.")
            @Size(max = 200, message = "Subject cannot exceed 200 characters.")
            String subject,

            @NotBlank(message = "Description is required.")
            @Size(max = 4000, message = "Description cannot exceed 4000 characters.")
            String description,

            TicketPriority priority
    ) {
    }

    public record AddTicketMessageRequest(
            @NotBlank(message = "Message cannot be empty.")
            @Size(max = 4000, message = "Message cannot exceed 4000 characters.")
            String message
    ) {
    }

    public record UpdateTicketRequest(
            TicketStatus status,
            TicketPriority priority,
            boolean assignToMe
    ) {
    }

    public record TicketMessageItem(
            String publicId,
            String senderName,
            String senderEmailMasked,
            boolean staffReply,
            String message,
            String createdAt
    ) {
    }

    public record TicketSummaryResponse(
            String publicId,
            String subject,
            String description,
            TicketStatus status,
            TicketPriority priority,
            String customerName,
            String customerEmailMasked,
            String assignedEmployeeEmailMasked,
            String createdAt,
            String updatedAt
    ) {
    }

    public record TicketDetailResponse(
            String publicId,
            String subject,
            String description,
            TicketStatus status,
            TicketPriority priority,
            String customerName,
            String customerEmailMasked,
            String assignedEmployeeEmailMasked,
            String createdAt,
            String updatedAt,
            List<TicketMessageItem> messages
    ) {
    }
}
