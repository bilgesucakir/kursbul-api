package com.kursbul.api.dto.application;

import jakarta.validation.constraints.Size;

/** Remove an accepted student from the course. The note is optional. */
public record RemoveRequest(Integer version, @Size(max = 500) String note) {
}
