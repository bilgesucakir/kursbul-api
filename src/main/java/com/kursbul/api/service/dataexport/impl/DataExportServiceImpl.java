package com.kursbul.api.service.dataexport.impl;

import com.kursbul.api.config.RateLimitProperties;
import com.kursbul.api.dto.account.SessionResponse;
import com.kursbul.api.dto.dataexport.DataExportResponse;
import com.kursbul.api.dto.dataexport.DataExportResponse.Account;
import com.kursbul.api.dto.dataexport.DataExportResponse.Applicant;
import com.kursbul.api.dto.dataexport.DataExportResponse.Application;
import com.kursbul.api.dto.dataexport.DataExportResponse.BranchInterest;
import com.kursbul.api.dto.dataexport.DataExportResponse.ChatThread;
import com.kursbul.api.dto.dataexport.DataExportResponse.Consent;
import com.kursbul.api.dto.dataexport.DataExportResponse.CourseSpaceRead;
import com.kursbul.api.dto.dataexport.DataExportResponse.Device;
import com.kursbul.api.dto.dataexport.DataExportResponse.Guardian;
import com.kursbul.api.dto.dataexport.DataExportResponse.Health;
import com.kursbul.api.dto.dataexport.DataExportResponse.Identity;
import com.kursbul.api.dto.dataexport.DataExportResponse.CourseJoin;
import com.kursbul.api.dto.dataexport.DataExportResponse.LinkedStudent;
import com.kursbul.api.dto.dataexport.DataExportResponse.StudentEnrolment;
import com.kursbul.api.dto.dataexport.DataExportResponse.Message;
import com.kursbul.api.dto.dataexport.DataExportResponse.Notification;
import com.kursbul.api.dto.dataexport.DataExportResponse.NotificationPreference;
import com.kursbul.api.dto.dataexport.DataExportResponse.Profile;
import com.kursbul.api.dto.dataexport.DataExportResponse.ProviderMembership;
import com.kursbul.api.dto.dataexport.DataExportResponse.Report;
import com.kursbul.api.dto.dataexport.DataExportResponse.SavedCourse;
import com.kursbul.api.dto.dataexport.DataExportResponse.Session;
import com.kursbul.api.dto.dataexport.DataExportResponse.Tryout;
import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.activitylog.enums.ActorRole;
import com.kursbul.api.entity.notification.NotificationEntity;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.repository.account.AccountRepository;
import com.kursbul.api.repository.account.AuthIdentityRepository;
import com.kursbul.api.repository.notification.NotificationRepository;
import com.kursbul.api.security.Caller;
import com.kursbul.api.security.ratelimit.RateLimiter;
import com.kursbul.api.service.account.AccountSessionService;
import com.kursbul.api.service.activitylog.ActivityLogService;
import com.kursbul.api.service.chat.BlockedProviderService;
import com.kursbul.api.service.dataexport.DataExportService;
import com.kursbul.api.util.FieldEncryptor;
import com.kursbul.api.util.activitylog.ActivityActions;
import com.kursbul.api.service.search.support.PublicVisibilitySql;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Builds the "download my data" file of one account (doc 17). Ownership is checked by the controller (@access); every query
 * is scoped by that account id, so nothing of another account can end up in the file. Reads in one transaction, so the file is
 * one consistent snapshot. Limited to {@code kursbul.rate-limit.data-exports-per-account-per-day} (default 5) a day; the activity
 * log entry holds the counts of each section and no value.
 */
@Service
public class DataExportServiceImpl implements DataExportService {

    private final AccountRepository accounts;
    private final AuthIdentityRepository identities;
    private final NotificationRepository notifications;
    private final JdbcTemplate jdbc;
    private final PublicVisibilitySql publicSql;
    private final FieldEncryptor encryptor;
    private final AccountSessionService sessions;
    private final BlockedProviderService blocks;
    private final ActivityLogService activity;
    private final RateLimiter rateLimiter;
    private final RateLimitProperties limits;
    private final Clock clock;

    public DataExportServiceImpl(AccountRepository accounts, AuthIdentityRepository identities, NotificationRepository notifications,
                                 JdbcTemplate jdbc, FieldEncryptor encryptor, AccountSessionService sessions, BlockedProviderService blocks,
                                 ActivityLogService activity, RateLimiter rateLimiter, RateLimitProperties limits, Clock clock, PublicVisibilitySql publicSql) {
        this.publicSql = publicSql;
        this.accounts = accounts;
        this.identities = identities;
        this.notifications = notifications;
        this.jdbc = jdbc;
        this.encryptor = encryptor;
        this.sessions = sessions;
        this.blocks = blocks;
        this.activity = activity;
        this.rateLimiter = rateLimiter;
        this.limits = limits;
        this.clock = clock;
    }

    @Override
    @Transactional
    public DataExportResponse export(UUID accountId) {
        rateLimiter.check("data-export-account", accountId.toString(), limits.dataExportsPerAccountPerDay(), Duration.ofHours(24));
        AccountEntity a = accounts.findById(accountId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Not found."));

        Account account = new Account(a.getId(), a.getAccountType().name(), a.getEmail(), a.getEmailVerifiedAt(), a.getLanguage().name(), a.getCreatedAt());
        Profile profile = new Profile(a.getFirstName(), a.getLastName(), a.getPhone(), a.getBirthDate(),
                a.getHomeCity() == null ? null : a.getHomeCity().getName(),
                a.getHomeDistrict() == null ? null : a.getHomeDistrict().getName(),
                a.getHomeNeighborhood() == null ? null : a.getHomeNeighborhood().getName());
        List<Identity> identityList = identities.findByAccount_Id(accountId).stream()
                .sorted(java.util.Comparator.comparing(i -> i.getCreatedAt()))
                .map(i -> new Identity(i.getMethod().name(), i.getProviderEmail() != null ? i.getProviderEmail() : a.getEmail(), i.getCreatedAt(), i.getLastUsedAt()))
                .toList();

        List<BranchInterest> interests = jdbc.query("""
                select b.id, b.slug, b.name_tr, b.name_en from account_branch_interest i join branch b on b.id = i.branch_id
                where i.account_id = ? order by b.id
                """, (rs, n) -> new BranchInterest(rs.getInt("id"), rs.getString("slug"), rs.getString("name_tr"), rs.getString("name_en")), accountId);

        List<Application> applicationList = applications(accountId);

        List<Consent> consentList = jdbc.query("""
                select consent_type, text_version, given_at, withdrawn_at, application_id from consent_record
                where account_id = ? order by given_at, id
                """, (rs, n) -> new Consent(rs.getString("consent_type"), rs.getString("text_version"), instant(rs, "given_at"),
                instant(rs, "withdrawn_at"), rs.getObject("application_id", UUID.class)), accountId);

        List<NotificationPreference> preferences = jdbc.query("""
                select notification_type, channel, enabled from notification_preference where account_id = ? order by notification_type, channel
                """, (rs, n) -> new NotificationPreference(rs.getString("notification_type"), rs.getString("channel"), rs.getBoolean("enabled")), accountId);

        List<Notification> notificationList = notifications.findByAccountOrdered(accountId).stream().map(DataExportServiceImpl::notification).toList();

        List<ChatThread> threads = chatThreads(accountId);

        List<Report> reportList = jdbc.query("""
                select id, target_type, target_id, reason, status, created_at from report where reporter_account_id = ? order by created_at, id
                """, (rs, n) -> new Report(rs.getObject("id", UUID.class), rs.getString("target_type"), rs.getObject("target_id", UUID.class),
                rs.getString("reason"), rs.getString("status"), instant(rs, "created_at")), accountId);

        List<Session> sessionList = sessions.list(accountId, Caller.current().sessionId()).stream().map(DataExportServiceImpl::session).toList();

        List<ProviderMembership> memberships = jdbc.query("""
                select m.provider_id, p.name, m.role, m.created_at from provider_member m join provider p on p.id = m.provider_id
                where m.account_id = ? order by m.created_at
                """, (rs, n) -> new ProviderMembership(rs.getObject("provider_id", UUID.class), rs.getString("name"), rs.getString("role"),
                instant(rs, "created_at")), accountId);

        List<Device> devices = jdbc.query("select platform, created_at, last_seen_at from device_token where account_id = ? order by created_at, id",
                (rs, n) -> new Device(rs.getString("platform"), instant(rs, "created_at"), instant(rs, "last_seen_at")), accountId);

        List<CourseSpaceRead> spaceReads = jdbc.query("""
                select 'ANNOUNCEMENT' as item_type, announcement_id as item_id, read_at from announcement_read where account_id = ?
                union all
                select 'EVENT' as item_type, event_id as item_id, read_at from event_read where account_id = ?
                order by read_at, item_id
                """, (rs, n) -> new CourseSpaceRead(rs.getString("item_type"), rs.getObject("item_id", UUID.class), instant(rs, "read_at")),
                accountId, accountId);

        List<SavedCourse> savedCourseList = jdbc.query("select sc.course_id, c.name, sc.saved_at, (" + publicSql.coursePublic() + ") as visible "
                + "from saved_course sc join course c on c.id = sc.course_id join provider p on p.id = c.provider_id "
                + "where sc.account_id = ? order by sc.saved_at desc, sc.course_id", (rs, n) -> new SavedCourse(rs.getObject("course_id", UUID.class), rs.getString("name"), instant(rs, "saved_at"), rs.getBoolean("visible")), accountId);

        List<LinkedStudent> linkedStudentList = linkedStudents(accountId);
        List<CourseJoin> courseJoinList = courseJoins(accountId);

        DataExportResponse out = new DataExportResponse(DataExportResponse.FORMAT_VERSION, clock.instant(), account, profile, identityList, interests,
                applicationList, consentList, preferences, notificationList, threads, reportList, blocks.list(accountId), sessionList, memberships, devices,
                spaceReads, savedCourseList, linkedStudentList, courseJoinList);

        // Counts per section only: never a value (doc 11).
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("identities", identityList.size());
        details.put("applications", applicationList.size());
        details.put("consents", consentList.size());
        details.put("notifications", notificationList.size());
        details.put("chatThreads", threads.size());
        details.put("chatMessages", threads.stream().mapToInt(t -> t.messages().size()).sum());
        details.put("reports", reportList.size());
        details.put("sessions", sessionList.size());
        details.put("courseSpaceReads", spaceReads.size());
        details.put("savedCourses", savedCourseList.size());
        details.put("linkedStudents", linkedStudentList.size());
        details.put("courseJoins", courseJoinList.size());
        activity.record(accountId, Caller.isAdmin() ? ActorRole.ADMIN : ActorRole.USER, null, accountId,
                ActivityActions.ACCOUNT_DATA_EXPORTED, ActivityActions.TARGET_ACCOUNT, accountId, details);
        return out;
    }

    // ---------------------------------------------------------------- sections

    private List<Application> applications(UUID accountId) {
        return jdbc.query("""
                select a.*, h.height_cm, h.weight_kg, h.has_support_needs, h.support_needs_text,
                       (h.application_id is not null) as has_health_row
                from application a left join application_health h on h.application_id = a.id
                where a.account_id = ? order by a.submitted_at, a.id
                """, (rs, n) -> {
            Guardian guardian = rs.getString("guardian_first_name") == null ? null
                    : new Guardian(rs.getString("guardian_first_name"), rs.getString("guardian_last_name"), rs.getString("guardian_phone"),
                    rs.getString("guardian_relationship"));
            Health health = null;
            if (rs.getBoolean("has_health_row")) {
                String text = rs.getString("support_needs_text");
                health = new Health(shortOrNull(rs, "height_cm"), rs.getBigDecimal("weight_kg"), rs.getBoolean("has_support_needs"),
                        text == null ? null : encryptor.decrypt(text));
            }
            Tryout tryout = rs.getTimestamp("tryout_at") == null && rs.getString("tryout_place") == null && rs.getString("tryout_notes") == null ? null
                    : new Tryout(instant(rs, "tryout_at"), rs.getString("tryout_place"), rs.getString("tryout_notes"));
            return new Application(rs.getObject("id", UUID.class), rs.getString("status"), rs.getObject("course_id", UUID.class),
                    rs.getString("course_name_snapshot"), rs.getString("provider_name_snapshot"),
                    new Applicant(rs.getString("applicant_first_name"), rs.getString("applicant_last_name"),
                            rs.getObject("applicant_birth_date", java.time.LocalDate.class), rs.getString("applicant_gender"),
                            rs.getString("applicant_phone"), shortOrNull(rs, "applicant_grade")),
                    rs.getString("relationship"), guardian, rs.getString("notes"), instant(rs, "health_warnings_acknowledged_at"), health, tryout,
                    rs.getString("rejection_reason"), rs.getString("rejection_note"), rs.getString("removal_reason_note"),
                    instant(rs, "submitted_at"), instant(rs, "updated_at"), instant(rs, "accepted_at"), instant(rs, "final_status_at"));
        }, accountId);
    }

    /** The students a kurum keeps that are linked to this account, each with its enrolments (doc 30). Scoped by the account id only. */
    private List<LinkedStudent> linkedStudents(UUID accountId) {
        Map<UUID, List<StudentEnrolment>> byStudent = new LinkedHashMap<>();
        jdbc.query("""
                select e.id, e.student_id, e.course_id, c.name as course_name, e.start_date, e.end_date, e.source
                from course_enrolment e join student s on s.id = e.student_id join course c on c.id = e.course_id
                where s.linked_account_id = ? order by e.start_date, e.id
                """, rs -> {
            byStudent.computeIfAbsent(rs.getObject("student_id", UUID.class), k -> new ArrayList<>()).add(new StudentEnrolment(
                    rs.getObject("id", UUID.class), rs.getObject("course_id", UUID.class), rs.getString("course_name"),
                    rs.getObject("start_date", java.time.LocalDate.class), rs.getObject("end_date", java.time.LocalDate.class), rs.getString("source")));
        }, accountId);
        Map<UUID, List<DataExportResponse.StudentAttendance>> attendanceOf = new LinkedHashMap<>();
        jdbc.query("""
                select a.student_id, a.session_id, c.id as course_id, c.name as course_name, t.held_at, a.present
                from attendance_entry a join attendance_session t on t.id = a.session_id join course c on c.id = t.course_id
                join student s on s.id = a.student_id
                where s.linked_account_id = ? order by t.held_at, a.session_id
                """, rs -> {
            attendanceOf.computeIfAbsent(rs.getObject("student_id", UUID.class), k -> new ArrayList<>()).add(new DataExportResponse.StudentAttendance(
                    rs.getObject("session_id", UUID.class), rs.getObject("course_id", UUID.class), rs.getString("course_name"),
                    instant(rs, "held_at"), rs.getBoolean("present")));
        }, accountId);
        Map<UUID, List<DataExportResponse.StudentDues>> duesOf = new LinkedHashMap<>();
        jdbc.query("""
                select d.id, d.student_id, c.id as course_id, c.name as course_name, d.billing_period, d.period_start, d.period_label, d.amount,
                       d.different_amount_entered, d.paid_on, d.status
                from dues_payment d join course c on c.id = d.course_id join student s on s.id = d.student_id
                where s.linked_account_id = ? order by d.paid_on, d.period_start, d.id
                """, rs -> {
            boolean oneTime = "ONE_TIME".equals(rs.getString("billing_period"));
            duesOf.computeIfAbsent(rs.getObject("student_id", UUID.class), k -> new ArrayList<>()).add(new DataExportResponse.StudentDues(
                    rs.getObject("id", UUID.class), rs.getObject("course_id", UUID.class), rs.getString("course_name"), rs.getString("billing_period"),
                    oneTime ? null : rs.getObject("period_start", java.time.LocalDate.class), rs.getString("period_label"), rs.getBigDecimal("amount"),
                    rs.getBoolean("different_amount_entered"), rs.getObject("paid_on", java.time.LocalDate.class), rs.getString("status")));
        }, accountId);
        Map<UUID, List<DataExportResponse.StudentEquipment>> equipmentOf = new LinkedHashMap<>();
        jdbc.query("""
                select l.id, l.student_id, i.name as item_name, l.quantity, l.returnable, l.given_on, l.expected_back_on, l.returned_quantity,
                       l.lost_quantity, l.damaged_quantity, l.returned_on, l.return_condition
                from equipment_loan l join equipment_item i on i.id = l.item_id join student s on s.id = l.student_id
                where s.linked_account_id = ? order by l.given_on, l.id
                """, rs -> {
            equipmentOf.computeIfAbsent(rs.getObject("student_id", UUID.class), k -> new ArrayList<>()).add(new DataExportResponse.StudentEquipment(
                    rs.getObject("id", UUID.class), rs.getString("item_name"), rs.getInt("quantity"), rs.getBoolean("returnable"),
                    rs.getObject("given_on", java.time.LocalDate.class), rs.getObject("expected_back_on", java.time.LocalDate.class),
                    rs.getInt("returned_quantity"), rs.getInt("lost_quantity"), rs.getInt("damaged_quantity"),
                    rs.getObject("returned_on", java.time.LocalDate.class), rs.getString("return_condition")));
        }, accountId);
        return jdbc.query("""
                select s.*, p.name as provider_name from student s join provider p on p.id = s.provider_id
                where s.linked_account_id = ? order by s.created_at, s.id
                """, (rs, n) -> new LinkedStudent(rs.getObject("id", UUID.class), rs.getObject("provider_id", UUID.class), rs.getString("provider_name"),
                rs.getString("first_name"), rs.getString("last_name"), rs.getObject("birth_date", java.time.LocalDate.class), rs.getString("gender"),
                shortOrNull(rs, "school_grade"), rs.getString("guardian_first_name"), rs.getString("guardian_last_name"), rs.getString("guardian_phone"),
                rs.getString("guardian_email"), rs.getString("guardian_relationship"), rs.getString("student_phone"), rs.getString("student_email"),
                rs.getString("status"), rs.getString("source"), rs.getBoolean("applied_via_app"), instant(rs, "created_at"),
                byStudent.getOrDefault(rs.getObject("id", UUID.class), List.of()), attendanceOf.getOrDefault(rs.getObject("id", UUID.class), List.of()),
                duesOf.getOrDefault(rs.getObject("id", UUID.class), List.of()), equipmentOf.getOrDefault(rs.getObject("id", UUID.class), List.of())),
                accountId);
    }

    /** The account's own joins with a course code (doc 31), oldest first. A course that is gone takes its joins with it. */
    private List<CourseJoin> courseJoins(UUID accountId) {
        return jdbc.query("""
                select j.*, c.name as course_name, p.name as provider_name
                from course_join j join course c on c.id = j.course_id join provider p on p.id = c.provider_id
                where j.account_id = ? order by j.created_at, j.id
                """, (rs, n) -> new CourseJoin(rs.getObject("id", UUID.class), rs.getString("status"), rs.getObject("course_id", UUID.class),
                rs.getString("course_name"), rs.getString("provider_name"), rs.getString("student_first_name"), rs.getString("student_last_name"),
                rs.getObject("student_birth_date", java.time.LocalDate.class), rs.getString("student_gender"), shortOrNull(rs, "student_grade"),
                rs.getString("guardian_first_name") == null ? null : new Guardian(rs.getString("guardian_first_name"), rs.getString("guardian_last_name"),
                        rs.getString("guardian_phone"), rs.getString("guardian_relationship")),
                rs.getString("privacy_notice_version"), rs.getString("guardian_version"), instant(rs, "guardian_consent_at"), rs.getString("reject_reason"),
                instant(rs, "created_at"), instant(rs, "decided_at")), accountId);
    }

    private List<ChatThread> chatThreads(UUID accountId) {
        record Row(UUID id, UUID providerId, String providerName, String courseName, String startedBy, Instant blockedAt, Instant lastMessageAt, Instant createdAt) {
        }
        List<Row> rows = jdbc.query("""
                select c.id, c.provider_id, p.name as provider_name, co.name as course_name, c.started_by, c.user_blocked_at, c.last_message_at, c.created_at
                from conversation c join provider p on p.id = c.provider_id left join course co on co.id = c.course_id
                where c.user_account_id = ? order by coalesce(c.last_message_at, c.created_at), c.id
                """, (rs, n) -> new Row(rs.getObject("id", UUID.class), rs.getObject("provider_id", UUID.class), rs.getString("provider_name"),
                rs.getString("course_name"), rs.getString("started_by"), instant(rs, "user_blocked_at"), instant(rs, "last_message_at"),
                instant(rs, "created_at")), accountId);
        Map<UUID, List<Message>> byThread = new LinkedHashMap<>();
        jdbc.query("""
                select m.id, m.conversation_id, m.sender_side, m.body, m.created_at from message m join conversation c on c.id = m.conversation_id and m.kind = 'TEXT'
                where c.user_account_id = ? order by m.created_at, m.id
                """, rs -> {
            UUID threadId = rs.getObject("conversation_id", UUID.class);
            byThread.computeIfAbsent(threadId, k -> new ArrayList<>()).add(new Message(rs.getObject("id", UUID.class), rs.getString("sender_side"),
                    null, rs.getString("body"), instant(rs, "created_at")));
        }, accountId);
        List<ChatThread> out = new ArrayList<>();
        for (Row r : rows) {
            // The provider side is shown by the provider's name only, as in the app.
            List<Message> messages = byThread.getOrDefault(r.id(), List.of()).stream()
                    .map(m -> "PROVIDER".equals(m.side()) ? new Message(m.id(), m.side(), r.providerName(), m.body(), m.createdAt()) : m).toList();
            out.add(new ChatThread(r.id(), r.providerId(), r.providerName(), r.courseName(), r.startedBy(), r.blockedAt(), r.lastMessageAt(),
                    r.createdAt(), messages));
        }
        return out;
    }

    private static Notification notification(NotificationEntity n) {
        return new Notification(n.getId(), n.getType().name(), n.getPayload() == null ? Map.of() : n.getPayload(), n.getReadAt(), n.getCreatedAt());
    }

    private static Session session(SessionResponse s) {
        return new Session(s.id(), s.createdAt(), s.lastUsedAt(), s.deviceLabel(), s.current());
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        java.sql.Timestamp t = rs.getTimestamp(column);
        return t == null ? null : t.toInstant();
    }

    private static Short shortOrNull(ResultSet rs, String column) throws SQLException {
        short v = rs.getShort(column);
        return rs.wasNull() ? null : v;
    }
}
