package com.kursbul.api.dto.coursejoin;

import java.util.UUID;

/** Accept a join. {@code studentId}: match it to that existing student of the provider; without it a new student is created. The body may be left out. */
public record AcceptJoinRequest(UUID studentId) {
}
