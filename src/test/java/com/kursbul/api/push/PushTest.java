package com.kursbul.api.push;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.kursbul.api.client.PushSender;
import com.kursbul.api.service.notification.support.PushDispatcher;
import com.kursbul.api.support.ApplicationTestBase;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;

/** Push notifications (docs/35-api-push.md): devices, who gets what, the PUSH switch, dead tokens. FCM is replaced by a fake. */
@Import(PushTest.FakePushConfig.class)
@TestPropertySource(properties = "kursbul.push.async=false")
class PushTest extends ApplicationTestBase {

    /** Records every push instead of calling FCM; tokens in {@code dead} answer GONE. */
    static class FakePush implements PushSender {
        record Sent(String token, PushMessage message) { }

        final List<Sent> sent = new ArrayList<>();
        final Set<String> dead = new HashSet<>();

        @Override
        public boolean isConfigured() {
            return true;
        }

        @Override
        public synchronized Result send(String token, PushMessage message) {
            sent.add(new Sent(token, message));
            return dead.contains(token) ? Result.GONE : Result.SENT;
        }

        synchronized List<Sent> to(String token) {
            return sent.stream().filter(s -> s.token().equals(token)).toList();
        }
    }

    @TestConfiguration
    static class FakePushConfig {
        @Bean
        @Primary
        FakePush fakePush() {
            return new FakePush();
        }
    }

    @Autowired
    FakePush push;

    @Autowired
    PushDispatcher dispatcher;

    private Org org;
    private String courseId;

    @BeforeEach
    void fixture() throws Exception {
        if (org == null) {
            org = org();
            courseId = course(org, "ART", null);
        }
    }

    private static String devices(Login who) {
        return "/api/v1/accounts/" + who.accountId() + "/devices";
    }

    private MvcResult register(Login who, String platform, String token) throws Exception {
        return postAs(who, devices(who), json("platform", platform, "token", token));
    }

    private String registered(Login who, String token) throws Exception {
        MvcResult r = register(who, "ANDROID", token);
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        return read(r.getResponse().getContentAsString(), "$.id");
    }

    private static String token() {
        return "tok_" + random() + ":APA91b-" + random();
    }

    private int tokenRows(String token) {
        return jdbc.queryForObject("select count(*) from device_token where token = ?", Integer.class, token);
    }

    @Test
    void aPhoneRegistersOnlyForItsOwnAccountAndNeverForTheWeb() throws Exception {
        Login u = plainUser();
        Login other = plainUser();
        String t = token();
        String id = registered(u, t);
        assertThat(registered(u, t)).as("registering again keeps the same device").isEqualTo(id);
        assertThat(postAs(other, devices(u), json("platform", "ANDROID", "token", token())).getResponse().getStatus()).isEqualTo(403);
        assertThat(read(register(u, "WEB", token()).getResponse().getContentAsString(), "$.code")).isEqualTo("UNSUPPORTED_PLATFORM");
        assertThat(register(u, "ANDROID", "has spaces").getResponse().getStatus()).isEqualTo(400);

        // the phone changes hands: the token moves to the account that registered it last
        registered(other, t);
        assertThat(jdbc.queryForObject("select account_id::text from device_token where token = ?", String.class, t)).isEqualTo(other.accountId());
        assertThat(mvc.perform(authed(delete(devices(u) + "/" + id), u.token())).andReturn().getResponse().getStatus())
                .as("the device is no longer u's").isEqualTo(404);
    }

    @Test
    void theApplicantAndTheKurumGetTheirPushesWordedForTheirSide() throws Exception {
        Login parent = plainUser();
        String userPhone = token();
        String ownerPhone = token();
        registered(parent, userPhone);
        registered(org.owner(), ownerPhone);
        String course = jdbc.queryForObject("select name from course where id = ?::uuid", String.class, courseId);

        String app = applicationId(submit(parent, childBody(courseId, "Elif", "Demir")));
        List<FakePush.Sent> toOwner = push.to(ownerPhone);
        assertThat(toOwner).isNotEmpty();
        PushSender.PushMessage newApp = toOwner.getLast().message();
        assertThat(newApp.title()).isEqualTo("Yeni başvuru");
        assertThat(newApp.body()).isEqualTo(course);
        assertThat(newApp.channel()).isEqualTo("applications");
        assertThat(newApp.data()).containsEntry("applicationId", app).containsEntry("side", "manager");

        act(org.owner(), org, app, "review");
        PushSender.PushMessage inReview = push.to(userPhone).getLast().message();
        assertThat(inReview.title()).isEqualTo("Başvurunuz inceleniyor");
        assertThat(inReview.body()).isEqualTo(course);
        assertThat(inReview.data()).containsEntry("type", "APPLICATION_STATUS").containsEntry("status", "IN_REVIEW")
                .containsEntry("applicationId", app).containsEntry("side", "user").containsKey("notificationId");
    }

    /** Owner 2026-12-26: a withdrawn health consent is only in the kurum's Bildirimler list. */
    @Test
    void aWithdrawnHealthConsentSendsNoPush() throws Exception {
        String phone = token();
        registered(org.owner(), phone);
        dispatcher.created(statusNote("HEALTH_CONSENT_WITHDRAWN"));
        assertThat(push.to(phone)).isEmpty();
        dispatcher.created(statusNote("WITHDRAWN"));
        assertThat(push.to(phone)).singleElement()
                .satisfies(s -> assertThat(s.message().title()).isEqualTo("Bir başvuran başvurusunu geri çekti"));
    }

    private UUID statusNote(String status) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into notification (id, account_id, type, payload) values (?, ?::uuid, 'APPLICATION_STATUS', ?::jsonb)", id,
                org.owner().accountId(), "{\"status\":\"" + status + "\",\"providerId\":\"" + org.providerId() + "\",\"courseId\":\"" + courseId + "\"}");
        return id;
    }

    @Test
    void thePushSwitchOfATypeStopsItsPushes() throws Exception {
        Login parent = plainUser();
        String phone = token();
        registered(parent, phone);
        String body = "{\"preferences\":[{\"type\":\"APPLICATION_STATUS\",\"channel\":\"PUSH\",\"enabled\":false}]}";
        assertThat(mvc.perform(authed(put("/api/v1/accounts/" + parent.accountId() + "/notification-preferences"), parent.token())
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse().getStatus()).isEqualTo(200);
        String app = applicationId(submit(parent, childBody(courseId, "Can", "Yıldız")));
        act(org.owner(), org, app, "review");
        assertThat(push.to(phone)).isEmpty();
    }

    @Test
    void aDeadTokenIsRemovedAndASignedOutPhoneGetsNothing() throws Exception {
        Login parent = plainUser();
        String dead = token();
        String signedOut = token();
        registered(parent, dead);
        String signedOutId = registered(parent, signedOut);
        push.dead.add(dead);
        assertThat(mvc.perform(authed(delete(devices(parent) + "/" + signedOutId), parent.token())).andReturn().getResponse().getStatus())
                .isEqualTo(204);

        String app = applicationId(submit(parent, childBody(courseId, "Ada", "Kaya")));
        act(org.owner(), org, app, "review");
        assertThat(push.to(dead)).isNotEmpty();
        assertThat(tokenRows(dead)).as("FCM said the token is gone").isZero();
        assertThat(push.to(signedOut)).isEmpty();
        assertThat(tokenRows(signedOut)).isZero();
    }
}
