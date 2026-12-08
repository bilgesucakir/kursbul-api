package com.kursbul.api.entity.equipment;

import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.common.AuditedEntity;
import com.kursbul.api.entity.equipment.enums.ReturnCondition;
import com.kursbul.api.entity.student.StudentEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.LocalDate;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

/**
 * One give-out of an item to one student (doc 34). A returnable loan is open while {@code returnedQuantity < quantity}; a non-returnable one
 * ("Geri alınmayacak") is never open. Item and student never change after the row is made.
 */
@Entity
@Table(name = "equipment_loan")
public class EquipmentLoanEntity extends AuditedEntity {

    @Version
    @Column(name = "version", nullable = false)
    private Integer version;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "item_id", nullable = false, updatable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private EquipmentItemEntity item;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "student_id", nullable = false, updatable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private StudentEntity student;

    @Column(name = "quantity", nullable = false, updatable = false)
    private int quantity;

    @Column(name = "returnable", nullable = false, updatable = false)
    private boolean returnable;

    @Column(name = "given_on", nullable = false, updatable = false)
    private LocalDate givenOn;

    @Column(name = "expected_back_on")
    private LocalDate expectedBackOn;

    @Column(name = "returned_quantity", nullable = false)
    private int returnedQuantity;

    @Column(name = "lost_quantity", nullable = false)
    private int lostQuantity;

    @Column(name = "damaged_quantity", nullable = false)
    private int damagedQuantity;

    @Column(name = "returned_on")
    private LocalDate returnedOn;

    @Enumerated(EnumType.STRING)
    @Column(name = "return_condition", length = 20)
    private ReturnCondition returnCondition;

    @Column(name = "note", length = 500)
    private String note;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "recorded_by", updatable = false)
    @OnDelete(action = OnDeleteAction.SET_NULL)
    private AccountEntity recordedBy;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "returned_by")
    @OnDelete(action = OnDeleteAction.SET_NULL)
    private AccountEntity returnedBy;

    /** What is still out: the pieces of a returnable loan that did not come back yet (0 for a non-returnable one). */
    public int outstanding() {
        return returnable ? quantity - returnedQuantity : 0;
    }

    public Integer getVersion() {
        return version;
    }

    public EquipmentItemEntity getItem() {
        return item;
    }

    public void setItem(EquipmentItemEntity item) {
        this.item = item;
    }

    public StudentEntity getStudent() {
        return student;
    }

    public void setStudent(StudentEntity student) {
        this.student = student;
    }

    public int getQuantity() {
        return quantity;
    }

    public void setQuantity(int quantity) {
        this.quantity = quantity;
    }

    public boolean isReturnable() {
        return returnable;
    }

    public void setReturnable(boolean returnable) {
        this.returnable = returnable;
    }

    public LocalDate getGivenOn() {
        return givenOn;
    }

    public void setGivenOn(LocalDate givenOn) {
        this.givenOn = givenOn;
    }

    public LocalDate getExpectedBackOn() {
        return expectedBackOn;
    }

    public void setExpectedBackOn(LocalDate expectedBackOn) {
        this.expectedBackOn = expectedBackOn;
    }

    public int getReturnedQuantity() {
        return returnedQuantity;
    }

    public void setReturnedQuantity(int returnedQuantity) {
        this.returnedQuantity = returnedQuantity;
    }

    public int getLostQuantity() {
        return lostQuantity;
    }

    public void setLostQuantity(int lostQuantity) {
        this.lostQuantity = lostQuantity;
    }

    public int getDamagedQuantity() {
        return damagedQuantity;
    }

    public void setDamagedQuantity(int damagedQuantity) {
        this.damagedQuantity = damagedQuantity;
    }

    public LocalDate getReturnedOn() {
        return returnedOn;
    }

    public void setReturnedOn(LocalDate returnedOn) {
        this.returnedOn = returnedOn;
    }

    public ReturnCondition getReturnCondition() {
        return returnCondition;
    }

    public void setReturnCondition(ReturnCondition returnCondition) {
        this.returnCondition = returnCondition;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public AccountEntity getRecordedBy() {
        return recordedBy;
    }

    public void setRecordedBy(AccountEntity recordedBy) {
        this.recordedBy = recordedBy;
    }

    public AccountEntity getReturnedBy() {
        return returnedBy;
    }

    public void setReturnedBy(AccountEntity returnedBy) {
        this.returnedBy = returnedBy;
    }
}
