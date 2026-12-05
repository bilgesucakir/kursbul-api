package com.kursbul.api.entity.account;

import com.kursbul.api.entity.account.enums.AccountLanguage;
import com.kursbul.api.entity.account.enums.AccountStatus;
import com.kursbul.api.entity.account.enums.AccountType;
import com.kursbul.api.entity.common.AuditedEntity;
import com.kursbul.api.entity.reference.CityEntity;
import com.kursbul.api.entity.reference.DistrictEntity;
import com.kursbul.api.entity.reference.NeighborhoodEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import java.time.LocalDate;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

/**
 * One row per person. One account = one type (doc 12, section 2).
 * <p>Case-insensitive unique email: the column is {@code citext} (needs the citext extension in the migration).
 * <p>CHECK / rules for the migration: the 18+ check at sign-up is validated in the service.
 */
@Entity
@Table(name = "account", uniqueConstraints = {@UniqueConstraint(name = "uk_account_email", columnNames = {"email"})})
public class AccountEntity extends AuditedEntity {

    @Enumerated(EnumType.STRING)
    @Column(name = "account_type", nullable = false, length = 30)
    private AccountType accountType;

    @Column(name = "email", nullable = false, columnDefinition = "citext")
    private String email;

    @Column(name = "email_verified_at")
    private Instant emailVerifiedAt;

    @Column(name = "first_name", nullable = false, length = 100)
    private String firstName;

    @Column(name = "last_name", nullable = false, length = 100)
    private String lastName;

    @Column(name = "phone", length = 20)
    private String phone;

    @Column(name = "birth_date", nullable = false)
    private LocalDate birthDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private AccountStatus status;

    /** The language of the emails this account gets (V19). */
    @Enumerated(EnumType.STRING)
    @Column(name = "language", nullable = false, length = 2)
    private AccountLanguage language = AccountLanguage.TR;

    @Column(name = "token_version", nullable = false)
    private Integer tokenVersion = 0;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "home_city_id")
    private CityEntity homeCity;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "home_district_id")
    private DistrictEntity homeDistrict;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "home_neighborhood_id")
    @OnDelete(action = OnDeleteAction.SET_NULL)
    private NeighborhoodEntity homeNeighborhood;

    public NeighborhoodEntity getHomeNeighborhood() {
        return homeNeighborhood;
    }

    public void setHomeNeighborhood(NeighborhoodEntity homeNeighborhood) {
        this.homeNeighborhood = homeNeighborhood;
    }

    public AccountType getAccountType() {
        return accountType;
    }

    public void setAccountType(AccountType accountType) {
        this.accountType = accountType;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public Instant getEmailVerifiedAt() {
        return emailVerifiedAt;
    }

    public void setEmailVerifiedAt(Instant emailVerifiedAt) {
        this.emailVerifiedAt = emailVerifiedAt;
    }

    public String getFirstName() {
        return firstName;
    }

    public void setFirstName(String firstName) {
        this.firstName = firstName;
    }

    public String getLastName() {
        return lastName;
    }

    public void setLastName(String lastName) {
        this.lastName = lastName;
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }

    public LocalDate getBirthDate() {
        return birthDate;
    }

    public void setBirthDate(LocalDate birthDate) {
        this.birthDate = birthDate;
    }

    public AccountStatus getStatus() {
        return status;
    }

    public void setStatus(AccountStatus status) {
        this.status = status;
    }

    public AccountLanguage getLanguage() {
        return language;
    }

    public void setLanguage(AccountLanguage language) {
        this.language = language;
    }

    public Integer getTokenVersion() {
        return tokenVersion;
    }

    public void setTokenVersion(Integer tokenVersion) {
        this.tokenVersion = tokenVersion;
    }

    public CityEntity getHomeCity() {
        return homeCity;
    }

    public void setHomeCity(CityEntity homeCity) {
        this.homeCity = homeCity;
    }

    public DistrictEntity getHomeDistrict() {
        return homeDistrict;
    }

    public void setHomeDistrict(DistrictEntity homeDistrict) {
        this.homeDistrict = homeDistrict;
    }
}
