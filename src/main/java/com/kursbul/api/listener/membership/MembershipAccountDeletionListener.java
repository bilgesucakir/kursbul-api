package com.kursbul.api.listener.membership;

import com.kursbul.api.listener.account.AccountDeletionListener;
import com.kursbul.api.service.membership.MembershipService;
import java.util.UUID;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Doc 09 Q58 (working rule): a membership ends when the person who paid for it is gone. Runs inside the account deletion
 * transaction, before the account row is deleted (while the database would only set the payer to null).
 */
@Component
@Order(50)
public class MembershipAccountDeletionListener implements AccountDeletionListener {

    private final MembershipService memberships;

    public MembershipAccountDeletionListener(MembershipService memberships) {
        this.memberships = memberships;
    }

    @Override
    public void beforeAccountDeleted(UUID accountId) {
        memberships.revokeAllPaidBy(accountId);
    }
}
