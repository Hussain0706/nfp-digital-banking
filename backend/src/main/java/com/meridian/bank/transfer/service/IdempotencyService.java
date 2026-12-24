package com.meridian.bank.transfer.service;

import com.meridian.bank.common.exception.BankException;
import com.meridian.bank.common.exception.ErrorCode;
import com.meridian.bank.common.util.HashUtil;
import com.meridian.bank.auth.entity.User;
import com.meridian.bank.transfer.entity.IdempotencyKey;
import com.meridian.bank.transfer.repository.IdempotencyKeyRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Service
public class IdempotencyService {

    private static final Duration KEY_TTL = Duration.ofHours(24);

    private final IdempotencyKeyRepository repository;
    private final ObjectMapper objectMapper;

    public IdempotencyService(IdempotencyKeyRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    public void validateKeyFormat(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.IDEMPOTENCY_KEY_REQUIRED,
                    "Idempotency-Key header (UUID) is required."
            );
        }
        try {
            UUID.fromString(rawKey.trim());
        } catch (IllegalArgumentException ex) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.IDEMPOTENCY_KEY_REQUIRED,
                    "Idempotency-Key must be a valid UUID."
            );
        }
    }

    public String hashRequest(Object payload) {
        return HashUtil.sha256Hex(objectMapper.writeValueAsString(payload));
    }

    @Transactional(readOnly = true)
    public <T> Optional<T> findCachedResponse(Long userId, String key, String requestHash, Class<T> responseType) {
        Optional<IdempotencyKey> existing = repository.findByUserIdAndIdempotencyKey(userId, key.trim());
        if (existing.isEmpty()) {
            return Optional.empty();
        }
        IdempotencyKey record = existing.get();
        if (record.getExpiresAt().isBefore(Instant.now())) {
            return Optional.empty();
        }
        if (!record.getRequestHash().equals(requestHash)) {
            throw new BankException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    ErrorCode.IDEMPOTENCY_CONFLICT,
                    "Idempotency-Key was already used with a different request payload."
            );
        }
        return Optional.of(objectMapper.readValue(record.getResponseBody(), responseType));
    }

    @Transactional
    public void storeResponse(User user, String key, String requestHash, int status, Object responseBody) {
        String normalizedKey = key.trim();
        repository.findByUserIdAndIdempotencyKey(user.getId(), normalizedKey).ifPresent(repository::delete);
        String json = objectMapper.writeValueAsString(responseBody);
        IdempotencyKey entity = new IdempotencyKey(
                user,
                normalizedKey,
                requestHash,
                status,
                json,
                Instant.now().plus(KEY_TTL)
        );
        repository.save(entity);
    }
}
