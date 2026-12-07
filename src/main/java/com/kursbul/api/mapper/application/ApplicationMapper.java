package com.kursbul.api.mapper.application;

import com.kursbul.api.dto.application.ApplicationResponse;
import com.kursbul.api.dto.application.ApplicationSummaryResponse;
import com.kursbul.api.dto.application.ProviderApplicationSummaryResponse;
import com.kursbul.api.entity.application.ApplicationEntity;
import com.kursbul.api.entity.application.ApplicationHealthEntity;
import com.kursbul.api.entity.application.enums.ApplicationStatus;
import com.kursbul.api.repository.application.ApplicationHealthRepository;
import com.kursbul.api.util.FieldEncryptor;
import java.time.Clock;
import java.time.LocalDate;
import java.time.Period;
import java.time.ZoneId;
import org.springframework.stereotype.Component;

/**
 * Entity to response. The one place where the support-needs text is decrypted, and where the rule "tryout details only
 * while TRYOUT_PENDING" for the applicant is applied.
 */
@Component
public class ApplicationMapper {

    static final ZoneId ISTANBUL = ZoneId.of("Europe/Istanbul");

    private final ApplicationHealthRepository healthRows;
    private final FieldEncryptor encryptor;
    private final Clock clock;

    public ApplicationMapper(ApplicationHealthRepository healthRows, FieldEncryptor encryptor, Clock clock) {
        this.healthRows = healthRows;
        this.encryptor = encryptor;
        this.clock = clock;
    }

    public LocalDate today() {
        return LocalDate.now(clock.withZone(ISTANBUL));
    }

    public static int ageOn(LocalDate birthDate, LocalDate day) {
        return Period.between(birthDate, day).getYears();
    }

    public ApplicationSummaryResponse summary(ApplicationEntity a) {
        return new ApplicationSummaryResponse(a.getId(), a.getVersion(), a.getStatus(),
                a.getCourse() == null ? null : a.getCourse().getId(), a.getCourse() == null ? null : a.getCourse().getType(),
                a.getCourseNameSnapshot(), a.getProviderNameSnapshot(), a.getApplicantFirstName(), a.getApplicantLastName(),
                ageOn(a.getApplicantBirthDate(), today()), a.getApplicantGrade(), a.getRelationship(), a.getSubmittedAt(), a.getUpdatedAt());
    }

    /** A row of the provider's list: the summary plus the shared seen state (doc 19). */
    public ProviderApplicationSummaryResponse providerSummary(ApplicationEntity a) {
        ApplicationSummaryResponse s = summary(a);
        return new ProviderApplicationSummaryResponse(s.id(), s.version(), s.status(), s.courseId(), s.courseType(), s.courseName(),
                s.providerName(), s.applicantFirstName(), s.applicantLastName(), s.applicantAge(), s.applicantGrade(), s.relationship(),
                s.submittedAt(), s.updatedAt(), a.getProviderSeenAt(), a.getProviderSeenAt() == null);
    }

    /** @param providerView true for the provider's detail view: tryout details always, and firstResponseAt. */
    public ApplicationResponse detail(ApplicationEntity a, boolean providerView) {
        ApplicationResponse.Guardian guardian = a.getGuardianFirstName() == null ? null
                : new ApplicationResponse.Guardian(a.getGuardianFirstName(), a.getGuardianLastName(), a.getGuardianPhone(), a.getGuardianRelationship());
        ApplicationResponse.Health health = healthRows.findById(a.getId()).map(this::health).orElse(null);
        boolean showTryout = a.getTryoutAt() != null && (providerView || a.getStatus() == ApplicationStatus.TRYOUT_PENDING);
        ApplicationResponse.Tryout tryout = showTryout ? new ApplicationResponse.Tryout(a.getTryoutAt(), a.getTryoutPlace(), a.getTryoutNotes()) : null;
        return new ApplicationResponse(a.getId(), a.getVersion(), a.getStatus(),
                a.getCourse() == null ? null : a.getCourse().getId(), a.getCourse() == null ? null : a.getCourse().getType(),
                a.getCourseNameSnapshot(), a.getProviderNameSnapshot(),
                new ApplicationResponse.Applicant(a.getApplicantFirstName(), a.getApplicantLastName(), a.getApplicantBirthDate(),
                        ageOn(a.getApplicantBirthDate(), today()), a.getApplicantGender(), a.getApplicantPhone(), a.getApplicantGrade()),
                a.getRelationship(), guardian, a.getNotes(), a.getHealthWarningsAcknowledgedAt() != null, health, tryout,
                a.getRejectionReason(), a.getRejectionNote(), a.getRemovalReasonNote(), a.getSubmittedAt(), a.getUpdatedAt(),
                providerView ? a.getFirstResponseAt() : null, a.getAcceptedAt(), a.getFinalStatusAt());
    }

    private ApplicationResponse.Health health(ApplicationHealthEntity h) {
        String text = h.getSupportNeedsText() == null ? null : encryptor.decrypt(h.getSupportNeedsText());
        return new ApplicationResponse.Health(h.getHeightCm(), h.getWeightKg(), Boolean.TRUE.equals(h.getHasSupportNeeds()), text);
    }
}
