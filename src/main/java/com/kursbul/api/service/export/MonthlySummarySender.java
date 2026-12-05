package com.kursbul.api.service.export;

import java.time.YearMonth;
import java.util.UUID;

/**
 * Sends one provider's monthly summary, in one transaction: claims the (provider, month) row, builds the PDF, emails it to the
 * provider's OWNER accounts and writes the activity log entry. If nothing could be delivered the exception rolls the claim back,
 * so the next run tries again. A separate bean from {@link MonthlySummaryService} so each provider gets its own transaction.
 * <p>Recipients: the OWNER members whose account is ACTIVE and has a verified email. Staff and the public contact email of the
 * provider never get it.
 */
public interface MonthlySummarySender {

    /** @return true when the report was sent, false when there was nothing to do (already sent, or no owner to send to) */
    boolean send(UUID providerId, YearMonth month);
}
