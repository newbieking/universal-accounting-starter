package io.github.newbieking.accounting.core.model;

/**
 * De-businessed reference linking an accounting document to an upstream Layer 0 business entity.
 */
public record BizContext(
        String tenantId,
        String partyId,
        String bizType,
        String bizOrderNo
) {
    public BizContext {
        if (tenantId == null || tenantId.isBlank()) {
            throw new IllegalArgumentException("tenantId must not be blank");
        }
        if (partyId == null || partyId.isBlank()) {
            throw new IllegalArgumentException("partyId must not be blank");
        }
        if (bizType == null || bizType.isBlank()) {
            throw new IllegalArgumentException("bizType must not be blank");
        }
        tenantId = tenantId.trim();
        partyId = partyId.trim();
        bizType = bizType.trim();
        bizOrderNo = (bizOrderNo == null || bizOrderNo.isBlank()) ? null : bizOrderNo.trim();
    }
}
