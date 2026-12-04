package com.campuswatch.module.tracking.service;

import com.campuswatch.module.tracking.dal.CommandReceiptMapper;
import com.campuswatch.module.tracking.dal.dataobject.CommandReceiptDO;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Application service encapsulating idempotent command receipts across domains.
 */
@Service
public class CommandReceiptService {

    private final CommandReceiptMapper commandReceiptMapper;

    public CommandReceiptService(CommandReceiptMapper commandReceiptMapper) {
        this.commandReceiptMapper = commandReceiptMapper;
    }

    public Optional<CommandReceiptRecord> findByActorOperationAndKey(
            UUID actorId, String operation, String idempotencyKey) {
        if (actorId == null || operation == null || idempotencyKey == null || idempotencyKey.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(
                        commandReceiptMapper.selectByActorOperationAndKey(
                                actorId, operation, idempotencyKey))
                .map(CommandReceiptService::toRecord);
    }

    public Optional<CommandReceiptRecord> findByConfirmationId(UUID confirmationId) {
        if (confirmationId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(commandReceiptMapper.selectByConfirmationId(confirmationId))
                .map(CommandReceiptService::toRecord);
    }

    public CommandReceiptRecord recordReceipt(
            UUID actorId,
            String operation,
            String idempotencyKey,
            String requestDigest,
            UUID confirmationId,
            UUID resultRef,
            String responseSummaryJson,
            Instant executedAt) {
        CommandReceiptDO row = new CommandReceiptDO();
        row.setId(UUID.randomUUID());
        row.setActorId(actorId);
        row.setOperation(operation);
        row.setIdempotencyKey(idempotencyKey);
        row.setRequestDigest(requestDigest);
        row.setConfirmationId(confirmationId);
        row.setResultRef(resultRef);
        row.setResponseSummary(responseSummaryJson == null ? "{}" : responseSummaryJson);
        row.setExecutedAt(executedAt);
        commandReceiptMapper.insertReceipt(row);
        return toRecord(row);
    }

    private static CommandReceiptRecord toRecord(CommandReceiptDO row) {
        return new CommandReceiptRecord(
                row.getId(),
                row.getActorId(),
                row.getOperation(),
                row.getIdempotencyKey(),
                row.getRequestDigest(),
                row.getConfirmationId(),
                row.getResultRef(),
                row.getResponseSummary(),
                row.getExecutedAt());
    }
}
