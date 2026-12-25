package com.dtcc.intern.demo.dto;

import com.dtcc.intern.demo.exception.RuleCode;

import java.util.ArrayList;
import java.util.List;

/**
 * Structured outcome of a Drools validation stage. Rules append violations through
 * {@link #reject}; the first violation fired (rules carry explicit salience) is the primary
 * error code and reason stored in status history and the rejection outbox payload.
 */
public class ValidationResult {

    public record Violation(RuleCode code, String reason) {
    }

    private final List<Violation> violations = new ArrayList<>();

    public void reject(RuleCode code, String reason) {
        violations.add(new Violation(code, reason));
    }

    public boolean valid() {
        return violations.isEmpty();
    }

    public RuleCode ruleCode() {
        return violations.isEmpty() ? null : violations.get(0).code();
    }

    public String reason() {
        return violations.isEmpty() ? null : violations.get(0).reason();
    }

    public List<Violation> violations() {
        return List.copyOf(violations);
    }
}
