package com.kursbul.api.service.admin.support;

import com.kursbul.api.exception.ApiException;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Turns an admin edit (a JSON object with only the fields to change) into the owner's full request (admin panel A7, doc 23 section 6).
 * The current object is first written as that request, the changes are laid over it, and the result is read back and validated with the
 * request's own constraints. The service that takes the request then applies every rule it applies to the owner, so an admin edit can
 * never store what the owner could not.
 */
@Component
public class AdminPatcher {

    /** The merged request and the names of the fields whose value really changed, in the order of the request. */
    public record Result<R>(R request, List<String> changedFields) {
    }

    private final JsonMapper json;
    private final Validator validator;

    public AdminPatcher(JsonMapper json, Validator validator) {
        this.json = json;
        this.validator = validator;
    }

    /**
     * @param current   the object as it is, written as the request type
     * @param changes   the admin's changes (must be an object)
     * @param forbidden request fields the admin may not send ({@code version} comes from the body, not from the changes)
     */
    public <R extends Record> Result<R> merge(R current, JsonNode changes, Class<R> type, Set<String> forbidden) {
        if (changes == null || !changes.isObject()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "changes must be a JSON object.");
        }
        List<String> fields = Arrays.stream(type.getRecordComponents()).map(c -> c.getName()).toList();
        Set<String> sent = new LinkedHashSet<>(changes.propertyNames());
        for (String name : sent) {
            if (!fields.contains(name) || forbidden.contains(name)) {
                // The name is safe to echo: it is one of the keys the admin sent, never a stored value.
                throw new ApiException(HttpStatus.BAD_REQUEST, "UNKNOWN_FIELD", "This field cannot be edited: " + abbreviate(name));
            }
        }
        ObjectNode before = json.valueToTree(current);
        ObjectNode merged = before.deepCopy();
        for (String name : sent) {
            merged.set(name, changes.get(name));
        }
        R result;
        try {
            result = json.treeToValue(merged, type);
        } catch (JacksonException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "The request could not be read.");
        }
        Set<ConstraintViolation<R>> violations = validator.validate(result);
        if (!violations.isEmpty()) {
            throw new ConstraintViolationException(violations);
        }
        ObjectNode after = json.valueToTree(result);
        List<String> changed = new ArrayList<>();
        for (String name : fields) {
            if (sent.contains(name) && !Objects.equals(before.get(name), after.get(name))) {
                changed.add(name);
            }
        }
        if (changed.isEmpty()) {
            throw new ApiException(HttpStatus.CONFLICT, "NO_CHANGES", "Nothing would change.");
        }
        return new Result<>(result, changed);
    }

    private static String abbreviate(String name) {
        return name.length() > 50 ? name.substring(0, 50) : name;
    }
}
