package com.kursbul.api.listener.report;

import com.kursbul.api.listener.account.AccountDeletionListener;
import com.kursbul.api.repository.review.ReportRepository;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Reports a person filed go with the person (doc 07, doc 21): when an account is deleted, its OPEN reports are deleted, and
 * its CLOSED (resolved or dismissed) reports are kept only as the admin's resolution history, stripped of everything that
 * came from the reporter: the link to the account is removed and the free-text reason is replaced by a fixed text. What stays is
 * the target (type and id), the status, the admin's note and the dates: no personal data of the reporter.
 * <p>Reports <b>about</b> an account's content are not touched (they have no foreign key to the target): a report of a message
 * stays when the message's author or the thread is deleted, and the admin simply finds no message behind it any more.
 * Runs inside the deletion transaction, before the account row is deleted.
 */
@Component
public class ReportDeletionListener implements AccountDeletionListener {

    /** Replaces the reporter's own words in a kept report. */
    public static final String REMOVED_REASON = "[removed together with the reporter's account]";

    private final ReportRepository reports;

    public ReportDeletionListener(ReportRepository reports) {
        this.reports = reports;
    }

    @Override
    public void beforeAccountDeleted(UUID accountId) {
        reports.deleteOpenOfReporter(accountId);
        reports.anonymiseClosedOfReporter(accountId, REMOVED_REASON);
    }
}
