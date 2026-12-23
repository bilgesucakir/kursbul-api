package com.kursbul.api.mapper.application;

import com.kursbul.api.dto.application.ApplicationResponse;
import com.kursbul.api.dto.application.ApplicationSummaryResponse;
import com.kursbul.api.dto.application.ProviderApplicationSummaryResponse;
import com.kursbul.api.entity.application.ApplicationEntity;
import com.kursbul.api.entity.application.ApplicationHealthEntity;
import com.kursbul.api.entity.application.enums.ApplicationStatus;
import com.kursbul.api.repository.application.ApplicationHealthRepository;
import com.kursbul.api.repository.chat.ConversationRepository;
import com.kursbul.api.repository.chat.MessageRepository;
import com.kursbul.api.util.FieldEncryptor;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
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
    private final ConversationRepository conversations;
    private final MessageRepository messages;

    public ApplicationMapper(ApplicationHealthRepository healthRows, FieldEncryptor encryptor, Clock clock, ConversationRepository conversations,
                             MessageRepository messages) {
        this.healthRows = healthRows;
        this.encryptor = encryptor;
        this.clock = clock;
        this.conversations = conversations;
        this.messages = messages;
    }

    public LocalDate today() {
        return LocalDate.now(clock.withZone(ISTANBUL));
    }

    public static int ageOn(LocalDate birthDate, LocalDate day) {
        return Period.between(birthDate, day).getYears();
    }

    public ApplicationSummaryResponse summary(ApplicationEntity a, UUID conversationId) {
        return new ApplicationSummaryResponse(a.getId(), a.getVersion(), a.getStatus(),
                a.getCourse() == null ? null : a.getCourse().getId(), a.getCourse() == null ? null : a.getCourse().getType(),
                a.getCourseNameSnapshot(), a.getProviderNameSnapshot(), a.getApplicantFirstName(), a.getApplicantLastName(),
                ageOn(a.getApplicantBirthDate(), today()), a.getApplicantGrade(), a.getRelationship(), a.getSubmittedAt(), a.getUpdatedAt(), conversationId);
    }

    /** The ids of the threads (provider and user account) of a page of applications, found with ONE query for the whole page. */
    public ConversationIds conversationIds(Collection<ApplicationEntity> list) {
        Set<UUID> providerIds = new HashSet<>();
        Set<UUID> accountIds = new HashSet<>();
        for (ApplicationEntity a : list) {
            if (a.getCourse() != null) {
                providerIds.add(a.getCourse().getProvider().getId());
                accountIds.add(a.getAccount().getId());
            }
        }
        Map<String, UUID> found = new HashMap<>();
        if (!providerIds.isEmpty()) {
            for (Object[] row : conversations.idsOf(providerIds, accountIds)) {
                found.put(row[0] + "|" + row[1], (UUID) row[2]);
            }
        }
        return new ConversationIds(found);
    }

    /** Looks up the thread of an application; null when there is none (or the course, and so the provider, is gone). */
    public record ConversationIds(Map<String, UUID> byPair) {
        public UUID of(ApplicationEntity a) {
            return a.getCourse() == null ? null : byPair.get(a.getCourse().getProvider().getId() + "|" + a.getAccount().getId());
        }
    }

    /** A row of the provider's list: the summary plus the shared seen state (doc 19). */
    public ProviderApplicationSummaryResponse providerSummary(ApplicationEntity a, UUID conversationId) {
        ApplicationSummaryResponse s = summary(a, conversationId);
        return new ProviderApplicationSummaryResponse(s.id(), s.version(), s.status(), s.courseId(), s.courseType(), s.courseName(),
                s.providerName(), s.applicantFirstName(), s.applicantLastName(), s.applicantAge(), s.applicantGrade(), s.relationship(),
                s.submittedAt(), s.updatedAt(), a.getProviderSeenAt(), a.getProviderSeenAt() == null, conversationId);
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
                a.getCourseNameSnapshot(), a.getCourse() == null ? null : a.getCourse().getProvider().getId(), a.getProviderNameSnapshot(),
                new ApplicationResponse.Applicant(a.getApplicantFirstName(), a.getApplicantLastName(), a.getApplicantBirthDate(),
                        ageOn(a.getApplicantBirthDate(), today()), a.getApplicantGender(), a.getApplicantPhone(), a.getApplicantGrade()),
                a.getRelationship(), guardian, a.getNotes(), a.getHealthWarningsAcknowledgedAt() != null, health, tryout,
                a.getRejectionReason(), a.getRejectionNote(), a.getRemovalReasonNote(), a.getSubmittedAt(), a.getUpdatedAt(),
                providerView ? a.getFirstResponseAt() : null, a.getAcceptedAt(), a.getFinalStatusAt(), conversationIds(List.of(a)).of(a),
                history(messages.stepsOf(a.getId()).stream()
                        .map(r -> new ApplicationResponse.Step((ApplicationStatus) r[0], (Instant) r[1])).toList(), a));
    }

    /** The statuses that end an application: {@code finalStatusAt} is the moment it reached one. */
    private static final Set<ApplicationStatus> ENDED = EnumSet.of(ApplicationStatus.REJECTED, ApplicationStatus.WITHDRAWN,
            ApplicationStatus.LEFT, ApplicationStatus.REMOVED, ApplicationStatus.COURSE_DELETED);

    /**
     * Doc 19 `history`, newest first: the step lines of the chat thread (doc 21, one per status change since V35). A step whose line is
     * missing (an application older than V35, or a thread removed by retention after 2 quiet years) comes from the application's own
     * dates: {@code submittedAt}, {@code acceptedAt} and, for an ended application, {@code finalStatusAt}. Statuses that keep no date of
     * their own (IN_REVIEW, TRYOUT_PENDING) then simply do not show.
     */
    static List<ApplicationResponse.Step> history(List<ApplicationResponse.Step> lines, ApplicationEntity a) {
        List<ApplicationResponse.Step> out = new ArrayList<>(lines);
        Set<ApplicationStatus> seen = EnumSet.noneOf(ApplicationStatus.class);
        lines.forEach(s -> seen.add(s.status()));
        if (!seen.contains(ApplicationStatus.SUBMITTED) && a.getSubmittedAt() != null) {
            out.add(new ApplicationResponse.Step(ApplicationStatus.SUBMITTED, a.getSubmittedAt()));
        }
        if (!seen.contains(ApplicationStatus.ACCEPTED) && a.getAcceptedAt() != null) {
            out.add(new ApplicationResponse.Step(ApplicationStatus.ACCEPTED, a.getAcceptedAt()));
        }
        if (ENDED.contains(a.getStatus()) && !seen.contains(a.getStatus()) && a.getFinalStatusAt() != null) {
            out.add(new ApplicationResponse.Step(a.getStatus(), a.getFinalStatusAt()));
        }
        out.sort(Comparator.comparing(ApplicationResponse.Step::at).reversed());
        return List.copyOf(out);
    }

    private ApplicationResponse.Health health(ApplicationHealthEntity h) {
        String text = h.getSupportNeedsText() == null ? null : encryptor.decrypt(h.getSupportNeedsText());
        return new ApplicationResponse.Health(h.getHeightCm(), h.getWeightKg(), Boolean.TRUE.equals(h.getHasSupportNeeds()), text);
    }
}
