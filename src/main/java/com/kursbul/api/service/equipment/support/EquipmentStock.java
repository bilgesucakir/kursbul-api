package com.kursbul.api.service.equipment.support;

import com.kursbul.api.entity.equipment.EquipmentAdjustmentEntity;
import com.kursbul.api.entity.equipment.EquipmentItemEntity;
import com.kursbul.api.entity.equipment.EquipmentLoanEntity;
import com.kursbul.api.entity.equipment.enums.AdjustmentReason;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.repository.account.AccountRepository;
import com.kursbul.api.repository.equipment.EquipmentAdjustmentRepository;
import com.kursbul.api.repository.equipment.EquipmentItemRepository;
import com.kursbul.api.repository.equipment.EquipmentLoanRepository;
import com.kursbul.api.security.Caller;
import com.kursbul.api.util.equipment.EquipmentRules;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * The one place that changes the total quantity of an item (doc 34): it writes the item and its adjustment together, so the stock is always explained.
 * Callers hold the row lock of the item ({@code EquipmentItemRepository.lockByIdAndProvider}) before they call it.
 */
@Component
public class EquipmentStock {

    private final EquipmentItemRepository items;
    private final EquipmentLoanRepository loans;
    private final EquipmentAdjustmentRepository adjustments;
    private final AccountRepository accounts;

    public EquipmentStock(EquipmentItemRepository items, EquipmentLoanRepository loans, EquipmentAdjustmentRepository adjustments, AccountRepository accounts) {
        this.items = items;
        this.loans = loans;
        this.adjustments = adjustments;
        this.accounts = accounts;
    }

    /** The pieces of the item that are out on returnable loans. */
    public long out(UUID itemId) {
        return loans.outOf(itemId);
    }

    /**
     * Changes the total by {@code delta} and writes the adjustment. 400 {@code EQUIPMENT_TOTAL_TOO_LARGE} above the cap; 409 {@code EQUIPMENT_BELOW_OUT}
     * when the new total would be lower than what is out on loans (checked with {@code outAfter}, the out quantity after the caller's own change).
     */
    public EquipmentAdjustmentEntity change(EquipmentItemEntity item, int delta, AdjustmentReason reason, String note, EquipmentLoanEntity loan, LocalDate on,
                                            long outAfter) {
        long next = (long) item.getTotalQuantity() + delta;
        if (next > EquipmentRules.MAX_TOTAL) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "EQUIPMENT_TOTAL_TOO_LARGE", "The total would be more than " + EquipmentRules.MAX_TOTAL + " pieces.");
        }
        if (next < 0 || next < outAfter) {
            throw new ApiException(HttpStatus.CONFLICT, "EQUIPMENT_BELOW_OUT",
                    "The total cannot go below the quantity that is out on loan. Take the equipment back first.");
        }
        item.setTotalQuantity((int) next);
        items.save(item);
        EquipmentAdjustmentEntity a = new EquipmentAdjustmentEntity();
        a.setItem(item);
        a.setDelta(delta);
        a.setTotalAfter((int) next);
        a.setReason(reason);
        a.setAdjustedOn(on);
        a.setNote(note);
        a.setLoan(loan);
        a.setRecordedBy(accounts.getReferenceById(Caller.accountId()));
        return adjustments.save(a);
    }
}
