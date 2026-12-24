package com.kursbul.api.service.notification.support;

import com.kursbul.api.entity.account.enums.AccountLanguage;
import com.kursbul.api.entity.common.enums.NotificationType;
import com.kursbul.api.util.notification.CourseMatchRules;
import java.util.Map;

/**
 * The title of a push and its Android channel (docs/35-api-push.md). The same sentences as the web's Bildirimler list
 * ({@code notificationText} in kursbul-vue-ui {@code src/space/display.ts}), worded for the side that reads it. A push never carries
 * the text of a message or an announcement: the lock screen may be seen by others.
 */
public final class PushTexts {

    private PushTexts() {
    }

    public static String channel(NotificationType type, Map<String, Object> p) {
        if ("COURSE_JOIN".equals(p.get("kind"))) {
            return "applications";
        }
        return switch (type) {
            case NEW_MESSAGE -> "messages";
            case NEW_ANNOUNCEMENT, NEW_EVENT -> "course_space";
            case DUES_REMINDER -> "dues";
            case NEW_COURSE_MATCH -> "courses";
            default -> "applications";
        };
    }

    public static String title(NotificationType type, Map<String, Object> p, boolean manager, AccountLanguage lang) {
        boolean tr = lang != AccountLanguage.EN;
        String status = p.get("status") instanceof String s ? s : "";
        if ("COURSE_JOIN".equals(p.get("kind"))) {
            if (manager) {
                return switch (status) {
                    case "PENDING" -> tr ? "Yeni katılım isteği" : "New join request";
                    case "WITHDRAWN" -> tr ? "Bir katılım isteği geri çekildi" : "A join request was withdrawn";
                    default -> tr ? "Bir katılım isteği değişti" : "A join request changed";
                };
            }
            return switch (status) {
                case "ACCEPTED" -> tr ? "Katılım isteğiniz kabul edildi" : "Your join request was accepted";
                case "REJECTED" -> tr ? "Katılım isteğiniz kabul edilmedi" : "Your join request was not accepted";
                case "EXPIRED" -> tr ? "Katılım isteğinizin süresi doldu" : "Your join request expired";
                case "WITHDRAWN" -> tr ? "Katılım isteğiniz geri çekildi" : "Your join request was withdrawn";
                case "PENDING" -> tr ? "Katılım isteğiniz alındı" : "Your join request was received";
                default -> other(tr);
            };
        }
        return switch (type) {
            case DUES_REMINDER -> dues(p, tr);
            case NEW_ANNOUNCEMENT -> tr ? "Yeni duyuru" : "New announcement";
            case NEW_EVENT -> tr ? "Yeni etkinlik" : "New event";
            case TRYOUT_INVITE -> tr ? "Seçmeye çağrıldınız" : "You are invited to a tryout";
            case NEW_MESSAGE -> tr ? "Yeni mesaj" : "New message";
            case NEW_COURSE_MATCH -> courseMatch(p, tr);
            case NEW_APPLICATION -> tr ? "Yeni başvuru" : "New application";
            case APPLICATION_STATUS -> applicationStatus(status, manager, tr);
        };
    }

    private static String applicationStatus(String status, boolean manager, boolean tr) {
        if ("HEALTH_CONSENT_WITHDRAWN".equals(status)) {
            return tr ? "Bir başvuran sağlık bilgisi onayını geri çekti" : "An applicant withdrew the health consent";
        }
        if ("COURSE_UNAVAILABLE".equals(status)) {
            return tr ? "Başvurduğunuz kurs artık yayında değil" : "The course you applied to is no longer published";
        }
        if (manager) {
            return switch (status) {
                case "SUBMITTED" -> tr ? "Yeni başvuru" : "New application";
                case "WITHDRAWN" -> tr ? "Bir başvuran başvurusunu geri çekti" : "An applicant withdrew the application";
                case "LEFT" -> tr ? "Bir öğrenci kurstan ayrıldı" : "A student left the course";
                default -> tr ? "Bir başvurunun durumu değişti" : "An application changed";
            };
        }
        return switch (status) {
            case "SUBMITTED" -> tr ? "Başvurunuz alındı" : "Your application was received";
            case "IN_REVIEW" -> tr ? "Başvurunuz inceleniyor" : "Your application is in review";
            case "TRYOUT_PENDING" -> tr ? "Başvurunuz için seçme bekleniyor" : "A tryout is planned for your application";
            case "ACCEPTED" -> tr ? "Başvurunuz kabul edildi" : "Your application was accepted";
            case "REJECTED" -> tr ? "Başvurunuz kabul edilmedi" : "Your application was not accepted";
            case "REMOVED" -> tr ? "Kurstan çıkarıldınız" : "You were removed from the course";
            case "WITHDRAWN" -> tr ? "Başvurunuz geri çekildi" : "Your application was withdrawn";
            case "LEFT" -> tr ? "Kurstan ayrıldınız" : "You left the course";
            default -> other(tr);
        };
    }

    private static String dues(Map<String, Object> p, boolean tr) {
        String course = p.get("courseName") instanceof String s ? s : "";
        if ("LAST".equals(p.get("kind")) && p.get("dueDay") instanceof Number d) {
            return tr ? course + " için bu ayın aidatının son ödeme günü bugün (" + d.intValue() + ")."
                    : "Today (" + d.intValue() + ") is the last day to pay this month's dues for " + course + ".";
        }
        if ("FIRST".equals(p.get("kind")) && p.get("startDay") instanceof Number a && p.get("endDay") instanceof Number b) {
            return tr ? course + " için bu ayın aidatı her ayın " + a.intValue() + ". ile " + b.intValue() + ". günü arasında ödenir."
                    : "This month's dues for " + course + " are paid between day " + a.intValue() + " and day " + b.intValue() + ".";
        }
        return other(tr);
    }

    /** The weekly digest (doc 20): "Bu hafta ilgilendiğiniz branşlarda 3 yeni kurs açıldı". */
    private static String courseMatch(Map<String, Object> p, boolean tr) {
        if (CourseMatchRules.KIND_WEEKLY.equals(p.get("kind")) && p.get("courseCount") instanceof Number n) {
            int count = n.intValue();
            return tr ? "Bu hafta ilgilendiğiniz branşlarda " + count + " yeni kurs açıldı"
                    : count + (count == 1 ? " new course" : " new courses") + " opened in your interested branches this week";
        }
        return tr ? "İlgilendiğiniz bir alanda yeni kurs var" : "A new course in a field you follow";
    }

    private static String other(boolean tr) {
        return tr ? "Yeni bildirim" : "New notification";
    }
}
