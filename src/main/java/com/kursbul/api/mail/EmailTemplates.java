package com.kursbul.api.mail;

import com.kursbul.api.entity.account.enums.AccountLanguage;
import com.kursbul.api.entity.account.enums.OneTimeCodePurpose;
import com.kursbul.api.entity.provider.enums.ProviderMemberRole;

/**
 * Plain-text emails. A mail to an account is written in that account's language only ({@link AccountLanguage}, Turkish
 * or English). A mail to an address that has no account (an invitation to a non-user, the sign-up code of a brand-new
 * account whose language was never chosen) passes {@code null} and gets Turkish first and English below, in one message.
 */
public final class EmailTemplates {

    private static final String SEPARATOR = "\n\n---\n\n";

    private EmailTemplates() {
    }

    /** The subject in the language, or both joined with " / " when the language is null. */
    private static String subjectOf(AccountLanguage language, String tr, String en) {
        if (language == AccountLanguage.TR) {
            return tr;
        }
        return language == AccountLanguage.EN ? en : tr + " / " + en;
    }

    /** The body in the language, or Turkish and English below when the language is null; always signed. */
    private static String bodyOf(AccountLanguage language, String tr, String en) {
        if (language == AccountLanguage.TR) {
            return tr + "\n\nKursbul";
        }
        return language == AccountLanguage.EN ? en + "\n\nKursbul" : tr + SEPARATOR + en + "\n\nKursbul";
    }

    // ---------------------------------------------------------------- one-time codes (doc 13)

    public static String subject(OneTimeCodePurpose purpose, AccountLanguage language) {
        return switch (purpose) {
            case VERIFY_EMAIL -> subjectOf(language, "Kursbul e-posta doğrulama kodu", "Kursbul email verification code");
            case RESET_PASSWORD -> subjectOf(language, "Kursbul şifre sıfırlama kodu", "Kursbul password reset code");
            case DELETE_ACCOUNT -> subjectOf(language, "Kursbul hesap silme kodu", "Kursbul account deletion code");
            case DELETE_PROVIDER -> subjectOf(language, "Kursbul sağlayıcı silme kodu", "Kursbul provider deletion code");
            case EMAIL_CHANGE_OLD -> subjectOf(language, "Kursbul e-posta değiştirme kodu", "Kursbul email change code");
            case EMAIL_CHANGE_NEW -> subjectOf(language, "Kursbul yeni e-posta adresi doğrulama kodu", "Kursbul new email address verification code");
        };
    }

    public static String body(OneTimeCodePurpose purpose, String code, AccountLanguage language) {
        String tr = switch (purpose) {
            case VERIFY_EMAIL -> "E-posta adresinizi doğrulamak için kodunuz: " + code
                    + "\nKod 15 dakika geçerlidir. Bu işlemi siz başlatmadıysanız bu e-postayı yok sayabilirsiniz.";
            case RESET_PASSWORD -> "Şifrenizi sıfırlamak için kodunuz: " + code
                    + "\nKod 15 dakika geçerlidir. Bu isteği siz yapmadıysanız bu e-postayı yok sayın; şifreniz değişmez.";
            case DELETE_PROVIDER -> "Sağlayıcı sayfanızı silmeyi onaylamak için kodunuz: " + code
                    + "\nKod 15 dakika geçerlidir. Silme geri alınamaz: sayfa, konumlar ve kurslar silinir. Bu isteği siz yapmadıysanız kodu kimseyle paylaşmayın.";
            case DELETE_ACCOUNT -> "Hesabınızı silmeyi onaylamak için kodunuz: " + code
                    + "\nKod 15 dakika geçerlidir. Hesap silme geri alınamaz. Bu isteği siz yapmadıysanız kodu kimseyle paylaşmayın.";
            case EMAIL_CHANGE_OLD -> "E-posta adresinizi değiştirmeye başlamak için kodunuz: " + code
                    + "\nKod 15 dakika geçerlidir. Bu isteği siz yapmadıysanız kodu kimseyle paylaşmayın.";
            case EMAIL_CHANGE_NEW -> "Bu adresi Kursbul hesabınızın yeni e-posta adresi yapmak için kodunuz: " + code
                    + "\nKod 15 dakika geçerlidir. Bu isteği siz yapmadıysanız bu e-postayı yok sayabilirsiniz.";
        };
        String en = switch (purpose) {
            case VERIFY_EMAIL -> "Your code to verify your email address: " + code
                    + "\nThe code is valid for 15 minutes. If you did not start this, you can ignore this email.";
            case RESET_PASSWORD -> "Your code to reset your password: " + code
                    + "\nThe code is valid for 15 minutes. If you did not ask for this, ignore this email; your password stays the same.";
            case DELETE_PROVIDER -> "Your code to confirm deleting your provider: " + code
                    + "\nThe code is valid for 15 minutes. Deleting cannot be undone: the page, locations and courses are deleted. If you did not ask for this, do not share the code.";
            case DELETE_ACCOUNT -> "Your code to confirm deleting your account: " + code
                    + "\nThe code is valid for 15 minutes. Deleting an account cannot be undone. If you did not ask for this, do not share the code.";
            case EMAIL_CHANGE_OLD -> "Your code to start changing your email address: " + code
                    + "\nThe code is valid for 15 minutes. If you did not ask for this, do not share the code.";
            case EMAIL_CHANGE_NEW -> "Your code to make this address the new email address of your Kursbul account: " + code
                    + "\nThe code is valid for 15 minutes. If you did not ask for this, you can ignore this email.";
        };
        return bodyOf(language, tr, en);
    }

    // ---------------------------------------------------------------- email changed notice (doc 13)

    public static String emailChangedSubject(AccountLanguage language) {
        return subjectOf(language, "Kursbul: e-posta adresiniz değiştirildi", "Kursbul: your email address was changed");
    }

    /** Goes to the OLD address. Holds the new address only masked ({@link #maskEmail}). */
    public static String emailChangedBody(EmailChangedEmail e) {
        String tr = "Kursbul hesabınızın e-posta adresi değiştirildi. Yeni adres: " + e.maskedNewEmail()
                + "\nBu değişikliği siz yapmadıysanız hemen info@kursbul.app adresine yazın. Değişiklik sırasında diğer tüm oturumlar kapatıldı."
                + "\nBu adrese artık Kursbul e-postası gönderilmeyecek.";
        String en = "The email address of your Kursbul account was changed. New address: " + e.maskedNewEmail()
                + "\nIf you did not make this change, write to info@kursbul.app right away. All other sessions were ended during the change."
                + "\nKursbul will no longer send email to this address.";
        return bodyOf(e.language(), tr, en);
    }

    /** {@code ali@example.com} becomes {@code a***@e***.com}: enough to recognise it, not enough to use it. */
    public static String maskEmail(String email) {
        int at = email.indexOf('@');
        if (at <= 0 || at == email.length() - 1) {
            return "***";
        }
        String domain = email.substring(at + 1);
        int dot = domain.lastIndexOf('.');
        String tld = dot < 0 ? "" : domain.substring(dot);
        return email.charAt(0) + "***@" + domain.charAt(0) + "***" + tld;
    }

    // ---------------------------------------------------------------- provider invitation (doc 15)

    public static String invitationSubject(AccountLanguage language) {
        return subjectOf(language, "Kursbul yönetici daveti", "Kursbul manager invitation");
    }

    /** The token is the only secret in the mail. There is no link yet: the client app takes the token. */
    public static String invitationBody(ProviderInvitationEmail invitation) {
        boolean owner = invitation.role() == ProviderMemberRole.OWNER;
        String tr = "\"" + invitation.providerName() + "\" sağlayıcı sayfasını Kursbul'da yönetmeye davet edildiniz ("
                + (owner ? "sahip" : "personel") + " rolü).\nDavet kodunuz: " + invitation.token()
                + "\nKodu uygulamada \"Daveti kabul et\" bölümüne girin. Kod " + invitation.validDays()
                + " gün geçerlidir. Davet yalnızca bu e-posta adresiyle kayıtlı hesap tarafından kabul edilebilir. "
                + "Bu daveti beklemiyorsanız e-postayı yok sayabilirsiniz.";
        String en = "You were invited to manage the provider page \"" + invitation.providerName() + "\" on Kursbul ("
                + (owner ? "owner" : "staff") + " role).\nYour invitation code: " + invitation.token()
                + "\nEnter the code under \"Accept invitation\" in the app. It is valid for " + invitation.validDays()
                + " days and can only be accepted by the account registered with this email address. "
                + "If you did not expect this invitation, you can ignore this email.";
        return bodyOf(invitation.language(), tr, en);
    }

    // ---------------------------------------------------------------- applications and chat (docs 19, 21)

    private static final java.time.format.DateTimeFormatter TRYOUT_FORMAT = java.time.format.DateTimeFormatter
            .ofPattern("dd.MM.yyyy HH:mm").withZone(java.time.ZoneId.of("Europe/Istanbul"));

    public static String applicationSubject(ApplicationNoticeEmail e) {
        AccountLanguage l = e.language();
        return switch (e.kind()) {
            case SUBMITTED -> subjectOf(l, "Kursbul: başvurunuz alındı", "Kursbul: application received");
            case IN_REVIEW -> subjectOf(l, "Kursbul: başvurunuz inceleniyor", "Kursbul: application in review");
            case TRYOUT_INVITE -> subjectOf(l, "Kursbul: seçmelere davet", "Kursbul: tryout invitation");
            case ACCEPTED -> subjectOf(l, "Kursbul: başvurunuz kabul edildi", "Kursbul: application accepted");
            case REJECTED -> subjectOf(l, "Kursbul: başvurunuz sonuçlandı", "Kursbul: application update");
            case REMOVED -> subjectOf(l, "Kursbul: kurs kaydınız sona erdi", "Kursbul: removed from the course");
            case NEW_APPLICATION -> subjectOf(l, "Kursbul: yeni başvuru", "Kursbul: new application");
            case NEW_MESSAGE -> subjectOf(l, "Kursbul: yeni mesajınız var", "Kursbul: you have a new message");
        };
    }

    /** Short on purpose: the course name and what happened. No applicant name, no health data, no free text of the provider. */
    public static String applicationBody(ApplicationNoticeEmail e) {
        String course = "\"" + e.courseName() + "\"";
        String tryout = e.tryoutAt() == null ? "" : TRYOUT_FORMAT.format(e.tryoutAt());
        String place = e.tryoutPlace() == null ? "" : e.tryoutPlace();
        String tr = switch (e.kind()) {
            case SUBMITTED -> course + " kursuna başvurunuz alındı. Durumunu uygulamada \"Başvurularım\" bölümünden takip edebilirsiniz.";
            case IN_REVIEW -> course + " kursuna başvurunuz incelenmeye alındı.";
            case TRYOUT_INVITE -> course + " kursu için seçmelere davet edildiniz.\nTarih: " + tryout + "\nYer: " + place
                    + "\nAyrıntılar uygulamada \"Başvurularım\" bölümünde.";
            case ACCEPTED -> course + " kursuna başvurunuz kabul edildi.";
            case REJECTED -> course + " kursuna başvurunuz sonuçlandı. Ayrıntılar uygulamada \"Başvurularım\" bölümünde.";
            case REMOVED -> course + " kursundaki kaydınız sağlayıcı tarafından sonlandırıldı. Ayrıntılar uygulamada \"Başvurularım\" bölümünde.";
            case NEW_APPLICATION -> course + " kursunuza yeni bir başvuru geldi. Başvuruyu uygulamada inceleyebilirsiniz.";
            case NEW_MESSAGE -> "Kursbul'da yeni bir mesajınız var. Okumak ve yanıtlamak için uygulamayı açın.";
        };
        String en = switch (e.kind()) {
            case SUBMITTED -> "Your application to " + course + " was received. Follow it under \"My applications\" in the app.";
            case IN_REVIEW -> "Your application to " + course + " is being reviewed.";
            case TRYOUT_INVITE -> "You are invited to the tryout for " + course + ".\nDate: " + tryout + "\nPlace: " + place
                    + "\nDetails are under \"My applications\" in the app.";
            case ACCEPTED -> "Your application to " + course + " was accepted.";
            case REJECTED -> "Your application to " + course + " has a result. Details are under \"My applications\" in the app.";
            case REMOVED -> "Your place in " + course + " was ended by the provider. Details are under \"My applications\" in the app.";
            case NEW_APPLICATION -> "A new application arrived for " + course + ". You can review it in the app.";
            case NEW_MESSAGE -> "You have a new message on Kursbul. Open the app to read and reply.";
        };
        return bodyOf(e.language(), tr, en);
    }

    // ---------------------------------------------------------------- dues reminders (doc 33 section 17)

    private static String oneLine(String s) {
        return s == null ? "" : s.replaceAll("[\\r\\n]+", " ").trim();
    }

    /** 1st, 2nd, 3rd, 4th ... 11th, 12th, 13th, 21st, 22nd. */
    static String ordinalEn(int n) {
        int mod100 = n % 100;
        if (mod100 >= 11 && mod100 <= 13) {
            return n + "th";
        }
        return n + switch (n % 10) {
            case 1 -> "st";
            case 2 -> "nd";
            case 3 -> "rd";
            default -> "th";
        };
    }

    public static String duesReminderSubject(DuesReminderEmail e) {
        String course = oneLine(e.courseName());
        return e.accountId() == null ? "Aidat hatırlatması: " + course : subjectOf(e.language(), "Aidat hatırlatması: " + course, "Dues reminder: " + course);
    }

    /**
     * The reminder text. FIRST says between which days of the month the aidat is paid, LAST that today is the last day. Turkish uses "1. ile 5. günü"
     * (no number suffixes to get wrong). A mail to an address the kurum entered (no account) is Turkish only, says why it was sent and how to stop it.
     * No student name.
     */
    public static String duesReminderBody(DuesReminderEmail e) {
        String course = "\"" + oneLine(e.courseName()) + "\"";
        String provider = oneLine(e.providerName());
        boolean first = e.kind() == com.kursbul.api.entity.dues.enums.DuesReminderKind.FIRST;
        String tr = first
                ? course + " için bu ayın aidatı her ayın " + e.startDay() + ". ile " + e.endDay() + ". günü arasında ödenir."
                : course + " için bu ayın aidatının son ödeme günü bugün (ayın " + e.dueDay() + ". günü).";
        if (e.accountId() == null) {
            tr += "\nKurum: " + provider + "\nBu e-posta, " + provider + " kurumu öğrencinin aidat kayıtlarını Kursbul'da tuttuğu için gönderildi."
                    + " Ödemeyi zaten yaptıysanız bu e-postayı dikkate almayabilirsiniz. Bu hatırlatmaları durdurmak için lütfen kurumla iletişime geçin.";
            return bodyOf(AccountLanguage.TR, tr, tr);
        }
        String en = first
                ? "The dues for this month for " + course + " are payable between the " + ordinalEn(e.startDay()) + " and the " + ordinalEn(e.endDay())
                        + " of each month."
                : "Today (the " + ordinalEn(e.dueDay()) + ") is the last day to pay this month's dues for " + course + ".";
        tr += "\nKurum: " + provider + "\nÖdemeyi zaten yaptıysanız bu hatırlatmayı dikkate almayabilirsiniz."
                + " Bu hatırlatmaları Kursbul'daki bildirim ayarlarınızdan kapatabilirsiniz.";
        en += "\nProvider: " + provider + "\nIf you have already paid, you can ignore this reminder."
                + " You can turn these reminders off in your notification settings in Kursbul.";
        return bodyOf(e.language(), tr, en);
    }

    // ---------------------------------------------------------------- monthly summary (doc 24)

    private static final String[] MONTHS_TR = {"Ocak", "Şubat", "Mart", "Nisan", "Mayıs", "Haziran", "Temmuz", "Ağustos", "Eylül", "Ekim", "Kasım", "Aralık"};
    private static final String[] MONTHS_EN = {"January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December"};

    /** "Kasım 2026" or "November 2026": the month name in the language (Turkish for null) and the year. */
    public static String monthLabel(java.time.YearMonth month, AccountLanguage language) {
        String[] names = language == AccountLanguage.EN ? MONTHS_EN : MONTHS_TR;
        return names[month.getMonthValue() - 1] + " " + month.getYear();
    }

    public static String monthlySummarySubject(java.time.YearMonth month, AccountLanguage language) {
        return subjectOf(language, "Kursbul aylık özetiniz: " + monthLabel(month, AccountLanguage.TR),
                "Your Kursbul monthly summary: " + monthLabel(month, AccountLanguage.EN));
    }

    /** No provider name, no numbers and no person in the text: the figures are in the attached PDF only (the PDF itself is Turkish). */
    public static String monthlySummaryBody(java.time.YearMonth month, AccountLanguage language) {
        String tr = "Kursbul aylık özetiniz: " + monthLabel(month, AccountLanguage.TR)
                + "\nEkteki PDF, sağlayıcı sayfanızın bu aya ait özet raporudur. Rapor yalnızca toplu sayılar içerir; kimsenin adı veya iletişim bilgisi yer almaz."
                + "\nBu e-postayı almak istemiyorsanız sağlayıcı sayfanızın ayarlarından \"Aylık özet e-postası\" seçeneğini kapatabilirsiniz.";
        String en = "Your Kursbul monthly summary: " + monthLabel(month, AccountLanguage.EN)
                + "\nThe attached PDF is the summary report of your provider page for this month (the report itself is in Turkish). It holds totals only; no one's name or contact details."
                + "\nIf you do not want this email, turn off \"Monthly summary email\" in your provider page settings.";
        return bodyOf(language, tr, en);
    }
}
