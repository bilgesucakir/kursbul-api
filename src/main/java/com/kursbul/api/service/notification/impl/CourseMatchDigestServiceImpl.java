package com.kursbul.api.service.notification.impl;

import com.kursbul.api.service.notification.CourseMatchDigestService;
import com.kursbul.api.service.notification.support.CourseMatchDigestNotifier;
import com.kursbul.api.service.notification.support.CourseMatchQueries;
import com.kursbul.api.service.notification.support.CourseMatchQueries.Match;
import com.kursbul.api.util.StatsDays;
import com.kursbul.api.util.notification.CourseMatchRules;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * The weekly course match digest (doc 20). Deliberately not one big transaction: the matches are read in pages of accounts, and every digest is
 * delivered by {@link CourseMatchDigestNotifier} in its own transaction, so one failure never stops the rest and a rerun (or a second instance)
 * cannot send a week twice ({@code course_match_digest_sent}). The log holds counts only.
 */
@Service
public class CourseMatchDigestServiceImpl implements CourseMatchDigestService {

    private static final Logger log = LoggerFactory.getLogger(CourseMatchDigestServiceImpl.class);
    private static final int PAGE = 500;

    private final CourseMatchQueries queries;
    private final CourseMatchDigestNotifier notifier;
    private final Clock clock;

    public CourseMatchDigestServiceImpl(CourseMatchQueries queries, CourseMatchDigestNotifier notifier, Clock clock) {
        this.queries = queries;
        this.notifier = notifier;
        this.clock = clock;
    }

    @Override
    public Result runThisWeek() {
        return run(StatsDays.today(clock));
    }

    @Override
    public Result run(LocalDate day) {
        LocalDate weekStart = CourseMatchRules.weekStart(day);
        OffsetDateTime from = CourseMatchRules.windowStart(weekStart);
        OffsetDateTime to = CourseMatchRules.windowEnd(weekStart);
        int accounts = 0;
        int sent = 0;
        int skipped = 0;
        int failed = 0;
        UUID after = null;
        List<Match> page;
        do {
            page = queries.page(from, to, after, PAGE);
            for (Match m : page) {
                accounts++;
                try {
                    if (notifier.deliver(m, weekStart)) {
                        sent++;
                    } else {
                        skipped++;
                    }
                } catch (RuntimeException e) {
                    failed++;
                    // The account id and the exception type only: messages can hold row values.
                    log.error("Course match digest failed for account {}: {}", m.accountId(), e.getClass().getSimpleName());
                }
            }
            if (!page.isEmpty()) {
                after = page.getLast().accountId();
            }
        } while (page.size() == PAGE);
        log.info("Course match digest {}: {} accounts, {} sent, {} skipped, {} failed", weekStart, accounts, sent, skipped, failed);
        return new Result(weekStart, accounts, sent, skipped, failed);
    }
}
