package com.meridian.bank.account.mapper;

import com.meridian.bank.account.dto.AccountBalanceResponse;
import com.meridian.bank.account.dto.AccountResponse;
import com.meridian.bank.account.dto.AccountStatusHistoryResponse;
import com.meridian.bank.account.dto.KycDocumentResponse;
import com.meridian.bank.account.entity.Account;
import com.meridian.bank.account.entity.AccountStatusHistory;
import com.meridian.bank.account.entity.KycDocument;
import com.meridian.bank.auth.entity.CustomerProfile;
import com.meridian.bank.common.util.MaskingUtil;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;

@Mapper(componentModel = "spring")
public interface AccountMapper {

    @Mapping(target = "changedAt", expression = "java(formatInstant(history.getCreatedAt()))")
    AccountStatusHistoryResponse toHistoryResponse(AccountStatusHistory history);

    default AccountResponse toAccountResponse(Account account, List<AccountStatusHistory> history) {
        return new AccountResponse(
                account.getPublicId(),
                MaskingUtil.maskAccountNumber(account.getAccountNumber()),
                account.getIfscCode(),
                account.getBranchName(),
                account.getAccountType(),
                account.getStatus(),
                formatMoney(account.getBalance()),
                formatMoney(account.getMinimumBalance()),
                formatInstant(account.getOpenedAt()),
                formatInstant(account.getClosedAt()),
                formatInstant(account.getCreatedAt()),
                history.stream().map(this::toHistoryResponse).toList()
        );
    }

    default AccountBalanceResponse toBalanceResponse(Account account) {
        BigDecimal available = account.getBalance().subtract(account.getMinimumBalance());
        if (available.compareTo(BigDecimal.ZERO) < 0) {
            available = BigDecimal.ZERO;
        }
        return new AccountBalanceResponse(
                account.getPublicId(),
                MaskingUtil.maskAccountNumber(account.getAccountNumber()),
                formatMoney(account.getBalance()),
                formatMoney(account.getMinimumBalance()),
                formatMoney(available)
        );
    }

    default KycDocumentResponse toKycDocumentResponse(KycDocument doc, CustomerProfile profile) {
        String customerName = profile != null
                ? profile.getFirstName() + " " + profile.getLastName()
                : "Customer";
        return new KycDocumentResponse(
                doc.getPublicId(),
                doc.getUser().getPublicId(),
                customerName,
                MaskingUtil.maskEmail(doc.getUser().getEmail()),
                doc.getDocumentType(),
                doc.getDocumentNumberMasked(),
                doc.getOriginalFilename(),
                doc.getContentType(),
                doc.getFileSizeBytes(),
                doc.getStatus(),
                doc.getRejectionReason(),
                formatInstant(doc.getCreatedAt()),
                formatInstant(doc.getReviewedAt())
        );
    }

    default String formatMoney(BigDecimal amount) {
        return (amount != null ? amount : BigDecimal.ZERO)
                .setScale(2, RoundingMode.HALF_EVEN)
                .toPlainString();
    }

    default String formatInstant(Instant instant) {
        return instant != null ? instant.toString() : null;
    }
}
