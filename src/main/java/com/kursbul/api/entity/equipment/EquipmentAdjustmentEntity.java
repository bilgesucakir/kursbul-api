package com.kursbul.api.entity.equipment;

import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.common.CreatedEntity;
import com.kursbul.api.entity.equipment.enums.AdjustmentReason;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.LocalDate;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

/** One signed change of the total quantity of an item, with its reason (doc 34). Never edited, never deleted by the kurum. */
@Entity
@Table(name = "equipment_adjustment")
public class EquipmentAdjustmentEntity extends CreatedEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "item_id", nullable = false, updatable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private EquipmentItemEntity item;

    @Column(name = "delta", nullable = false, updatable = false)
    private int delta;

    @Column(name = "total_after", nullable = false, updatable = false)
    private int totalAfter;

    @Enumerated(EnumType.STRING)
    @Column(name = "reason", nullable = false, length = 30, updatable = false)
    private AdjustmentReason reason;

    @Column(name = "adjusted_on", nullable = false, updatable = false)
    private LocalDate adjustedOn;

    @Column(name = "note", length = 500, updatable = false)
    private String note;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "loan_id", updatable = false)
    @OnDelete(action = OnDeleteAction.SET_NULL)
    private EquipmentLoanEntity loan;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "recorded_by", updatable = false)
    @OnDelete(action = OnDeleteAction.SET_NULL)
    private AccountEntity recordedBy;

    public EquipmentItemEntity getItem() {
        return item;
    }

    public void setItem(EquipmentItemEntity item) {
        this.item = item;
    }

    public int getDelta() {
        return delta;
    }

    public void setDelta(int delta) {
        this.delta = delta;
    }

    public int getTotalAfter() {
        return totalAfter;
    }

    public void setTotalAfter(int totalAfter) {
        this.totalAfter = totalAfter;
    }

    public AdjustmentReason getReason() {
        return reason;
    }

    public void setReason(AdjustmentReason reason) {
        this.reason = reason;
    }

    public LocalDate getAdjustedOn() {
        return adjustedOn;
    }

    public void setAdjustedOn(LocalDate adjustedOn) {
        this.adjustedOn = adjustedOn;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public EquipmentLoanEntity getLoan() {
        return loan;
    }

    public void setLoan(EquipmentLoanEntity loan) {
        this.loan = loan;
    }

    public AccountEntity getRecordedBy() {
        return recordedBy;
    }

    public void setRecordedBy(AccountEntity recordedBy) {
        this.recordedBy = recordedBy;
    }
}
