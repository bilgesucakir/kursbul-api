package com.kursbul.api.dto.search;

/**
 * "Ders biçimi" chips of the public course search, the place side (doc 18). Several may be chosen (OR).
 * {@code IN_PERSON} = every course that is not online (venue, at the client's home, outdoors, to be agreed);
 * {@code ONLINE} = online courses. There is no hybrid course mode: a course is either online or not.
 */
public enum DeliveryMode {
    IN_PERSON,
    ONLINE
}
